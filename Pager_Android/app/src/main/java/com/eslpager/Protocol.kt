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
    val OTA_SERVICE: UUID = uuid16(0x221f)
    val OTA_CHAR: UUID = uuid16(0x331f)
    val BATTERY_SERVICE: UUID = uuid16(0x180f)
    val BATTERY_CHAR: UUID = uuid16(0x2a19)
    val CCCD: UUID = uuid16(0x2902)

    const val NAME_PREFIX = "ESL_"
    const val TITLE_MAX = 32
    const val BODY_MAX = 256
    const val LABEL_MAX = 20
    const val EVENT_MAX = 40
    const val BATTERY_LOW = 20

    const val FLAG_FULL_REFRESH = 0x01
    const val FLAG_ALERT = 0x02

    const val KIND_NOTE = 0
    const val KIND_CALL = 1
    const val KIND_MISSED = 2

    const val SET_INVERSE = 1
    const val SET_AUTO_CLEAR = 2
    const val SET_LABEL = 3
    const val SET_RED = 4
    const val SET_BATTERY = 5
    const val SET_PET = 6
    const val SET_HARDWARE = 7

    /** Setting 7 bits: what is soldered to the LED pads (firmware 2.3+). */
    const val HW_BUTTONS = 0x01
    const val HW_SWAP = 0x02
    const val HW_COMMON_BLUE = 0x04
    /** Bits 3-4: which two pads have the buttons (Up pad first, before HW_SWAP), firmware 2.5+. */
    const val HW_PADS_MASK = 0x18
    const val HW_PADS_RED_GREEN = 0x00
    const val HW_PADS_BLUE_GREEN = 0x08
    const val HW_PADS_RED_BLUE = 0x10

    /** Button events the pager notifies on the RxTx characteristic: 0xB7, event. */
    const val EV_REJECT_CALL = 1
    const val EV_SILENCE = 2
    const val EV_DISMISSED = 3
    const val EV_FED = 4
    private const val EVENT_MARK = 0xB7

    const val BATTERY_AUTO = 0
    const val BATTERY_COIN = 1
    const val BATTERY_LIPO = 2

    private const val OP_BEGIN = 0x10
    private const val OP_APPEND = 0x11
    private const val OP_SHOW = 0x12
    private const val OP_DISMISS = 0x13
    private const val OP_SET_URI = 0x14
    private const val OP_ACK = 0x15
    private const val OP_MESSAGE = 0x16
    private const val OP_MESSAGE2 = 0x17
    private const val OP_UNREAD = 0x18
    private const val OP_SETTING = 0x19
    private const val OP_AMBIENT = 0x1A
    private const val OP_SCENE = 0x1B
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

    private fun ascii(s: String, max: Int) = toAscii(s).toByteArray(Charsets.US_ASCII).take(max).toByteArray()

    /**
     * Packets for one message (firmware 1.x). With a large MTU this is a single
     * 0x16 write, otherwise 0x10 / 0x11... / 0x12 chunks of at most [maxWrite] bytes.
     */
    fun message(title: String, body: String, flags: Int, maxWrite: Int): List<ByteArray> =
        message(Message(title, body), flags, maxWrite, v2 = false)

    /** Packets for one message; [v2] (firmware 2+) adds kind, icon and the unread count. */
    fun message(m: Message, flags: Int, maxWrite: Int, v2: Boolean): List<ByteArray> {
        val t = ascii(m.title, TITLE_MAX)
        val b = ascii(m.body, BODY_MAX)
        val extra = byteArrayOf(m.kind.toByte(), m.icon.toByte(), m.unread.coerceIn(0, 255).toByte())
        if (v2 && 6 + t.size + b.size <= maxWrite) {
            return listOf(byteArrayOf(OP_MESSAGE2.toByte(), flags.toByte()) + extra + t.size.toByte() + t + b)
        }
        if (!v2 && 3 + t.size + b.size <= maxWrite) {
            return listOf(byteArrayOf(OP_MESSAGE.toByte(), flags.toByte(), t.size.toByte()) + t + b)
        }
        val chunk = maxWrite - 1
        val out = mutableListOf(byteArrayOf(OP_BEGIN.toByte()) + t.take(chunk).toByteArray())
        b.toList().chunked(chunk).forEach { out += byteArrayOf(OP_APPEND.toByte()) + it.toByteArray() }
        out += if (v2) byteArrayOf(OP_SHOW.toByte(), flags.toByte()) + extra else byteArrayOf(OP_SHOW.toByte(), flags.toByte())
        return out
    }

    fun dismiss() = byteArrayOf(OP_DISMISS.toByte())
    fun ack() = byteArrayOf(OP_ACK.toByte())
    fun unread(n: Int) = byteArrayOf(OP_UNREAD.toByte(), n.coerceIn(0, 255).toByte())
    fun setting(key: Int, value: Int) = byteArrayOf(OP_SETTING.toByte(), key.toByte(), value.coerceIn(0, 255).toByte())
    fun label(text: String) = byteArrayOf(OP_SETTING.toByte(), SET_LABEL.toByte()) + ascii(text, LABEL_MAX)

    /** Clock screen extras. Unknown values: battery null, weather null. */
    fun ambient(a: Ambient): ByteArray {
        val w = a.weather
        return byteArrayOf(
            OP_AMBIENT.toByte(),
            (a.phoneBattery ?: 0xFF).toByte(),
            (w?.icon ?: 0).toByte(),
            (w?.tempC?.coerceIn(-99, 99) ?: -128).toByte(),
        ) + ascii(a.event.orEmpty(), EVENT_MAX)
    }

    /** Weather for the pet scene (firmware 2.2+), 22 bytes: see Firmware/src/pet.h. */
    fun scene(s: Scene): ByteArray {
        fun b(v: Int, lo: Int, hi: Int) = v.coerceIn(lo, hi).toByte()
        return byteArrayOf(
            OP_SCENE.toByte(),
            b(s.kind, 0, 255), b(s.intensity, 0, 3), b(s.cloud, 0, 100),
            b(s.windKmh, 0, 255), b(s.gustKmh, 0, 255), b(s.windX, -127, 127), b(s.feelsC, -99, 99),
            b(s.humidity, 0, 100), b(s.visibility100m, 0, 255),
            (s.sunriseMin and 0xff).toByte(), (s.sunriseMin shr 8).toByte(),
            (s.sunsetMin and 0xff).toByte(), (s.sunsetMin shr 8).toByte(),
            (s.minC?.coerceIn(-99, 99) ?: -128).toByte(), (s.maxC?.coerceIn(-99, 99) ?: -128).toByte(),
            b(s.rainChance, 0, 100), b(s.uv, 0, 255), b(s.snowCm, 0, 255), b(s.moonAge, 0, 29),
            b(s.season, 0, 3), (if (s.isDay) 1 else 0).toByte(),
        )
    }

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

    /** A button event notified by the pager, or null for any other notification. */
    fun parseEvent(v: ByteArray): Int? =
        if (v.size == 2 && (v[0].toInt() and 0xff) == EVENT_MARK) (v[1].toInt() and 0xff).takeIf { it in EV_REJECT_CALL..EV_FED } else null

    /** Info record read from the image characteristic; firmware 1.x returns a single byte. */
    fun parseInfo(v: ByteArray): PagerInfo? {
        if (v.size < 12) return null
        fun u(i: Int) = v[i].toInt() and 0xff
        val label = v.drop(12).take(LABEL_MAX).takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.US_ASCII)
        return PagerInfo(
            proto = u(0), fwMajor = u(1), fwMinor = u(2), model = u(3), colors = u(4),
            width = u(5) or (u(6) shl 8), height = u(7), inverse = u(8) != 0, autoClearMin = u(9),
            battery = u(10), redAccents = u(11) != 0, label = label,
            batteryType = if (v.size >= 35) u(32) else null,
            batteryMv = if (v.size >= 35) u(33) or (u(34) shl 8) else null,
            petDelayMin = if (v.size >= 36) u(35) else null,
            hardware = if (v.size >= 37) u(36) else null,
        )
    }

    // ---- firmware update (Firmware/src/ota.c) -------------------------------

    const val OTA_BANK = 0x20000
    const val OTA_BANK_SIZE = 0x20000
    const val OTA_MAX_IMAGE = 0x1FF00 // the last page of the bank is never written

    /** Telink images carry "KNLT" at offset 8. */
    fun isFirmwareImage(b: ByteArray) =
        b.size in 1024..OTA_MAX_IMAGE && b[8] == 'K'.code.toByte() && b[9] == 'N'.code.toByte() &&
            b[10] == 'L'.code.toByte() && b[11] == 'T'.code.toByte()

    /** Sum the pager computes over the whole bank (erased flash reads 0xFF), 16 bit. */
    fun otaSum(image: ByteArray): Int {
        var s = 0L
        for (x in image) s += x.toInt() and 0xff
        s += 0xFFL * (OTA_BANK_SIZE - image.size)
        return (s and 0xFFFF).toInt()
    }

    private fun addr(cmd: Int, a: Int) = byteArrayOf(cmd.toByte(), (a shr 24).toByte(), (a shr 16).toByte(), (a shr 8).toByte(), a.toByte())
    fun otaErase(sector: Int) = addr(1, OTA_BANK + sector * 0x1000)
    fun otaData(chunk: ByteArray) = byteArrayOf(3) + chunk
    fun otaWritePage(page: Int) = addr(2, OTA_BANK + page * 0x100)
    /** Puts the expected sum where command 7 compares it (bytes 5..6 of the read buffer). */
    fun otaStageSum(sum: Int) = byteArrayOf(3, 0, 0, 0, 0, 0, (sum shr 8).toByte(), sum.toByte())
    fun otaLoadStaged() = addr(5, 0)
    fun otaChecksum() = byteArrayOf(6)
    fun otaFlash() = byteArrayOf(7, 0xC0.toByte(), 0x01, 0xCE.toByte(), 0xED.toByte())
}

