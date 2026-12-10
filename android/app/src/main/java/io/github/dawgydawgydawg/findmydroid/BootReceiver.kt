package io.github.dawgydawgydawg.findmydroid

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** after a reboot or an app update: reconnect to Nextcloud */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // not exported, but check anyway: only the two system broadcasts this receiver is for
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Prefs(ctx)
        if (!prefs.paired) return
        App.scheduleHeartbeat(ctx)
        if (prefs.instant || prefs.lostMode) GuardService.start(ctx)
    }
}
