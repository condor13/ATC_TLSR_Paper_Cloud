package com.eslpager

import android.app.Application

class PagerApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var link: PagerLink
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        link = PagerLink(this)
        link.setDevice(prefs.value.deviceAddress, prefs.value.deviceName)
    }

    companion object {
        lateinit var instance: PagerApp
            private set
    }
}
