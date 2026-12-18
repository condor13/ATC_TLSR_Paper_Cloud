package com.eslpager

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import org.junit.Rule
import org.junit.Test

/** Renders the screens on the JVM (no device): ./gradlew recordPaparazziDebug */
class ScreensTest {
    @get:Rule
    val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_6, maxPercentDifference = 0.1)

    private val now = 1797341820000L - 3600_000L // 13:37 local in the test TZ
    private val settings = Settings(
        deviceAddress = "AA:BB", deviceName = "ESL_AB1C23",
        seenApps = setOf("com.whatsapp", "com.google.android.gm", "com.android.calendar"),
        mutedApps = setOf("com.google.android.gm"),
    )
    private val labels = listOf("com.android.calendar" to "Calendar", "com.google.android.gm" to "Gmail", "com.whatsapp" to "WhatsApp")
    private val link = LinkState("AA:BB", "ESL_AB1C23", LinkState.Status.Connected, 82)

    private fun shot(dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_6.copy(nightMode = NightMode.NIGHT))
        paparazzi.snapshot {
            PagerTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } }
        }
    }

    @Test
    fun home() = shot {
        HomeScreen(HomeModel(settings, link, Shown("Mom", "On my way!", now), true, labels, now), object : HomeActions {})
    }

    @Test
    fun homeLongMessage() = shot {
        HomeScreen(
            HomeModel(
                settings, link,
                Shown("Alex - Weekend", "Are we still meeting tomorrow at the station? I can bring the cable you asked for.", now),
                false, labels, now,
            ),
            object : HomeActions {},
        )
    }

    @Test
    fun homeIdleDark() = shot(dark = true) {
        HomeScreen(
            HomeModel(settings, link.copy(status = LinkState.Status.Disconnected, battery = null), null, true, labels, now),
            object : HomeActions {},
        )
    }

    @Test
    fun pick() = shot {
        PickScreen(
            true, listOf(Found("1", "ESL_AB1C23", -52), Found("2", "ESL_09F311", -78)), true, {}, {}, {}, null,
        )
    }
}