/** One message for the pager. [unread]: notifications waiting on the phone, this one included. */
data class Message(
    val title: String,
    val body: String,
    val kind: Int = Protocol.KIND_NOTE,
    val icon: Int = Icons.NONE,
    val unread: Int = 0,
)

data class Weather(val icon: Int, val tempC: Int, val scene: Scene? = null)

/** Weather kinds of the pet scene (Firmware/src/pet.h PET_WX_*). */
object Sky {
    const val UNKNOWN = 0
    const val CLEAR = 1
    const val PARTLY = 2
    const val CLOUDY = 3
    const val FOG = 4
    const val DRIZZLE = 5
    const val RAIN = 6
    const val FREEZING = 7
    const val SNOW = 8
    const val THUNDER = 10
    const val HAIL = 11

    /** WMO weather code (Open-Meteo) to kind and intensity 0..3. */
    fun forWeatherCode(code: Int): Pair<Int, Int> = when (code) {
        0 -> CLEAR to 0
        1 -> CLEAR to 0
        2 -> PARTLY to 0
        3 -> CLOUDY to 0
        45, 48 -> FOG to 0
        51 -> DRIZZLE to 0
        53 -> DRIZZLE to 1
        55 -> DRIZZLE to 2
        56, 57 -> FREEZING to 0
        61 -> RAIN to 0
        63 -> RAIN to 1
        65 -> RAIN to 2
        66 -> FREEZING to 1
        67 -> FREEZING to 2
        71, 77 -> SNOW to 0
        73 -> SNOW to 1
        75 -> SNOW to 2
        80 -> RAIN to 0
        81 -> RAIN to 1
        82 -> RAIN to 3
        85 -> SNOW to 1
        86 -> SNOW to 2
        95 -> THUNDER to 1
        96 -> HAIL to 1
        99 -> HAIL to 2
        else -> UNKNOWN to 0
    }
}

