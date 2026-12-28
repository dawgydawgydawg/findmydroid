package io.github.dawgydawgydawg.findmydroid

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps a connection open to Nextcloud (long-poll) and carries out what it asks:
 * ring, stop, live tracking, lost mode. Sends a location every 15 minutes as a heartbeat.
 *
 * Runs all the time in "instant" mode; in battery-saver mode only while something is going on
 * (the 15-minute HeartbeatWorker checks in otherwise).
 *
 * The phone sleeps while a call to Nextcloud waits: the answer wakes it. The processor is kept awake only
 * while there is work (a call being sent, a location fix, ringing, live sharing, lost mode); see [syncAwake].
 * How long a call may wait is worked out by [PollPace]. An alarm ([WatchdogReceiver]) stands behind every
 * waiting call, because a sleeping phone can't tell by itself that an answer is overdue.
 */
class GuardService : Service() {

    companion object {
        private const val TAG = "FindMyDroid"
        /** the same limits the server enforces, checked again on the phone */
        const val MAX_RING_SECONDS = 1800
        const val MAX_TRACK_SECONDS = 3600
        const val MAX_MESSAGE = 500
        const val ACTION_START = "start"
        const val ACTION_STOP_RING = "stop_ring"
        const val ACTION_TEST_RING = "test_ring"
        const val ACTION_LOCATE_NOW = "locate_now"
        const val ACTION_APPLY_STATE = "apply_state"
        const val EXTRA_STATE = "state"

        const val NOTIF_ID = 1
        const val ALERT_NOTIF_ID = 2
        const val HEARTBEAT_MS = 15 * 60_000L
        const val TRACK_INTERVAL_MS = 5_000L
        const val LOST_INTERVAL_MS = 20_000L
        /** awake this long around each call, enough to send it; then the phone may sleep until the answer */
        const val PULSE_MS = 4_000L
        /** how long after a waiting call was due the alarm goes off */
        const val WATCHDOG_SLACK_S = 30
        /** with no connection, tries are spaced out up to this far (each one wakes the phone) */
        const val MAX_BACKOFF_MS = 300_000L

        /** outlives a restart of the service: what was learnt about the network still holds */
        private val pace = PollPace()

        @Volatile var instance: GuardService? = null
            private set

        /** the activity listens to this to refresh itself */
        @Volatile var onChange: (() -> Unit)? = null

        fun start(ctx: Context, action: String = ACTION_START, state: String? = null): Boolean = try {
            val i = Intent(ctx, GuardService::class.java).setAction(action)
            if (state != null) i.putExtra(EXTRA_STATE, state)
            ContextCompat.startForegroundService(ctx, i)
            true
        } catch (e: Exception) {
            // Android refuses background starts unless battery use is "Unrestricted"
            Log.w(TAG, "could not start service: $e")
            val msg = "Android blocked the background service. Set battery use to Unrestricted."
            Prefs(ctx).lastError = msg
            History.add(ctx, History.Kind.ERROR, msg)
            false
        }
    }

    private lateinit var prefs: Prefs
    private lateinit var siren: Siren
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var pollThread: Thread? = null
    @Volatile private var running = true
    private var powerReceiver: BroadcastReceiver? = null

    // staying awake
    /** held while there is a reason to keep the processor running, see [syncAwake] */
    private var holdLock: PowerManager.WakeLock? = null
    /** held for a few seconds at a time, see [pulse] */
    private var pulseLock: PowerManager.WakeLock? = null
    private val awakeMonitor = Any()
    private var pulseUntil = 0L
    /** pieces of work under way that need the processor */
    private val busy = AtomicInteger(0)

