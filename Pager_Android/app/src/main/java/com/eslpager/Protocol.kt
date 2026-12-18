package com.eslpager

import java.text.Normalizer
import java.util.TimeZone
import java.util.UUID

/** BLE protocol of the ATC_TLSR_Paper pager firmware (see Firmware/src/epd_ble_service.c). */
object Protocol {
    val EPD_SERVICE: UUID = UUID.fromString("13187b10-eba9-a3ba-044e-83d3217d9a38")
    val EPD_CHAR: UUID = UUID.fromString("4b646063-6264-f3a7-8941-e65356ea82fe")
    val RXTX_SERVICE: UUID = uuid16(0x1f10)
    val RXTX_CHAR: UUID = uuid16(0x1f1f)
    val BATTERY_SERVICE: UUID = uuid16(0x180f)
    val BATTERY_CHAR: UUID = uuid16(0x2a19)
    val CCCD: UUID = uuid16(0x2902)

    const val NAME_PREFIX = "ESL_"
    const val TITLE_MAX = 32
    const val BODY_MAX = 256

    const val FLAG_FULL_REFRESH = 0x01
    const val FLAG_ALERT = 0x02

    private const val OP_BEGIN = 0x10
    private const val OP_APPEND = 0x11
    private const val OP_SHOW = 0x12
    private const val OP_DISMISS = 0x13
    private const val OP_SET_URI = 0x14
    private const val OP_ACK = 0x15
    private const val OP_MESSAGE = 0x16
    private const val OP_SET_TIME = 0xDD

    /** NFC tap link that opens this app; the tag appends "#ESL_XXXXXX". */
    const val APP_TAP_URI = "eslpager://open"

    private fun uuid16(v: Int) = UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", v))

    /** The pager fonts are printable ASCII only. */
    fun toAscii(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFKD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('\u2018', '\'').replace('\u2019', '\'').replace('\u201c', '"').replace('\u201d', '"')
            .replace('\u2013', '-').replace('\u2014', '-').replace("\u2026", "...").replace("\u00df", "ss")
            .replace("\u00a0", " ")
        val out = StringBuilder()
        for (c in n) if (c == '\n' || c.code in 0x20..0x7e) out.append(c)
        return out.toString().replace(Regex("[ \\t]+"), " ").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    /**
     * Packets for one message. With a large MTU this is a single 0x16 write,
     * otherwise 0x10 / 0x11... / 0x12 chunks of at most [maxWrite] bytes.
     */
    fun message(title: String, body: String, flags: Int, maxWrite: Int): List<ByteArray> {
        val t = toAscii(title).toByteArray(Charsets.US_ASCII).take(TITLE_MAX).toByteArray()
        val b = toAscii(body).toByteArray(Charsets.US_ASCII).take(BODY_MAX).toByteArray()
        if (3 + t.size + b.size <= maxWrite) {
            return listOf(byteArrayOf(OP_MESSAGE.toByte(), flags.toByte(), t.size.toByte()) + t + b)
        }
        val chunk = maxWrite - 1
        val out = mutableListOf(byteArrayOf(OP_BEGIN.toByte()) + t.take(chunk).toByteArray())
        b.toList().chunked(chunk).forEach { out += byteArrayOf(OP_APPEND.toByte()) + it.toByteArray() }
        out += byteArrayOf(OP_SHOW.toByte(), flags.toByte())
        return out
    }

    fun dismiss() = byteArrayOf(OP_DISMISS.toByte())
    fun ack() = byteArrayOf(OP_ACK.toByte())

    /** NFC tap link: NDEF URI identifier code + rest; null clears it. */
    fun tapUri(uri: String?): ByteArray {
        if (uri == null) return byteArrayOf(OP_SET_URI.toByte(), 0xFF.toByte())
        val prefixes = listOf("https://www." to 0x02, "http://www." to 0x01, "https://" to 0x04, "http://" to 0x03)
        val (code, rest) = prefixes.firstOrNull { uri.startsWith(it.first) }
            ?.let { it.second to uri.removePrefix(it.first) } ?: (0x00 to uri)
        return byteArrayOf(OP_SET_URI.toByte(), code.toByte()) + rest.toByteArray(Charsets.US_ASCII).take(63).toByteArray()
    }

    /** The pager clock shows local wall time. */
    fun setTime(nowMs: Long = System.currentTimeMillis()): ByteArray {
        val local = (nowMs + TimeZone.getDefault().getOffset(nowMs)) / 1000
        return byteArrayOf(
            OP_SET_TIME.toByte(),
            (local shr 24).toByte(), (local shr 16).toByte(), (local shr 8).toByte(), local.toByte()
        )
    }
}
