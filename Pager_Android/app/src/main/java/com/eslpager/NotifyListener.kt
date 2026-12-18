package com.eslpager

import android.app.Notification
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Mirrors phone notifications to the pager. Android keeps this service bound
 * while notification access is granted, which also keeps the BLE link alive.
 */
class NotifyListener : NotificationListenerService() {
    private val app get() = PagerApp.instance
    private var lastKey: String? = null
    private var lastContent: String? = null
    private var lastSentMs = 0L

    override fun onListenerConnected() {
        app.link.connect()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val s = app.prefs.value
        if (!s.forward || !shouldForward(sbn)) return

        val pkg = sbn.packageName
        if (pkg !in s.seenApps) app.prefs.update { it.copy(seenApps = it.seenApps + pkg) }
        if (pkg in s.mutedApps) return

        val (title, body) = extract(sbn) ?: return
        val content = "$pkg|$title|$body"
        val now = System.currentTimeMillis()
        // Apps re-post the same notification often (updates, re-sorting): skip repeats
        if (content == lastContent && now - lastSentMs < 60_000) return
        lastContent = content
        lastSentMs = now
        lastKey = sbn.key

        app.link.sendMessage(title, body, if (s.alert) Protocol.FLAG_ALERT else 0)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // Read/dismissed on the phone: no need to keep it on the pager
        if (app.prefs.value.clearOnDismiss && sbn.key == lastKey) {
            lastKey = null
            lastContent = null
            app.link.dismiss()
        }
    }

    private fun shouldForward(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification
        if (sbn.packageName == packageName) return false
        if (sbn.isOngoing || !sbn.isClearable) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.category in setOf(
                Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE,
                Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STATUS,
            )
        ) return false
        // Silent updates of something already shown
        if (n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && sbn.key == lastKey) return false
        return true
    }

    /** Sender/title and the most useful text of a notification. */
    private fun extract(sbn: StatusBarNotification): Pair<String, String>? {
        val ex = sbn.notification.extras
        val appName = appLabel(sbn.packageName)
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

    private fun appLabel(pkg: String): String = AppLabels.get(this, pkg)
}
