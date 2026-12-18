package com.eslpager

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val deviceAddress: String? = null,
    val deviceName: String? = null,
    val forward: Boolean = true,          // mirror phone notifications
    val alert: Boolean = true,            // blink the pager LED for new ones
    val clearOnDismiss: Boolean = true,   // dismissed on the phone -> back to clock
    val mutedApps: Set<String> = emptySet(),
    val seenApps: Set<String> = emptySet(), // apps that posted something, for the list
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("pager", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val value get() = _settings.value

    private fun load() = Settings(
        deviceAddress = sp.getString("address", null),
        deviceName = sp.getString("name", null),
        forward = sp.getBoolean("forward", true),
        alert = sp.getBoolean("alert", true),
        clearOnDismiss = sp.getBoolean("clearOnDismiss", true),
        mutedApps = sp.getStringSet("muted", emptySet())!!.toSet(),
        seenApps = sp.getStringSet("seen", emptySet())!!.toSet(),
    )

    fun update(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        _settings.value = s
        sp.edit()
            .putString("address", s.deviceAddress)
            .putString("name", s.deviceName)
            .putBoolean("forward", s.forward)
            .putBoolean("alert", s.alert)
            .putBoolean("clearOnDismiss", s.clearOnDismiss)
            .putStringSet("muted", s.mutedApps)
            .putStringSet("seen", s.seenApps)
            .apply()
    }
}
