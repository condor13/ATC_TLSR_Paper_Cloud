package com.eslpager

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The connections to every pager in the app, kept in step with [Prefs].
 * Notifications go to the pagers that mirror; written messages go to all.
 */
class Pagers(
    private val context: Context,
    private val prefs: Prefs,
    private val ambient: () -> Ambient?,
    private val events: (PagerLink, Int) -> Unit = { _, _ -> },
) {
    private val _links = MutableStateFlow<List<PagerLink>>(emptyList())
    val links: StateFlow<List<PagerLink>> = _links.asStateFlow()

    /** Last thing sent to the mirroring pagers, re-sent to one that (re)connects. */
    private var current: Pair<Message, Int>? = null

    fun sync() {
        val wanted = prefs.value.pagers
        val keep = _links.value.filter { l -> wanted.any { it.address == l.address } }
        _links.value.filter { it !in keep }.forEach { it.close() }
        val added = wanted.filter { w -> keep.none { it.address == w.address } }.map { w ->
            PagerLink(context, w.address, w.name, onReady = ::onReady, onBattery = ::onBattery, onEvent = ::onEvent)
        }
        _links.value = (keep + added).sortedBy { it.state.value.name }
        added.forEach { it.connect() }
    }

    fun get(address: String?) = _links.value.firstOrNull { it.address == address }

    fun connectAll() = _links.value.forEach { it.connect() }

    private fun mirroring() = _links.value.filter { l -> prefs.value.pagers.any { it.address == l.address && it.mirror } }

    fun show(m: Message, flags: Int) {
        current = m to flags
        mirroring().forEach { it.show(m, flags) }
    }

    fun unread(n: Int) {
        current = current?.let { (m, f) -> m.copy(unread = n) to f }
        mirroring().forEach { it.unread(n) }
    }

    fun clock(unread: Int) {
        current = null
        mirroring().forEach { it.clock(unread) }
    }

    /** A message written in the app: every pager. */
    fun showAll(m: Message, flags: Int, onDone: (Boolean) -> Unit) {
        val targets = _links.value
        if (targets.isEmpty()) return onDone(false)
        var left = targets.size
        var any = false
        targets.forEach { l ->
            l.show(m, flags) { ok ->
                synchronized(this) {
                    any = any || ok
                    if (--left == 0) onDone(any)
                }
            }
        }
    }

    fun pushAmbient(a: Ambient) = _links.value.forEach { if (it.state.value.connected) it.ambient(a) }

    private fun onReady(link: PagerLink) {
        ambient()?.let { link.ambient(it) }
        // a pager that was out of range catches up with the newest message
        val c = current
        if (c != null && link in mirroring() && link.shown.value?.message != c.first) link.show(c.first, c.second and Protocol.FLAG_ALERT.inv())
    }

    private fun onEvent(link: PagerLink, ev: Int) = events(link, ev)

    private fun onBattery(link: PagerLink, level: Int) {
        Alerts.pagerBattery(context, link.state.value, level, prefs.value.lowBatteryWarning)
    }
}
