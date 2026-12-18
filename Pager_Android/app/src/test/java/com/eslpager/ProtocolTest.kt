package com.eslpager

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Byte layout must match Firmware/src/epd_ble_service.c */
class ProtocolTest {
    private fun bytes(vararg v: Int) = v.map { it.toByte() }.toByteArray()

    @Test
    fun singleWriteMessage() {
        val p = Protocol.message("Mom", "On my way!", Protocol.FLAG_ALERT, maxWrite = 244)
        assertEquals(1, p.size)
        assertArrayEquals(bytes(0x16, 0x02, 3) + "MomOn my way!".toByteArray(), p[0])
    }

    @Test
    fun chunkedWhenMtuIsSmall() {
        val body = "x".repeat(40)
        val p = Protocol.message("Mom", body, 0, maxWrite = 20)
        assertArrayEquals(bytes(0x10) + "Mom".toByteArray(), p.first())
        assertEquals(0x11, p[1][0].toInt())
        assertEquals(body, p.drop(1).dropLast(1).joinToString("") { String(it, 1, it.size - 1) })
        assertArrayEquals(bytes(0x12, 0x00), p.last())
        p.forEach { assert(it.size <= 20) }
    }

    @Test
    fun asciiOnly() {
        assertEquals("Cafe \"ok\" - 5... ss", Protocol.toAscii("Caf\u00e9 \u201cok\u201d \u2014 5\u2026 \u00df \ud83d\ude00"))
    }

    @Test
    fun limits() {
        val p = Protocol.message("t".repeat(50), "b".repeat(400), 0, maxWrite = 400)[0]
        assertEquals(32, p[2].toInt())
        assertEquals(3 + 32 + 256, p.size)
    }

    @Test
    fun tapUri() {
        assertArrayEquals(bytes(0x14, 0x00) + "eslpager://open".toByteArray(), Protocol.tapUri(Protocol.APP_TAP_URI))
        assertArrayEquals(bytes(0x14, 0x04) + "x.io/p".toByteArray(), Protocol.tapUri("https://x.io/p"))
        assertArrayEquals(bytes(0x14, 0xFF), Protocol.tapUri(null))
    }

    @Test
    fun timeIsLocalBigEndian() {
        val p = Protocol.setTime(0L)
        assertEquals(0xDD, p[0].toInt() and 0xff)
        val v = p.drop(1).fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
        assertEquals(java.util.TimeZone.getDefault().getOffset(0L) / 1000L, v)
    }
}
