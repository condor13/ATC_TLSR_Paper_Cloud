package com.eslpager

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Phone notifications of the app itself (pager battery running low). */
object Alerts {
    private const val CHANNEL = "pager_battery"
    private val warned = HashSet<String>()

    fun pagerBattery(context: Context, link: LinkState, level: Int, enabled: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val id = link.address.hashCode()
        if (level > Protocol.BATTERY_LOW + 10) { // recovered (new battery)
            if (warned.remove(link.address)) nm.cancel(id)
            return
        }
        if (!enabled || level > Protocol.BATTERY_LOW || link.address in warned) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        warned += link.address
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Pager battery", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pager)
            .setContentTitle("${link.title} battery low")
            .setContentText("$level% left. Replace the coin cell soon.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
    }
}
