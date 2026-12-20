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

    @Test
    fun messageV2() {
        val m = Message("Mom", "Hi", Protocol.KIND_MISSED, Icons.MISSED, unread = 3)
        val p = Protocol.message(m, Protocol.FLAG_ALERT, maxWrite = 244, v2 = true)
        assertEquals(1, p.size)
        assertArrayEquals(bytes(0x17, 0x02, 2, 4, 3, 3) + "MomHi".toByteArray(), p[0])
        // chunked: 0x12 carries kind, icon, unread
        val c = Protocol.message(m.copy(body = "y".repeat(60)), 0, maxWrite = 20, v2 = true)
        assertArrayEquals(bytes(0x12, 0x00, 2, 4, 3), c.last())
    }

    @Test
    fun settingsAndExtras() {
        assertArrayEquals(bytes(0x19, 1, 1), Protocol.setting(Protocol.SET_INVERSE, 1))
        assertArrayEquals(bytes(0x19, 2, 15), Protocol.setting(Protocol.SET_AUTO_CLEAR, 15))
        assertArrayEquals(bytes(0x19, 3) + "Kitchen".toByteArray(), Protocol.label("Kitchen"))
        assertArrayEquals(bytes(0x18, 5), Protocol.unread(5))
        assertArrayEquals(
            bytes(0x1A, 82, Icons.RAIN, -3) + "14:30 Standup".toByteArray(),
            Protocol.ambient(Ambient(82, Weather(Icons.RAIN, -3), "14:30 Standup")),
        )
        assertArrayEquals(bytes(0x1A, 0xFF, 0, -128), Protocol.ambient(Ambient()))
    }

    @Test
    fun infoRecord() {
        val v = bytes(2, 2, 0, 2, 3, 250, 0, 122, 1, 5, 64, 1) + "Kitchen".toByteArray() + ByteArray(13)
        val i = Protocol.parseInfo(v)!!
        assertEquals(PagerInfo(2, 2, 0, 2, 3, 250, 122, true, 5, 64, true, "Kitchen"), i)
        assertEquals("2.0", i.version)
        assertEquals(null, Protocol.parseInfo(bytes(0))) // firmware 1.x
        assertEquals(null, i.batteryType)

        // firmware 2.1: battery type and millivolts after a full 20 character label
        val v21 = bytes(2, 2, 1, 2, 3, 250, 0, 122, 0, 0, 74, 1) + "ABCDEFGHIJKLMNOPQRST".toByteArray() + bytes(2, 0x50, 0x0F)
        val j = Protocol.parseInfo(v21)!!
        assertEquals("ABCDEFGHIJKLMNOPQRST", j.label)
        assertEquals(Protocol.BATTERY_LIPO, j.batteryType)
        assertEquals(3920, j.batteryMv)
        assertEquals("3.92 V · 74 % · LiPo curve", batteryText(j))
        assertArrayEquals(bytes(0x19, 5, 2), Protocol.setting(Protocol.SET_BATTERY, Protocol.BATTERY_LIPO))
    }

    @Test
    fun otaChecksumAndCommands() {
        val img = ByteArray(2048) { (it % 7).toByte() }.also { "KNLT".toByteArray().copyInto(it, 8) }
        assert(Protocol.isFirmwareImage(img))
        assert(!Protocol.isFirmwareImage(ByteArray(2048)))
        var s = 0L
        img.forEach { s += it.toInt() and 0xff }
        s += 0xFFL * (0x20000 - img.size)
        assertEquals((s and 0xFFFF).toInt(), Protocol.otaSum(img))
        assertArrayEquals(bytes(1, 0, 2, 0x10, 0), Protocol.otaErase(1))
        assertArrayEquals(bytes(2, 0, 2, 0x01, 0), Protocol.otaWritePage(1))
        assertArrayEquals(bytes(3, 0, 0, 0, 0, 0, 0x12, 0x34), Protocol.otaStageSum(0x1234))
        assertArrayEquals(bytes(5, 0, 0, 0, 0), Protocol.otaLoadStaged())
        assertArrayEquals(bytes(7, 0xC0, 0x01, 0xCE, 0xED), Protocol.otaFlash())
    }

    @Test
    fun bundledFirmwareIsValid() {
        val f = java.io.File("../../Firmware/ATC_Paper.bin").takeIf { it.exists() } ?: java.io.File("../Firmware/ATC_Paper.bin")
        if (f.exists()) assert(Protocol.isFirmwareImage(f.readBytes()))
    }

    @Test
    fun weather() {
        assertEquals(Weather(Icons.RAIN, 12), AmbientSource.parseWeather("""{"current":{"temperature_2m":11.6,"weather_code":61}}"""))
        assertEquals(Icons.SUN, Icons.forWeatherCode(0))
        assertEquals(Icons.STORM, Icons.forWeatherCode(95))
        assertEquals("e0b7", Icons.glyph(Icons.CHAT).codePointAt(0).toString(16))
    }

    @Test
    fun petScene() {
        val json = """{"current":{"time":"2026-12-18T14:00","temperature_2m":-1.4,"apparent_temperature":-5.6,
            "relative_humidity_2m":88,"is_day":1,"weather_code":73,"cloud_cover":100,"wind_speed_10m":18.0,
            "wind_direction_10m":270,"wind_gusts_10m":41.4,"visibility":2400.0,"snow_depth":0.07},
            "hourly":{"time":["2026-12-18T13:00","2026-12-18T14:00","2026-12-18T15:00","2026-12-18T16:00","2026-12-18T17:00"],
            "precipitation_probability":[90,40,75,60,100]},
            "daily":{"sunrise":["2026-12-18T07:54"],"sunset":["2026-12-18T16:21"],"temperature_2m_min":[-3.2],
            "temperature_2m_max":[0.6],"uv_index_max":[0.45]}}"""
        val noon = 1797598800000L // 2026-12-18 13:00 UTC
        val w = AmbientSource.parseWeather(json, 47.5, noon)!!
        assertEquals(Icons.SNOW, w.icon)
        assertEquals(-1, w.tempC)
        val s = w.scene!!
        assertEquals(Scene(
            kind = Sky.SNOW, intensity = 1, cloud = 100, windKmh = 18, gustKmh = 41, windX = 18, feelsC = -6,
            humidity = 88, visibility100m = 24, sunriseMin = 474, sunsetMin = 981, minC = -3, maxC = 1,
            rainChance = 75, uv = 0, snowCm = 7, moonAge = AmbientSource.moonAge(noon), season = 3, isDay = true,
        ), s)
        assertEquals(1, AmbientSource.season(11, -33.9)) // December in Sydney: summer
        assertEquals(0, AmbientSource.season(3, 48.0))
        assertEquals(0, AmbientSource.moonAge(947182440000L + 3_600_000L))
        assertEquals(14, AmbientSource.moonAge(947182440000L + 14 * 86_400_000L + 3_600_000L))

        val p = Protocol.scene(s)
        assertEquals(22, p.size)
        assertArrayEquals(
            bytes(0x1B, 8, 1, 100, 18, 41, 18, 0xFA, 88, 24, 0xDA, 1, 0xD5, 3, 0xFD, 1, 75, 0, 7, s.moonAge, 3, 1), p,
        )
        assertEquals(Sky.HAIL to 2, Sky.forWeatherCode(99))
        assertEquals(Sky.FREEZING to 0, Sky.forWeatherCode(56))
        assertArrayEquals(bytes(0x19, 6, 5), Protocol.setting(Protocol.SET_PET, 5))

        // firmware 2.2 info: pet delay after the battery millivolts
        val v22 = bytes(2, 2, 2, 2, 3, 250, 0, 122, 0, 0, 74, 1) + ByteArray(20) + bytes(2, 0x50, 0x0F, 5)
        assertEquals(5, Protocol.parseInfo(v22)!!.petDelayMin)
        assertEquals(null, Protocol.parseInfo(v22.copyOf(35))!!.petDelayMin)
    }

    @Test
    fun buttons() {
        // firmware 2.3 info: hardware bits after the pet delay
        val v23 = bytes(2, 2, 3, 2, 3, 250, 0, 122, 0, 0, 74, 1) + ByteArray(20) + bytes(2, 0x50, 0x0F, 5, 0x05)
        assertEquals(Protocol.HW_BUTTONS or Protocol.HW_COMMON_BLUE, Protocol.parseInfo(v23)!!.hardware)
        assertEquals(null, Protocol.parseInfo(v23.copyOf(36))!!.hardware)
        assertArrayEquals(bytes(0x19, 7, 3), Protocol.setting(Protocol.SET_HARDWARE, Protocol.HW_BUTTONS or Protocol.HW_SWAP))
        assertEquals(Protocol.EV_REJECT_CALL, Protocol.parseEvent(bytes(0xB7, 1)))
        assertEquals(Protocol.EV_FED, Protocol.parseEvent(bytes(0xB7, 4)))
        assertEquals(null, Protocol.parseEvent(bytes(0xB7, 9)))
        assertEquals(null, Protocol.parseEvent(bytes(0x33, 1)))
        assertEquals(null, Protocol.parseEvent(bytes(0xB7)))
    }

    @Test
    fun versions() {
        assert(newer("2.0", "1.x"))
        assert(newer("2.1", "2.0"))
        assert(!newer("2.0", "2.0"))
    }
}
