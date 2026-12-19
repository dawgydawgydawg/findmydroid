package io.github.dawgydawgydawg.findmydroid

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

class App : Application() {
    companion object {
        const val CH_GUARD = "guard"
        const val CH_ALERT = "alert"
        const val CH_INFO = "info"

        /** 15-minute check-in; also restarts the guard service if Android stopped it */
        fun scheduleHeartbeat(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<HeartbeatWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("heartbeat", ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun cancelHeartbeat(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("heartbeat")
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_GUARD, "Standby", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while Find My Droid keeps its connection to Nextcloud"
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Ringing and lost mode", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Full-screen alert while the phone rings or is in lost mode"
            setSound(null, null) // the siren is played separately on the alarm stream
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_INFO, "Problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When the phone is no longer paired"
        })
        PowerLog.init(this)
        if (Prefs(this).paired) scheduleHeartbeat(this)
    }
}