/** Everything the pet scene reacts to. Minutes are local time after midnight. */
data class Scene(
    val kind: Int,
    val intensity: Int = 0,
    val cloud: Int = 0,
    val windKmh: Int = 0,
    val gustKmh: Int = 0,
    /** East-west part of the wind, km/h; + = blowing towards the east (right on the pager). */
    val windX: Int = 0,
    val feelsC: Int = 15,
    val humidity: Int = 50,
    val visibility100m: Int = 255,
    val sunriseMin: Int = 0,
    val sunsetMin: Int = 0,
    val minC: Int? = null,
    val maxC: Int? = null,
    val rainChance: Int = 0,
    val uv: Int = 0,
    val snowCm: Int = 0,
    val moonAge: Int = 0,
    val season: Int = 0,
    val isDay: Boolean = true,
)

/** Clock screen extras the phone pushes. */
data class Ambient(val phoneBattery: Int? = null, val weather: Weather? = null, val event: String? = null)

data class PagerInfo(
    val proto: Int,
    val fwMajor: Int,
    val fwMinor: Int,
    val model: Int,
    val colors: Int,
    val width: Int,
    val height: Int,
    val inverse: Boolean,
    val autoClearMin: Int,
    val battery: Int,
    val redAccents: Boolean,
    val label: String,
    /** Firmware 2.1+: how the pager turns voltage into percent (Protocol.BATTERY_*). */
    val batteryType: Int? = null,
    val batteryMv: Int? = null,
    /** Firmware 2.2+: minutes on the clock before the pet scene, 0 = never. */
    val petDelayMin: Int? = null,
    /** Firmware 2.3+: HW_* bits, LEDs (0) or buttons on the LED pads. */
    val hardware: Int? = null,
) {
    val version get() = "$fwMajor.$fwMinor"
}