    // the waiting call
    /** elapsedRealtime at which the waiting call in flight began, 0 while there is none */
    @Volatile private var pollBegan = 0L
    @Volatile private var pollWait = 0
    @Volatile private var pollApi: Api? = null
    /** set when the call in flight was cut off from here because no answer came */
    @Volatile private var cutOff = false
    /** set when it was cut off only to start again at once (the response mode was switched): no fault at all */
    @Volatile private var cutOnPurpose = false
    private val kickSignal = Semaphore(0)
    private val netGeneration = AtomicInteger(0)
    @Volatile private var activeNet: Network? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val watchdogIntent: PendingIntent by lazy {
        PendingIntent.getBroadcast(
            this, 3, Intent(this, WatchdogReceiver::class.java).setAction(WatchdogReceiver.ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
    /** answers to the last commands, by id: a command handed over twice is answered again, not run again */
    private val answered = LinkedHashMap<Long, JSONObject>()

    // state
    @Volatile var ringingUntil = 0L; private set
    /** when the siren started, 0 while it is silent (for the "Ringing for" counter) */
    @Volatile var ringingSince = 0L; private set
    /** since when the connection to Nextcloud has held, 0 while there is none */
    @Volatile var upSince = 0L; private set
    /** when the next attempt to reach Nextcloud is due after a failed one, 0 otherwise */
    @Volatile var nextTryAt = 0L; private set
    @Volatile var trackingUntil = 0L; private set
    private var ringStopTask: ScheduledFuture<*>? = null
    private var stopUpdates: (() -> Unit)? = null
    private var updatesInterval = 0L
    private val fixes = ConcurrentLinkedQueue<JSONObject>()
    private val results = ConcurrentLinkedQueue<JSONObject>()
    @Volatile private var lastSent = 0L
    @Volatile private var stateDirty = false
    /** elapsedRealtime before which a failed report is not tried again by itself */
    @Volatile private var flushRetryAt = 0L
    private var flushBackoff = 5_000L

    /** true after the last call to Nextcloud worked, false after one failed, null before the first */
    @Volatile var online: Boolean? = null; private set

    val ringing get() = siren.playing
    val tracking get() = trackingUntil > System.currentTimeMillis()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        siren = Siren(this)
        goForeground()
        val pm = getSystemService(PowerManager::class.java)
        holdLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FindMyDroid:guard").apply { setReferenceCounted(false) }
        pulseLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FindMyDroid:call").apply { setReferenceCounted(false) }
        pulse(PULSE_MS)
        runCatching {
            JSONArray(prefs.doneCommands).let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { answered[it.optLong("id")] = it }
            }
        }
        watchNetwork()
        worker.scheduleWithFixedDelay({ tick() }, 5, 5, TimeUnit.SECONDS)
        PowerLog.add(PowerField.STARTS)
        syncPowerLog()
        if (prefs.lostMode) applyLost(true, prefs.lostMessage)
        syncAwake()
    }

    // ------------------------------------------------------ staying awake

    /**
     * Keeps the processor awake exactly as long as something needs it: work under way, ringing, live sharing,
     * lost mode, or because sleeping between calls went wrong on this phone ([PollPace.stayAwake]).
     * Otherwise the phone is free to sleep, and an answer from Nextcloud wakes it.
     */
    @SuppressLint("WakelockTimeout", "Wakelock") // held for as long as the reason lasts, released when it ends or the service stops
    private fun syncAwake() {
        val want = running && (busy.get() > 0 || siren.playing || trackingUntil != 0L || prefs.lostMode || pace.stayAwake)
        synchronized(awakeMonitor) {
            val lock = holdLock ?: return
            if (want == lock.isHeld) return
            runCatching { if (want) lock.acquire() else lock.release() }
            PowerLog.state(PowerLog.S.WAKELOCK, lock.isHeld)
        }
    }

    /** keeps the processor awake for the next [ms]: long enough to send a call or to act on an answer */
    private fun pulse(ms: Long) {
        synchronized(awakeMonitor) {
            val lock = pulseLock ?: return
            val now = SystemClock.elapsedRealtime()
            if (now + ms <= pulseUntil) return
            if (holdLock?.isHeld != true) PowerLog.add(PowerField.WAKELOCK, now + ms - maxOf(now, pulseUntil))
            pulseUntil = now + ms
            runCatching { lock.acquire(ms) }
        }
    }

    /** runs [block] here with the processor kept awake until it is done */
    private inline fun <T> awake(block: () -> T): T {
        busy.incrementAndGet()
        syncAwake()
        try {
            return block()
        } finally {
            busy.decrementAndGet()
            syncAwake()
        }
    }

    /** hands [task] to the worker thread; the processor is kept awake from now until the task is done */
    private fun work(task: () -> Unit) {
        busy.incrementAndGet()
        syncAwake()
        val run = Runnable {
            try {
                task()
            } catch (e: Exception) {
                Log.w(TAG, "work: $e")
            } finally {
                busy.decrementAndGet()
                syncAwake()
            }
        }
        try {
            worker.execute(run)
        } catch (e: RejectedExecutionException) {
            busy.decrementAndGet()
            syncAwake()
        }
    }

    // ------------------------------------------- network changes, watchdog

    /** on another network the waiting call waits in vain: start again on the new one, at once */
    private fun watchNetwork() {
        val cm = getSystemService(ConnectivityManager::class.java)
        activeNet = runCatching { cm.activeNetwork }.getOrNull()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (network == activeNet) return
                activeNet = network
                netGeneration.incrementAndGet()
                pace.networkChanged()
                pulse(10_000)
                if (pollBegan != 0L) cutPoll()
                kickSignal.release()
            }

            override fun onLost(network: Network) {
                if (network != activeNet) return
                activeNet = null
                netGeneration.incrementAndGet()
            }
        }
        if (runCatching { cm.registerDefaultNetworkCallback(cb) }.isSuccess) netCallback = cb
    }

    /** cuts off the waiting call; its thread goes on from there. Closing a connection is not for the main thread. */
    private fun cutPoll(onPurpose: Boolean = false) {
        val api = pollApi ?: return
        if (onPurpose) cutOnPurpose = true else cutOff = true
        Thread({ api.abort() }, "fmp-cut").start()
    }

    /**
     * The response mode was switched in the app. A call may wait for minutes, so it is ended here:
     * the service then stops at once (battery saver) or tells Nextcloud the new mode with its next call.
     */
    fun modeChanged() {
        pulse(PULSE_MS)
        if (pollBegan != 0L) cutPoll(onPurpose = true)
        kickSignal.release()
    }

    /**
     * Called when the phone was woken to look after the connection (the alarm behind a waiting call, the
     * 15-minute check): a call that should have been answered by now is cut off, a pause between tries is ended.
     */
    fun checkConnection() {
        pulse(10_000)
        val began = pollBegan
        if (began != 0L && SystemClock.elapsedRealtime() - began > (pollWait + WATCHDOG_SLACK_S - 5) * 1000L) {
            Log.i(TAG, "no answer to a call that asked for $pollWait s: starting again")
            cutPoll()
        }
        kickSignal.release()
        ensurePolling()
    }

    /** sets the alarm that wakes the phone if nothing has happened [afterMs] from now; each call moves it on */
    @SuppressLint("MissingPermission") // exact only where canScheduleExactAlarms() says so; a refusal falls back to inexact
    private fun armWatchdog(afterMs: Long) {
        val am = getSystemService(AlarmManager::class.java)
        val at = SystemClock.elapsedRealtime() + afterMs
        try {
            // exact where Android lets this app (battery use "Unrestricted" is enough), otherwise roughly then
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, watchdogIntent)
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, watchdogIntent)
        } catch (e: SecurityException) {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, watchdogIntent) }
        }
    }

    /**
     * Battery log (off by default): while it is on, note when the screen, Android's idle mode and the charger
     * change, and tell the log what is running in here. Called at start and when the log is switched on or off.
     */
    fun syncPowerLog() {
        if (!PowerLog.on) {
            powerReceiver?.let { runCatching { unregisterReceiver(it) } }
            powerReceiver = null
            return
        }
        val pm = getSystemService(PowerManager::class.java)
        if (powerReceiver == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.action) {
                        Intent.ACTION_SCREEN_ON -> PowerLog.state(PowerLog.S.SCREEN, true)
                        Intent.ACTION_SCREEN_OFF -> PowerLog.state(PowerLog.S.SCREEN, false)
                        PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> PowerLog.state(PowerLog.S.DOZE, pm.isDeviceIdleMode)
                        // a record is either on battery or on the charger: start a new one now
                        Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> {
                            val plugged = i.action == Intent.ACTION_POWER_CONNECTED
                            runCatching { worker.execute { PowerLog.sample(this@GuardService, onCharger = plugged) } }
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            // all five come from Android itself, so the receiver is closed to other apps
            ContextCompat.registerReceiver(this, r, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            powerReceiver = r
        }
        PowerLog.state(PowerLog.S.SCREEN, pm.isInteractive)
        PowerLog.state(PowerLog.S.DOZE, pm.isDeviceIdleMode)
        PowerLog.state(PowerLog.S.SERVICE, true)
        PowerLog.state(PowerLog.S.WAKELOCK, holdLock?.isHeld == true)
        PowerLog.state(PowerLog.S.UPDATES, stopUpdates != null)
        PowerLog.state(PowerLog.S.RING, siren.playing)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        when (intent?.action) {
            ACTION_STOP_RING -> stopRing("stopped on the phone")
            ACTION_TEST_RING -> startRing(5, null, null)
            ACTION_LOCATE_NOW -> work { sendLocationNow(fresh = true) }
            ACTION_APPLY_STATE -> intent.getStringExtra(EXTRA_STATE)?.let { s ->
                runCatching { applyState(JSONObject(s)) }
            }
        }
        ensurePolling()
        return START_STICKY
    }

    override fun onDestroy() {
        if (online == true && prefs.paired) {
            History.add(this, History.Kind.INFO,
                if (prefs.instant) "Connection to ${prefs.serverName} closed" else "Battery saver: connection closed, checking in every 15 min")
        }
        running = false
        instance = null
        pollThread?.interrupt()
        pollApi?.let { api -> Thread({ api.abort() }, "fmp-cut").start() } // an interrupt doesn't end a call that waits
        siren.stop()
        stopUpdates?.invoke()
        worker.shutdownNow()
        netCallback?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(cb) } }
        netCallback = null
        runCatching { getSystemService(AlarmManager::class.java).cancel(watchdogIntent) }
        synchronized(awakeMonitor) {
            runCatching { holdLock?.takeIf { it.isHeld }?.release() }
            runCatching { pulseLock?.takeIf { it.isHeld }?.release() }
        }
        powerReceiver?.let { runCatching { unregisterReceiver(it) } }
        powerReceiver = null
        PowerLog.S.entries.forEach { PowerLog.state(it, false) }
        PowerLog.sample(this, save = true)
        NotificationManagerCompat.from(this).cancel(ALERT_NOTIF_ID)
        onChange?.invoke()
        super.onDestroy()
    }

    private fun needed() = prefs.paired && (prefs.instant || ringing || tracking || prefs.lostMode)

    // ------------------------------------------------------------ polling

    private fun ensurePolling() {
        if (pollThread?.isAlive == true) return
        pollThread = Thread({ pollLoop() }, "fmp-poll").also { it.start() }
    }

    private fun pollLoop() {
        var backoff = 2_000L
        var rotated = false
        while (running) {
            if (!needed()) {
                stopSelf()
                return
            }
            val api = Api.from(prefs) ?: return
            // awake long enough to send the next call; after that the phone may sleep until the answer wakes it
            pulse(PULSE_MS)
            kickSignal.drainPermits()
            syncAwake()
            PowerLog.tick(this)
            var held = false
            var wait = 0
            var began = 0L
            var net = 0
            try {
                if (!rotated) {
                    // every time the connection opens, swap the token for a fresh one (servers from 1.3.0)
                    val answer = awake {
                        api.hello(
                            JSONObject()
                                .put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
                                .put("appVersion", BuildConfig.VERSION_NAME)
                                .put("instant", prefs.instant)
                        )
                    }
                    Api.freshToken(answer, api.token)?.let { prefs.token = it }
                    rotated = true
                    prefs.lastContact = System.currentTimeMillis()
                    connectionWorked()
                    applyState(answer)
                    continue
                }
                if (System.currentTimeMillis() - prefs.lastLocationSent > HEARTBEAT_MS) {
                    prefs.lastLocationSent = System.currentTimeMillis() // don't queue it twice
                    work { sendLocationNow(fresh = true) }
                } else if (unsent() && SystemClock.elapsedRealtime() >= flushRetryAt) {
                    work { flush() } // the 5-second tick stands still while the phone sleeps
                }
                // a quick first call after starting or after an error, so the app shows "Connected" right away
                wait = if (online == true) pace.waitSeconds else 0
                net = netGeneration.get()
                began = SystemClock.elapsedRealtime()
                cutOff = false
                cutOnPurpose = false
                pollApi = api
                pollWait = wait
                pollBegan = began
                armWatchdog((wait + WATCHDOG_SLACK_S) * 1000L)
                held = true
                val state = try {
                    api.poll(wait, prefs.instant)
                } finally {
                    pollBegan = 0
                }
                if (!running) return // stopped while the call waited: what it brought stays with Nextcloud, which hands it over again
                pulse(PULSE_MS)
                if (wait > 0) {
                    PowerLog.add(PowerField.POLL_WAIT, wait.toLong())
                    val took = SystemClock.elapsedRealtime() - began
                    if (took > wait * 1000L + PollPace.LATE_MS) PowerLog.add(PowerField.LATE)
                    paceChanged(pace.answered(took))
                }
                prefs.lastContact = System.currentTimeMillis()
                prefs.lastError = null
                connectionWorked()
                applyState(state)
                backoff = 2_000L
            } catch (e: Api.AuthException) {
                if (api.token != prefs.token) continue // the token was just swapped for a fresh one: retry with it
                lostPairing(e.message)
                return
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                if (!running) return // the service is stopping (unpaired, or instant mode off): the cut-off call is not a failed connection
                pulse(PULSE_MS)
                if (held && cutOnPurpose) continue // ended from here to start again at once: nothing went wrong
                if (held) {
                    val took = SystemClock.elapsedRealtime() - began
                    // the network changed under the call: nothing is wrong, go again on the new one
                    // (the news of it can come a moment after the call dies; worth waiting for when the call had been held)
                    if (e !is Api.StatusException &&
                        (netGeneration.get() != net || (took >= PollPace.HELD_MS && networkChangedSince(net)))
                    ) continue
                    if (wait > 0) {
                        PowerLog.add(PowerField.POLL_WAIT, wait.toLong())
                        if (took >= PollPace.HELD_MS) PowerLog.add(PowerField.CUT)
                        val change = pace.broke(took)
                        paceChanged(change)
                        // the wait was too long for what is between here and Nextcloud: a shorter one is next, no error
                        if (change == PollPace.Change.SHORTER || change == PollPace.Change.STAY_AWAKE) continue
                    }
                    if (cutOff && activeNet != null && backoff <= 2_000L) {
                        backoff = 4_000L
                        continue // cut off because no answer came: try once more before calling it a failure
                    }
                }
                connectionFailed(e)
                nextTryAt = System.currentTimeMillis() + backoff
                onChange?.invoke()
                // the pause runs on a clock that stops while the phone sleeps, so an alarm ends it on time.
                // With no network at all there is nothing to try: the phone is told when one is back.
                if (activeNet != null) armWatchdog(backoff + 1_000L)
                try {
                    kickSignal.tryAcquire(backoff, TimeUnit.MILLISECONDS)
                } catch (ie: InterruptedException) {
                    return
                } finally {
                    nextTryAt = 0
                }
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    /**
     * True if the phone moved to another network since [generation]. A connection dies a moment before Android
     * says that the network is gone, and the next one takes a moment more to come up, so this waits up to 3 s.
     */
    private fun networkChangedSince(generation: Int): Boolean {
        pulse(PULSE_MS + 3_000)
        val until = SystemClock.elapsedRealtime() + 3_000
        while (running && SystemClock.elapsedRealtime() < until) {
            if (netGeneration.get() != generation && activeNet != null) return true
            try {
                Thread.sleep(250)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        return netGeneration.get() != generation
    }

    private fun paceChanged(change: PollPace.Change) {
        when (change) {
            PollPace.Change.NONE -> return
            PollPace.Change.LONGER, PollPace.Change.SHORTER -> Log.i(TAG, "calls now wait ${pace.waitSeconds} s")
            PollPace.Change.STAY_AWAKE -> {
                Log.i(TAG, "sleeping between calls is not working: staying awake for a while")
                History.add(this, History.Kind.WARN, "Calls to ${prefs.serverName} went unanswered or were answered late while the phone slept. Staying awake for now (uses more battery).")
            }
        }
        syncAwake()
    }

    /** something is waiting to be sent to Nextcloud */
    private fun unsent() = stateDirty || results.isNotEmpty() || (fixes.isNotEmpty() && updatesInterval == 0L)

    private fun connectionWorked() {
        if (online == true) return
        online = true
        upSince = System.currentTimeMillis()
        History.add(this, History.Kind.OK, "Connected to ${prefs.serverName}")
        refreshNotification()
    }

    private fun connectionFailed(e: Exception) {
        val why = e.message ?: e.javaClass.simpleName
        prefs.lastError = "Can't reach Nextcloud: $why"
        val was = online
        online = false
        upSince = 0
        History.add(this, History.Kind.ERROR, "Can't reach ${prefs.serverName}: $why")
        if (was != false) refreshNotification()
    }

    private fun lostPairing(msg: String?) {
        History.add(this, History.Kind.ERROR, msg ?: "No longer paired")
        prefs.lastError = msg
        siren.stop()
        PowerLog.state(PowerLog.S.RING, false)
        synchronized(answered) { answered.clear() }
        prefs.unpair()
        notifyInfo("Find My Droid is no longer paired", "Open the app and pair again from Nextcloud.")
        onChange?.invoke()
        stopSelf()
    }

    // --------------------------------------------------------- commands

    @Synchronized
    fun applyState(s: JSONObject) {
        if (s.optBoolean("deleted")) {
            lostPairing("This phone was removed in Nextcloud.")
            return
        }
        s.optJSONObject("device")?.let {
            prefs.deviceName = it.optString("name", prefs.deviceName)
            prefs.ownerName = it.optString("owner", prefs.ownerName)
        }
        if (s.has("lostMode")) {
            val lost = s.optBoolean("lostMode")
            val msg = if (s.isNull("lostMessage")) "" else s.optString("lostMessage").take(MAX_MESSAGE)
            if (lost != prefs.lostMode || msg != prefs.lostMessage) applyLost(lost, msg)
        }
        val cmds = s.optJSONArray("commands") ?: JSONArray()
        for (i in 0 until cmds.length()) {
            val c = cmds.optJSONObject(i) ?: continue
            val id = c.optLong("id")
            val before = synchronized(answered) { answered[id] }
            if (id != 0L && before != null) {
                // handed over a second time because the first answer got lost: answer again, don't run it again
                results.add(before)
                stateDirty = true
                work { flush() }
                continue
            }
            try {
                when (c.optString("type")) {
                    // the phone checks limits itself too, whatever the server sends
                    "ring" -> startRing(c.optInt("seconds", 300).coerceIn(5, MAX_RING_SECONDS), c.optString("message").take(MAX_MESSAGE).ifBlank { null }, id)
                    "stop" -> {
                        stopRing("stopped from Nextcloud")
                        result(id, true, "Stopped")
                    }
                    "track" -> {
                        val secs = c.optInt("seconds", 600).coerceIn(0, MAX_TRACK_SECONDS)
                        if (secs > 0) startTracking(secs) else stopTracking("Live location sharing stopped from Nextcloud")
                        result(id, true, if (secs > 0) "Sharing live location for ${secs / 60} min" else "Live tracking stopped")
                    }
                    else -> {
                        History.add(this, History.Kind.WARN, "Unknown request from Nextcloud: ${c.optString("type")}. Update the app?")
                        result(id, false, "This app version doesn't know '${c.optString("type")}'")
                    }
                }
            } catch (e: Exception) {
                result(id, false, e.message ?: e.javaClass.simpleName)
            }
        }
        onChange?.invoke()
    }

    private fun result(id: Long?, ok: Boolean, msg: String) {
        if (id == null || id == 0L) return
        val r = JSONObject().put("id", id).put("status", if (ok) "done" else "failed").put("message", msg)
        synchronized(answered) {
            answered[id] = r
            while (answered.size > 30) answered.remove(answered.keys.first())
            prefs.doneCommands = JSONArray(answered.values.toList()).toString()
        }
        results.add(r)
        stateDirty = true
        work { flush() }
    }

    private fun startRing(seconds: Int, message: String?, id: Long?) {
        val secs = seconds.coerceIn(5, 1800)
        History.add(this, History.Kind.ACTION,
            if (id == null) "Test ring ($secs s)" else "Ringing, requested from Nextcloud (${duration(secs)})")
        ringingUntil = System.currentTimeMillis() + secs * 1000L
        if (!siren.playing) ringingSince = System.currentTimeMillis()
        siren.start()
        PowerLog.state(PowerLog.S.RING, true)
        ringStopTask?.cancel(false)
        ringStopTask = worker.schedule({ stopRing("rang for ${duration(secs)}, nobody stopped it") }, secs.toLong(), TimeUnit.SECONDS)
        syncAwake()
        showAlert(message)
        goForeground()
        result(id, true, "Ringing at full volume")
        stateDirty = true
        work { sendLocationNow(fresh = false) }
    }

    fun stopRing(reason: String) {
        ringStopTask?.cancel(false)
        val was = siren.playing
        siren.stop()
        PowerLog.state(PowerLog.S.RING, false)
        ringingUntil = 0
        ringingSince = 0
        if (!prefs.lostMode) NotificationManagerCompat.from(this).cancel(ALERT_NOTIF_ID) else showAlert(null)
        goForeground()
        if (was) {
            Log.i(TAG, reason)
            History.add(this, History.Kind.INFO, "Ringing ended: $reason")
            stateDirty = true
            work { flush() }
        }
        syncAwake()
        onChange?.invoke()
    }

    private fun startTracking(seconds: Int) {
        History.add(this, History.Kind.ACTION, "Sharing live location for ${duration(seconds)}")
        trackingUntil = System.currentTimeMillis() + seconds * 1000L
        syncAwake()
        updateLocationUpdates()
        goForeground()
        work { sendLocationNow(fresh = false) }
    }

    private fun stopTracking(why: String) {
        if (trackingUntil != 0L) History.add(this, History.Kind.INFO, why)
        trackingUntil = 0
        stateDirty = true
        updateLocationUpdates()
        goForeground()
        syncAwake()
    }

    private fun applyLost(on: Boolean, message: String) {
        if (on != prefs.lostMode) {
            History.add(this, if (on) History.Kind.WARN else History.Kind.INFO,
                if (on) "Lost mode turned on from Nextcloud" else "Lost mode turned off")
        }
        prefs.lostMode = on
        prefs.lostMessage = message
        syncAwake()
        updateLocationUpdates()
        if (on) showAlert(null) else if (!ringing) NotificationManagerCompat.from(this).cancel(ALERT_NOTIF_ID)
        goForeground()
        onChange?.invoke()
    }

    // --------------------------------------------------------- location

    private val listener = LocationListener { loc: Location ->
        val (batt, _) = Locator.battery(this)
        fixes.add(Locator.toJson(loc, batt))
        while (fixes.size > 1000) fixes.poll()
        PowerLog.add(PowerField.UPDATES)
    }

    @Synchronized
    private fun updateLocationUpdates() {
        val want = when {
            tracking -> TRACK_INTERVAL_MS
            prefs.lostMode -> LOST_INTERVAL_MS
            else -> 0L
        }
        if (want == updatesInterval) return
        stopUpdates?.invoke()
        stopUpdates = null
        updatesInterval = want
        if (want > 0) stopUpdates = Locator.startUpdates(this, want, listener)
        PowerLog.state(PowerLog.S.UPDATES, stopUpdates != null)
    }

    /**
     * Every 5 s while the phone is awake (the clock behind it stands still while the phone sleeps):
     * end tracking when due, send queued fixes at the current pace, try again what could not be sent.
     */
    private fun tick() {
        try {
            PowerLog.tick(this)
            if (trackingUntil != 0L && !tracking) stopTracking("Live location sharing ended")
            syncAwake() // also ends a spell of staying awake when its time is up
            val every = updatesInterval.takeIf { it > 0 } ?: Long.MAX_VALUE
            val due = fixes.isNotEmpty() && System.currentTimeMillis() - lastSent >= every - 500
            if ((due || stateDirty || results.isNotEmpty()) && SystemClock.elapsedRealtime() >= flushRetryAt) awake { flush() }
        } catch (e: Exception) {
            Log.w(TAG, "tick: $e")
        }
    }

    private fun sendLocationNow(fresh: Boolean) {
        val loc = (if (fresh) Locator.current(this, 30_000) else null) ?: Locator.lastKnown(this)
        val (batt, _) = Locator.battery(this)
        if (loc != null) fixes.add(Locator.toJson(loc, batt))
        val sent = flush()
        if (sent) prefs.lastLocationSent = System.currentTimeMillis()
        when {
            sent && loc != null -> History.add(this, History.Kind.OK, "Location sent to Nextcloud")
            loc == null && fresh && !Locator.locationEnabled(this) -> {
                prefs.lastError = "Location is switched off on this phone"
                History.add(this, History.Kind.WARN, "No location: location is switched off on this phone")
            }
            loc == null -> History.add(this, History.Kind.WARN, "No location fix available")
        }
    }

    /** sends queued fixes, command results and status; applies what the server answers */
    @Synchronized
    private fun flush(): Boolean {
        val api = Api.from(prefs) ?: return false
        val locs = JSONArray()
        val sentFixes = mutableListOf<JSONObject>()
        while (true) { val f = fixes.poll() ?: break; locs.put(f); sentFixes.add(f) }
        val res = JSONArray()
        val sentResults = mutableListOf<JSONObject>()
        while (true) { val r = results.poll() ?: break; res.put(r); sentResults.add(r) }
        val (batt, charging) = Locator.battery(this)
        val body = JSONObject()
            .put("locations", locs)
            .put("results", res)
            .put("ringing", ringing)
            .put("instant", prefs.instant)
            .put("model", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            .put("appVersion", BuildConfig.VERSION_NAME)
        if (!tracking) body.put("tracking", false)
        if (batt != null) body.put("battery", batt)
        if (charging != null) body.put("charging", charging)
        return try {
            stateDirty = false
            val answer = api.report(body)
            lastSent = System.currentTimeMillis()
            prefs.lastContact = lastSent
            if (locs.length() > 0) prefs.lastLocationSent = lastSent
            flushRetryAt = 0
            flushBackoff = 5_000L
            connectionWorked()
            applyState(answer)
            true
        } catch (e: Api.AuthException) {
            if (api.token != prefs.token) {
                // the token was swapped for a fresh one while this was on its way: send it all again
                sentFixes.forEach { fixes.add(it) }
                sentResults.forEach { results.add(it) }
                stateDirty = true
            } else {
                lostPairing(e.message)
            }
            false
        } catch (e: Exception) {
            // keep them for the next try, a little later each time: a phone without a connection should rest
            sentFixes.forEach { fixes.add(it) }
            sentResults.forEach { results.add(it) }
            stateDirty = true
            flushRetryAt = SystemClock.elapsedRealtime() + flushBackoff
            flushBackoff = (flushBackoff * 2).coerceAtMost(120_000L)
            connectionFailed(e)
            false
        }
    }

    // ------------------------------------------------------ notifications

    private fun goForeground() {
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        val wantsLocation = (tracking || prefs.lostMode) && Locator.hasAny(this)
        if (wantsLocation) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        val n = statusNotification()
        try {
            startForeground(NOTIF_ID, n, type)
        } catch (e: Exception) {
            // location type refused (e.g. no "Allow all the time"); keep running without it
            runCatching { startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
        }
    }

    private fun statusNotification(): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val server = prefs.serverName.ifBlank { "Nextcloud" }
        val text = when {
            ringing -> "Ringing — tap Stop to silence"
            prefs.lostMode -> "Lost mode is on: sharing location with $server"
            tracking -> "Sharing live location with $server"
            online == true -> "Connected to $server"
            online == false -> "Can't reach $server. Retrying…"
            else -> "Connecting to $server…"
        }
        val b = NotificationCompat.Builder(this, App.CH_GUARD)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Find My Droid")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (ringing) b.addAction(0, "Stop ringing", stopRingIntent())
        return b.build()
    }

    /** redraws the standby notification, e.g. when the connection comes or goes */
    private fun refreshNotification() {
        post(NOTIF_ID, statusNotification())
    }

    /** shows a notification, unless notifications are off for the app (Android 13+: permission not granted) */
    private fun post(id: Int, n: Notification) {
        if (!NotificationManagerCompat.from(this).areNotificationsEnabled()) return
        runCatching { NotificationManagerCompat.from(this).notify(id, n) }
    }

    private fun duration(secs: Int) = when {
        secs < 60 -> "$secs s"
        secs % 60 == 0 -> "${secs / 60} min"
        else -> "${secs / 60} min ${secs % 60} s"
    }

    private fun stopRingIntent(): PendingIntent = PendingIntent.getService(
        this, 1, Intent(this, GuardService::class.java).setAction(ACTION_STOP_RING), PendingIntent.FLAG_IMMUTABLE
    )

    /** full-screen alert: shows on the lock screen while ringing or in lost mode */
    private fun showAlert(message: String?) {
        val full = Intent(this, AlertActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        if (message != null) full.putExtra(AlertActivity.EXTRA_MESSAGE, message)
        val pi = PendingIntent.getActivity(this, 2, full, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val title = if (ringing) "Find My Droid is ringing" else "This device is lost"
        val body = when {
            ringing && message != null -> message
            ringing -> "${prefs.ownerName.ifBlank { "The owner" }} is looking for this device."
            else -> prefs.lostMessage.ifBlank { "If you found this device, please return it." }
        }
        val b = NotificationCompat.Builder(this, App.CH_ALERT)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(pi)
            .setFullScreenIntent(pi, true)
        if (ringing) b.addAction(0, "Stop ringing", stopRingIntent())
        post(ALERT_NOTIF_ID, b.build())
    }

    private fun notifyInfo(title: String, text: String) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, App.CH_INFO)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        post(3, n)
    }
}
