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
        pagers = listOf(PagerConfig("AA:BB", "ESL_AB1C23"), PagerConfig("CC:DD", "ESL_09F311")),
        seenApps = setOf("com.whatsapp", "com.google.android.gm", "com.android.calendar"),
        mutedApps = setOf("com.google.android.gm"),
    )
    private val labels = listOf("com.android.calendar" to "Calendar", "com.google.android.gm" to "Gmail", "com.whatsapp" to "WhatsApp")
    private val ambient = Ambient(82, Weather(Icons.PARTLY, 12), "14:30 Design review")
    private fun info(label: String, colors: Int = 2, inverse: Boolean = false) =
        PagerInfo(2, 2, 1, if (colors == 3) 2 else 1, colors, 250, 122, inverse, 5, 74, true, label, Protocol.BATTERY_LIPO, 3920)
    private val kitchen = LinkState("AA:BB", "ESL_AB1C23", LinkState.Status.Connected, 74, info("Kitchen", colors = 3), true)
    private val desk = LinkState("CC:DD", "ESL_09F311", LinkState.Status.Connected, 18, info("Desk", inverse = true), true)

    private fun shot(dark: Boolean = false, content: @Composable () -> Unit) {
        if (dark) paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_6.copy(nightMode = NightMode.NIGHT))
        paparazzi.snapshot {
            PagerTheme { Surface(color = MaterialTheme.colorScheme.background) { content() } }
        }
    }

    private fun home(pagers: List<PagerModel>, access: Boolean = true, unread: Int = 3) =
        HomeModel(settings, pagers, ambient, unread, access, labels, now)

    @Test
    fun home() = shot {
        HomeScreen(
            home(
                listOf(
                    PagerModel(kitchen, Shown(Message("Mom", "at 13:02", Protocol.KIND_MISSED, Icons.MISSED, 3), now), true),
                    PagerModel(desk, Shown(Message("Alex - Weekend", "Are we still meeting tomorrow at the station?", icon = Icons.CHAT, unread = 3), now), true),
                )
            ),
            object : HomeActions {},
        )
    }

    @Test
    fun homeIdleDark() = shot(dark = true) {
        HomeScreen(home(listOf(PagerModel(kitchen.copy(info = info("Kitchen")), null, true)), access = false, unread = 2), object : HomeActions {})
    }

    @Test
    fun pagerSettings() = shot {
        PagerScreen(PagerModel(kitchen, Shown(Message("Mom", "+49 170 1234567", Protocol.KIND_CALL, Icons.CALL), now), true), now, ambient, 1, "2.1", object : PagerActions {})
    }

    @Test
    fun pagerOldFirmwareUpdating() = shot {
        val old = LinkState("CC:DD", "ESL_09F311", LinkState.Status.Connected, 64, null, true)
        PagerScreen(PagerModel(old, null, true, OtaState("Writing", 0.42f)), now, Ambient(), 0, "2.1", object : PagerActions {})
    }

    @Test
    fun pick() = shot {
        PickScreen(
            true, listOf(Found("1", "ESL_AB1C23", -52), Found("2", "ESL_09F311", -78)), true, emptySet(), {}, {}, {}, null,
        )
    }
}
