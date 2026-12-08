package io.github.dawgydawgydawg.findmyphone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** after a reboot or an app update: reconnect to Nextcloud */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        if (!prefs.paired) return
        App.scheduleHeartbeat(ctx)
        if (prefs.instant || prefs.lostMode) GuardService.start(ctx)
    }
}
