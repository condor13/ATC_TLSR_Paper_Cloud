package com.eslpager

import android.app.Notification

/** Picks a generic icon for a notification from its category and the app. */
object AppIcons {
    private val byPackage = listOf(
        listOf("whatsapp", "telegram", "signal", "messag", "sms", "mms", "viber", "threema", "wire", "chat", "discord", "slack", "teams", "element") to Icons.CHAT,
        listOf("gm", "mail", "outlook", "proton", "fastmail", "tutanota", "k9", "spark") to Icons.MAIL,
        listOf("calendar", "agenda") to Icons.EVENT,
        listOf("clock", "alarm", "timer") to Icons.ALARM,
        listOf("amazon", "dhl", "ups", "fedex", "dpd", "hermes", "postnl", "parcel", "track", "shipping", "deliver") to Icons.DELIVERY,
        listOf("facebook", "instagram", "twitter", "mastodon", "reddit", "linkedin", "bluesky", "snapchat", "tiktok") to Icons.GROUP,
        listOf("spotify", "music", "soundcloud", "deezer", "tidal", "podcast") to Icons.MUSIC,
        listOf("bank", "paypal", "revolut", "wise", "n26", "monzo", "wallet", "finance", "pay") to Icons.MONEY,
        listOf("maps", "uber", "lyft", "bolt", "transit", "navigation", "waze") to Icons.PLACE,
        listOf("youtube", "netflix", "twitch", "video", "prime") to Icons.VIDEO,
        listOf("news", "rss", "feedly") to Icons.NEWS,
        listOf("authenticator", "authy", "bitwarden", "1password", "keepass", "lastpass", "2fa", "otp") to Icons.LOCK,
    )

    fun forNotification(pkg: String, category: String?): Int {
        when (category) {
            Notification.CATEGORY_MESSAGE -> return Icons.CHAT
            Notification.CATEGORY_EMAIL -> return Icons.MAIL
            Notification.CATEGORY_EVENT, Notification.CATEGORY_REMINDER -> return Icons.EVENT
            Notification.CATEGORY_ALARM -> return Icons.ALARM
            Notification.CATEGORY_SOCIAL -> return Icons.GROUP
            Notification.CATEGORY_NAVIGATION -> return Icons.PLACE
            Notification.CATEGORY_ERROR -> return Icons.WARNING
            Notification.CATEGORY_CALL -> return Icons.CALL
        }
        val p = pkg.lowercase()
        val parts = p.split('.')
        for ((keys, icon) in byPackage) {
            // whole name parts for short keys ("gm", "pay"), substrings for longer ones
            if (keys.any { k -> if (k.length <= 3) k in parts else p.contains(k) }) return icon
        }
        return Icons.BELL
    }
}
