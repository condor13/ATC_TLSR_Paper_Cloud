package com.eslpager

import android.app.Notification
import android.app.PendingIntent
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
        active = this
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
                    PagerEvents.callEnded(this)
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

    override fun onListenerDisconnected() {
        if (active === this) active = null
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.notification.category == Notification.CATEGORY_CALL) PagerEvents.callEnded(this)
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

    /** Press the call notification's decline (or hang up) button. */
    private fun declineCall(key: String): Boolean {
        val sbn = findActive(key) ?: return false
        val n = sbn.notification
        val pi: PendingIntent? = extraIntent(n, EXTRA_DECLINE_INTENT) ?: extraIntent(n, EXTRA_HANG_UP_INTENT)
            ?: n.actions?.firstOrNull { a -> DECLINE_WORDS.containsMatchIn(a.title?.toString().orEmpty()) }?.actionIntent
        if (pi == null) return false
        return try {
            pi.send()
            true
        } catch (e: PendingIntent.CanceledException) {
            false
        }
    }

    private fun findActive(key: String): StatusBarNotification? =
        try { getActiveNotifications(arrayOf(key))?.firstOrNull() } catch (e: Exception) { null }

    private fun extraIntent(n: Notification, name: String): PendingIntent? =
        if (Build.VERSION.SDK_INT >= 33) n.extras.getParcelable(name, PendingIntent::class.java)
        else @Suppress("DEPRECATION") n.extras.getParcelable(name)

    companion object {
        private var active: NotifyListener? = null

        /** Decline the call shown by notification [key]; false when that is not possible. */
        fun decline(key: String) = active?.declineCall(key) ?: false

        /** Remove notification [key] from the phone; false without notification access. */
        fun cancel(key: String): Boolean {
            val l = active ?: return false
            if (l.findActive(key) == null) return false
            return try { l.cancelNotification(key); true } catch (e: Exception) { false }
        }

        private val DECLINE_WORDS = Regex("decline|reject|hang ?up|dismiss|end call", RegexOption.IGNORE_CASE)
        private const val EXTRA_DECLINE_INTENT = "android.declineIntent"
        private const val EXTRA_HANG_UP_INTENT = "android.hangUpIntent"
        // Notification.CATEGORY_MISSED_CALL and the CallStyle extras are API 31; the values are stable
        private const val CATEGORY_MISSED_CALL = "missed_call"
        private const val EXTRA_CALL_TYPE = "android.callType"
        private const val CALL_TYPE_INCOMING = 1
    }
}
