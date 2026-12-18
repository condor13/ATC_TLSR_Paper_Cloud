package com.eslpager

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

object Permissions {
    val bluetooth: Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun hasBluetooth(c: Context) = bluetooth.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun hasNotificationAccess(c: Context): Boolean {
        val flat = Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(c, NotifyListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }
}
