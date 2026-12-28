package io.github.dawgydawgydawg.findmydroid

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject

/**
 * Every 15 minutes. Instant mode: makes sure the guard service is running (it sends its own heartbeat).
 * Battery-saver mode: sends a location, and hands any command it gets back to the guard service.
 */
class HeartbeatWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        PowerLog.add(PowerField.WORKER)
        return try {
            work()
        } finally {
            // in battery-saver mode this is the only moment the battery log is brought up to date and saved
            PowerLog.sample(applicationContext, save = GuardService.instance == null)
        }
    }

    private fun work(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.paired) return Result.success()
        if (prefs.instant || prefs.lostMode || GuardService.instance != null) {
            // the phone may have slept since the last call: have the service check that its connection is alive
            GuardService.instance?.checkConnection() ?: GuardService.start(ctx)
            return Result.success()
        }
        val api = Api.from(prefs) ?: return Result.success()
        val loc = Locator.current(ctx, 25_000)
        val (batt, charging) = Locator.battery(ctx)
        val body = JSONObject()
            .put("locations", JSONArray().apply { if (loc != null) put(Locator.toJson(loc, batt)) })
            .put("ringing", false)
            .put("instant", false)
            .put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            .put("appVersion", BuildConfig.VERSION_NAME)
        if (batt != null) body.put("battery", batt)
        if (charging != null) body.put("charging", charging)
        return try {
            val answer = api.report(body)
            prefs.lastContact = System.currentTimeMillis()
            if (loc != null) prefs.lastLocationSent = prefs.lastContact
            prefs.lastError = null
            History.add(ctx, History.Kind.OK,
                if (loc != null) "Checked in with ${prefs.serverName}, location sent" else "Checked in with ${prefs.serverName} (no location fix)")
            val hasWork = (answer.optJSONArray("commands")?.length() ?: 0) > 0 || answer.optBoolean("lostMode")
            if (hasWork) GuardService.start(ctx, GuardService.ACTION_APPLY_STATE, answer.toString())
            Result.success()
        } catch (e: Api.AuthException) {
            if (api.token != prefs.token) return Result.success() // swapped for a fresh token meanwhile
            prefs.lastError = e.message
            History.add(ctx, History.Kind.ERROR, e.message ?: "No longer paired")
            Result.success()
        } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            prefs.lastError = "Can't reach Nextcloud: $why"
            History.add(ctx, History.Kind.ERROR, "Can't reach ${prefs.serverName}: $why")
            Result.retry()
        }
    }
}
