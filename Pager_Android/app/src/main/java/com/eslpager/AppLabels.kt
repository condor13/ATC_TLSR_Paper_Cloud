package com.eslpager

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object AppLabels {
    private val cache = HashMap<String, String>()

    fun get(c: Context, pkg: String): String = cache.getOrPut(pkg) {
        val pm = c.packageManager
        try {
            val info = if (Build.VERSION.SDK_INT >= 33)
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        } catch (e: PackageManager.NameNotFoundException) {
            pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }
}
