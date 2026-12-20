package com.eslpager

import org.junit.Assert.assertEquals
import org.junit.Test

class InboxTest {
    private fun note(key: String, t: String = key) = Inbox.Item(key, Message(t, "body $t", icon = Icons.CHAT), alert = true)
    private fun call(key: String) = Inbox.Item(key, Message("Mom", "", Protocol.KIND_CALL, Icons.CALL), alert = false)

    @Test
    fun unreadCountsAndNextOnRemove() {
        val b = Inbox()
        assertEquals(Inbox.Action.Show(note("a").message.copy(unread = 1), Protocol.FLAG_ALERT), b.post(note("a")))
        b.post(note("b"))
        val s = b.post(note("c")) as Inbox.Action.Show
        assertEquals(3, s.message.unread)
        // an older one read on the phone: only the badge changes
        assertEquals(Inbox.Action.Unread(2), b.remove("a", clearOnDismiss = true))
        // the shown one read: the next newest comes back, without blinking
        assertEquals(Inbox.Action.Show(note("b").message.copy(unread = 1), 0), b.remove("c", clearOnDismiss = true))
        assertEquals(Inbox.Action.Clock(0), b.remove("b", clearOnDismiss = true))
        assertEquals(Inbox.Action.None, b.remove("zzz", clearOnDismiss = true))
    }

    @Test
    fun keepScreenWhenClearOnDismissIsOff() {
        val b = Inbox()
        b.post(note("a"))
        assertEquals(Inbox.Action.Unread(0), b.remove("a", clearOnDismiss = false))
    }

    @Test
    fun callsAlwaysLeaveAndDoNotCount() {
        val b = Inbox()
        b.post(note("a"))
        val s = b.post(call("call")) as Inbox.Action.Show
        assertEquals(Protocol.FLAG_ALERT, s.flags) // calls always blink
        assertEquals(1, s.message.unread)
        assertEquals(Inbox.Action.Show(note("a").message.copy(unread = 1), 0), b.remove("call", clearOnDismiss = false))
    }

    @Test
    fun feedingMarksReadButKeepsTheCall() {
        val b = Inbox()
        b.post(note("a"))
        b.post(note("b"))
        assertEquals(null, b.callKey())
        b.post(call("call"))
        assertEquals("call", b.callKey())
        b.markAllRead()
        assertEquals(0, b.unread)
        assertEquals("call", b.shownKey)
        assertEquals(Inbox.Action.None, b.remove("a", clearOnDismiss = true))
    }

    @Test
    fun repostMovesToNewest() {
        val b = Inbox()
        b.post(note("a"))
        b.post(note("b"))
        b.post(note("a", "a2"))
        assertEquals(Inbox.Action.Show(note("b").message.copy(unread = 1), 0), b.remove("a", clearOnDismiss = true))
    }

    @Test
    fun icons() {
        assertEquals(Icons.CHAT, AppIcons.forNotification("com.whatsapp", null))
        assertEquals(Icons.MAIL, AppIcons.forNotification("com.google.android.gm", null))
        assertEquals(Icons.DELIVERY, AppIcons.forNotification("com.ups.mobile.android", null))
        assertEquals(Icons.EVENT, AppIcons.forNotification("x.y", android.app.Notification.CATEGORY_EVENT))
        assertEquals(Icons.BELL, AppIcons.forNotification("org.example.thing", null))
    }
}
