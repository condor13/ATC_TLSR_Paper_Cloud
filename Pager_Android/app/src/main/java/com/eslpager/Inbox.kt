package com.eslpager

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phone notifications currently mirrored, newest last. Decides what the
 * pagers should show when one is posted or removed. Pure logic, unit tested.
 */
class Inbox {
    data class Item(val key: String, val message: Message, val alert: Boolean)

    sealed class Action {
        /** Show [message] (its unread count filled in). */
        data class Show(val message: Message, val flags: Int) : Action()
        /** Keep the screen, update the badge. */
        data class Unread(val count: Int) : Action()
        /** Back to the clock, with this many waiting. */
        data class Clock(val unread: Int) : Action()
        data object None : Action()
    }

    private val items = LinkedHashMap<String, Item>()
    var shownKey: String? = null
        private set

    /** Incoming calls are not "unread"; everything else is. */
    val unread get() = items.values.count { it.message.kind != Protocol.KIND_CALL }
    private val _unreadFlow = MutableStateFlow(0)
    val unreadFlow: StateFlow<Int> = _unreadFlow.asStateFlow()
    private fun changed() {
        _unreadFlow.value = unread
    }

    fun post(item: Item): Action {
        items.remove(item.key)
        items[item.key] = item
        shownKey = item.key
        changed()
        val call = item.message.kind == Protocol.KIND_CALL
        val flags = if (item.alert || call) Protocol.FLAG_ALERT else 0
        return Action.Show(item.message.copy(unread = unread), flags)
    }

    fun remove(key: String, clearOnDismiss: Boolean): Action {
        val gone = items.remove(key) ?: return Action.None
        changed()
        if (key != shownKey) return Action.Unread(unread)
        // a call that ends always leaves the screen; other notifications follow the setting
        if (!clearOnDismiss && gone.message.kind != Protocol.KIND_CALL) return Action.Unread(unread)
        val next = items.values.lastOrNull { it.message.kind != Protocol.KIND_CALL }
        return if (next == null) {
            shownKey = null
            Action.Clock(unread)
        } else {
            shownKey = next.key
            Action.Show(next.message.copy(unread = unread), 0)
        }
    }

    /** The ringing call, if any. */
    fun callKey(): String? = items.values.lastOrNull { it.message.kind == Protocol.KIND_CALL }?.key

    /** Everything but a ringing call counts as read (fed the pet on the pager). */
    fun markAllRead() {
        items.values.removeAll { it.message.kind != Protocol.KIND_CALL }
        if (shownKey != null && shownKey !in items) shownKey = null
        changed()
    }

    /** The user cleared the pager by hand: keep the list, show the clock. */
    fun cleared() {
        shownKey = null
    }

    fun clear() {
        items.clear()
        shownKey = null
        changed()
    }
}
