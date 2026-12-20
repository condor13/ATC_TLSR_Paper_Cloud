package com.eslpager

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

class PagerApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var pagers: Pagers
        private set
    lateinit var ambient: AmbientSource
        private set
    val inbox = Inbox()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        pagers = Pagers(this, prefs, { if (::ambient.isInitialized) ambient.value.value else null }) { _, ev -> PagerEvents.handle(this, ev) }
        ambient = AmbientSource(this, prefs) { pagers.pushAmbient(it) }
        pagers.sync()
        ambient.start()
        scope.launch { prefs.settings.distinctUntilChangedBy { it.pagers.map { p -> p.address } }.collect { pagers.sync() } }
        scope.launch {
            prefs.settings.distinctUntilChangedBy { Triple(it.phoneBattery, it.calendar, it.weather) }.collect { ambient.refresh() }
        }
    }

    companion object {
        lateinit var instance: PagerApp
            private set
    }
}
