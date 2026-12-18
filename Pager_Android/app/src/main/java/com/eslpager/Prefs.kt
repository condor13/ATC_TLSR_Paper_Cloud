package com.eslpager

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A pager the app talks to. Its label, inverse etc. live on the pager itself (PagerInfo). */
data class PagerConfig(
    val address: String,
    val name: String,          // ESL_XXXXXX, the BLE name
    val mirror: Boolean = true, // phone notifications go to this pager
)

data class Settings(
    val pagers: List<PagerConfig> = emptyList(),
    val forward: Boolean = true,          // mirror phone notifications
    val alert: Boolean = true,            // blink the pager LED for new ones
    val clearOnDismiss: Boolean = true,   // dismissed on the phone -> next one, or the clock
    val calls: Boolean = true,            // incoming and missed calls
    val phoneBattery: Boolean = true,     // clock screen extras
    val calendar: Boolean = false,
    val weather: Boolean = false,
    val lowBatteryWarning: Boolean = true, // phone notification when a pager runs low
    val mutedApps: Set<String> = emptySet(),
    val seenApps: Set<String> = emptySet(), // apps that posted something, for the list
)

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("pager", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()
    val value get() = _settings.value

    private fun load(): Settings {
        var pagers = sp.getStringSet("pagers", null)?.mapNotNull { decode(it) }?.sortedBy { it.name }
        if (pagers == null) { // version 1 stored a single pager
            val a = sp.getString("address", null)
            pagers = if (a != null) listOf(PagerConfig(a, sp.getString("name", null) ?: a)) else emptyList()
        }
        return Settings(
            pagers = pagers,
            forward = sp.getBoolean("forward", true),
            alert = sp.getBoolean("alert", true),
            clearOnDismiss = sp.getBoolean("clearOnDismiss", true),
            calls = sp.getBoolean("calls", true),
            phoneBattery = sp.getBoolean("phoneBattery", true),
            calendar = sp.getBoolean("calendar", false),
            weather = sp.getBoolean("weather", false),
            lowBatteryWarning = sp.getBoolean("lowBatteryWarning", true),
            mutedApps = sp.getStringSet("muted", emptySet())!!.toSet(),
            seenApps = sp.getStringSet("seen", emptySet())!!.toSet(),
        )
    }

    private fun encode(p: PagerConfig) = "${p.address}\t${p.name}\t${if (p.mirror) 1 else 0}"
    private fun decode(s: String): PagerConfig? {
        val f = s.split('\t')
        if (f.size < 2) return null
        return PagerConfig(f[0], f[1], f.getOrNull(2) != "0")
    }

    fun update(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        _settings.value = s
        sp.edit()
            .putStringSet("pagers", s.pagers.map(::encode).toSet())
            .remove("address").remove("name")
            .putBoolean("forward", s.forward)
            .putBoolean("alert", s.alert)
            .putBoolean("clearOnDismiss", s.clearOnDismiss)
            .putBoolean("calls", s.calls)
            .putBoolean("phoneBattery", s.phoneBattery)
            .putBoolean("calendar", s.calendar)
            .putBoolean("weather", s.weather)
            .putBoolean("lowBatteryWarning", s.lowBatteryWarning)
            .putStringSet("muted", s.mutedApps)
            .putStringSet("seen", s.seenApps)
            .apply()
    }

    fun addPager(address: String, name: String) = update { s ->
        if (s.pagers.any { it.address == address }) s
        else s.copy(pagers = (s.pagers + PagerConfig(address, name)).sortedBy { it.name })
    }

    fun removePager(address: String) = update { s -> s.copy(pagers = s.pagers.filter { it.address != address }) }

    fun setMirror(address: String, on: Boolean) = update { s ->
        s.copy(pagers = s.pagers.map { if (it.address == address) it.copy(mirror = on) else it })
    }
}
