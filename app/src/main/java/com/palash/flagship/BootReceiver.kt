package com.palash.flagship

import android.app.*
import android.content.*

/** Props reset on reboot, so post a "tap to reapply" notification. Opening the app reconnects and reapplies. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("reapply", "Reapply toggles", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            1,
            Notification.Builder(c, "reapply")
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("Reapply flagship toggles")
                .setContentText("Tap to reconnect and restore your effects")
                .setContentIntent(pi).setAutoCancel(true).build()
        )
    }
}