/** Icon numbers of the firmware (Firmware/src/pager.h ICON_*) and their Material Icons code points. */
object Icons {
    const val NONE = 0
    const val CHAT = 1
    const val MAIL = 2
    const val CALL = 3
    const val MISSED = 4
    const val EVENT = 5
    const val BELL = 6
    const val ALARM = 7
    const val DELIVERY = 8
    const val GROUP = 9
    const val MUSIC = 10
    const val MONEY = 11
    const val PLACE = 12
    const val WARNING = 13
    const val BATTERY = 14
    const val NEWS = 15
    const val VIDEO = 16
    const val LOCK = 17
    const val PERSON = 18
    const val PHONE = 19
    const val SUN = 20
    const val PARTLY = 21
    const val CLOUD = 22
    const val RAIN = 23
    const val SNOW = 24
    const val STORM = 25
    const val FOG = 26

    private val codepoints = intArrayOf(
        0, 0xe0b7, 0xe158, 0xe61d, 0xe61f, 0xe878, 0xe7f4, 0xe855, 0xe558, 0xe7ef, 0xe405, 0xef63, 0xe55f,
        0xe002, 0xe19c, 0xef42, 0xe1c4, 0xe897, 0xe7fd, 0xe32c, 0xe430, 0xe3dd, 0xe2bd, 0xf1ad, 0xeb3b, 0xebdb, 0xe818,
    )

    /** Text to draw with the pager_icons font. */
    fun glyph(icon: Int): String = if (icon in 1 until codepoints.size) String(Character.toChars(codepoints[icon])) else ""

    /** WMO weather code (Open-Meteo) to an icon. */
    fun forWeatherCode(code: Int): Int = when (code) {
        0 -> SUN
        1, 2 -> PARTLY
        3 -> CLOUD
        45, 48 -> FOG
        in 51..67, in 80..82 -> RAIN
        in 71..77, 85, 86 -> SNOW
        in 95..99 -> STORM
        else -> CLOUD
    }
}
