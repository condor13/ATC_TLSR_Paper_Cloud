package com.eslpager

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Mirrors phone notifications and calls to the pagers. Android keeps this
 * service bound while notification access is granted, which also keeps the
 * BLE links alive.
 */
class NotifyListener : NotificationListenerService() {
    private val app get() = PagerApp.instance
    private var lastContent: String? = null
    private var lastSentMs = 0L

    override fun onListenerConnected() {
        app.pagers.connectAll()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val s = app.prefs.value
        if (!s.forward || sbn.packageName == packageName) return
        val n = sbn.notification

        val message: Message = when (n.category) {
            Notification.CATEGORY_CALL -> {
                if (!s.calls) return
                if (!isRinging(n)) { // answered: the call screen can go
                    apply(app.inbox.remove(sbn.key, true))
                    return
                }
                val (caller, detail) = textOf(n)
                Message(caller.ifEmpty { "Unknown" }, detail, Protocol.KIND_CALL, Icons.CALL)
            }
            CATEGORY_MISSED_CALL -> {
                if (!s.calls) return
                val (caller, _) = textOf(n)
                val at = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(sbn.postTime))
                Message(caller.ifEmpty { "Unknown" }, "at $at", Protocol.KIND_MISSED, Icons.MISSED)
            }
            else -> {
                if (!shouldForward(sbn)) return
                val pkg = sbn.packageName
                if (pkg !in s.seenApps) app.prefs.update { it.copy(seenApps = it.seenApps + pkg) }
                if (pkg in s.mutedApps) return
                val (title, body) = extract(sbn) ?: return
                Message(title, body, Protocol.KIND_NOTE, AppIcons.forNotification(pkg, n.category))
            }
        }

        val content = "${sbn.key}|${message.title}|${message.body}"
        val now = System.currentTimeMillis()
        // Apps re-post the same notification often (updates, re-sorting): skip repeats
        if (content == lastContent && now - lastSentMs < 60_000) return
        lastContent = content
        lastSentMs = now

        apply(app.inbox.post(Inbox.Item(sbn.key, message, s.alert)))
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key == lastContent?.substringBefore('|')) lastContent = null
        apply(app.inbox.remove(sbn.key, app.prefs.value.clearOnDismiss))
    }

    private fun apply(a: Inbox.Action) {
        when (a) {
            is Inbox.Action.Show -> app.pagers.show(a.message, a.flags)
            is Inbox.Action.Unread -> app.pagers.unread(a.count)
            is Inbox.Action.Clock -> app.pagers.clock(a.unread)
            Inbox.Action.None -> Unit
        }
    }

    /** Ringing, as opposed to a call in progress. */
    private fun isRinging(n: Notification): Boolean {
        val type = n.extras.getInt(EXTRA_CALL_TYPE, 0)
        return if (type != 0) type == CALL_TYPE_INCOMING else n.fullScreenIntent != null
    }

    private fun textOf(n: Notification): Pair<String, String> {
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        return title to text
    }

    private fun shouldForward(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.isOngoing || !sbn.isClearable) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.category in setOf(
                Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE,
                Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STATUS,
            )
        ) return false
        // Silent updates of something already shown
        if (n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && sbn.key == app.inbox.shownKey) return false
        return true
    }

    /** Sender/title and the most useful text of a notification. */
    private fun extract(sbn: StatusBarNotification): Pair<String, String>? {
        val ex = sbn.notification.extras
        val appName = AppLabels.get(this, sbn.packageName)
        var title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        var body = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim().orEmpty()

        // Chat apps: take the newest message and its sender
        val messages = if (Build.VERSION.SDK_INT >= 33)
            ex.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
        else @Suppress("DEPRECATION") ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = messages?.lastOrNull() as? android.os.Bundle
        if (last != null) {
            last.getCharSequence("text")?.let { body = it.toString() }
            val sender = last.getCharSequence("sender")?.toString()
            val convo = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            title = when {
                convo != null && sender != null -> "$sender - $convo"
                sender != null -> sender
                else -> title
            }
        }

        if (title.isEmpty() && body.isEmpty()) return null
        if (title.isEmpty()) title = appName
        if (body.isEmpty()) {
            body = title
            title = appName
        }
        return title to body
    }

    private companion object {
        // Notification.CATEGORY_MISSED_CALL and the CallStyle extras are API 31; the values are stable
        const val CATEGORY_MISSED_CALL = "missed_call"
        const val EXTRA_CALL_TYPE = "android.callType"
        const val CALL_TYPE_INCOMING = 1
    }
}
