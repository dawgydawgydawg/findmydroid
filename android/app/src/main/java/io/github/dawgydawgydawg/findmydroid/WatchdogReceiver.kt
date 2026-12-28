package io.github.dawgydawgydawg.findmydroid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The alarm behind every waiting call to Nextcloud. The phone sleeps while a call waits, and a sleeping phone
 * can't notice that an answer is overdue (its own time-outs stand still). This wakes it shortly after the answer
 * was due; the guard service then cuts off a call that is still waiting and starts a new one.
 * The alarm is moved on with every call, so it only ever goes off when something went wrong.
 */
class WatchdogReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "io.github.dawgydawgydawg.findmydroid.WATCHDOG"
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        // not exported, but check anyway: only the alarm this app sets
        if (intent.action != ACTION) return
        val service = GuardService.instance
        if (service != null) {
            service.checkConnection()
            return
        }
        val prefs = Prefs(ctx)
        if (prefs.paired && (prefs.instant || prefs.lostMode)) GuardService.start(ctx)
    }
}
