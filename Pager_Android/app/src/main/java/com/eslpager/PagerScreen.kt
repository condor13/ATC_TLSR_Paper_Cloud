package com.eslpager

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

interface PagerActions {
    fun back() {}
    fun setLabel(text: String) {}
    fun setMirror(on: Boolean) {}
    fun setInverse(on: Boolean) {}
    fun setRedAccents(on: Boolean) {}
    fun setAutoClear(minutes: Int) {}
    fun setBatteryType(type: Int) {}
    fun setPetDelay(minutes: Int) {}
    fun setHardware(bits: Int) {}
    fun setTapLink(onDone: (Boolean) -> Unit) {}
    fun updateFirmware() {}
    fun updateFromFile() {}
    fun closeUpdate() {}
    fun forget() {}
}

/** Settings of one pager. Most of them are stored on the pager itself. */
@Composable
fun PagerScreen(p: PagerModel, nowMs: Long, ambient: Ambient, unread: Int, bundledFirmware: String, a: PagerActions) {
    val link = p.link
    val info = link.info
    val v2 = link.v2 && info != null
    val canSet = v2 && link.connected
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        TextAction("Back") { a.back() }
        Spacer(Modifier.height(16.dp))
        Text(link.title, style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        PagerStatus(link)
        Spacer(Modifier.height(24.dp))
        PaperPreview(p.shown, nowMs, PaperLook(link), if (v2) ambient else Ambient(), if (v2) unread else 0)
        Spacer(Modifier.height(32.dp))

        if (link.infoRead && !v2) {
            Text(
                "This pager runs firmware 1.x. Update it below to get calls, icons, the unread count, " +
                    "inverse colours, a name of your own and the clock screen extras.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }

        SectionLabel("Name on the clock screen")
        var label by remember(info?.label) { mutableStateOf(info?.label.orEmpty()) }
        UnderlineField(label, { label = it.take(Protocol.LABEL_MAX) }, link.name, singleLine = true)
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Bluetooth name stays ${link.name}", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
            )
            TextAction("Save", canSet && label != info?.label.orEmpty()) { a.setLabel(label) }
        }

        Spacer(Modifier.height(28.dp))
        SectionLabel("Display")
        ToggleRow("Mirror notifications here", null, p.mirror, true, a::setMirror)
        ToggleRow("Inverse colours", "White on black", info?.inverse == true, canSet, a::setInverse)
        if (info?.colors == 3) {
            ToggleRow("Red accents", "Badges, alerts and missed calls in red", info.redAccents, canSet, a::setRedAccents)
        }
        Spacer(Modifier.height(16.dp))
        Text("Back to the clock after", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Never", 1 to "1 min", 5 to "5", 15 to "15", 30 to "30", 60 to "60").forEach { (min, text) ->
                Chip(text, info?.autoClearMin == min, canSet) { a.setAutoClear(min) }
            }
        }
        if (info?.petDelayMin != null) {
            Spacer(Modifier.height(20.dp))
            Text("Pet scene after", style = MaterialTheme.typography.titleMedium)
            Text(
                "The bunny's street replaces the clock when nothing happens. It follows the weather " +
                    "(turn weather on under Clock screen) and the time of day. Tap the pager with the phone for the clock.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Never", 2 to "2 min", 5 to "5", 15 to "15", 30 to "30").forEach { (min, text) ->
                    Chip(text, info.petDelayMin == min, canSet) { a.setPetDelay(min) }
                }
            }
        }
        if (info?.batteryType != null) {
            Spacer(Modifier.height(20.dp))
            Text("Battery", style = MaterialTheme.typography.titleMedium)
            Text(
                batteryText(info), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Protocol.BATTERY_AUTO to "Auto", Protocol.BATTERY_COIN to "Coin cell", Protocol.BATTERY_LIPO to "LiPo")
                    .forEach { (type, text) -> Chip(text, info.batteryType == type, canSet) { a.setBatteryType(type) } }
            }
        }
        if (info?.hardware != null) {
            val hw = info.hardware
            val buttons = hw and Protocol.HW_BUTTONS != 0
            Spacer(Modifier.height(20.dp))
            Text("On the LED pads", style = MaterialTheme.typography.titleMedium)
            val pads = hw and Protocol.HW_PADS_MASK
            val (padUp, padDown) = when (pads) {
                Protocol.HW_PADS_BLUE_GREEN -> "blue" to "green"
                Protocol.HW_PADS_RED_BLUE -> "red" to "blue"
                else -> "red" to "green"
            }.let { if (hw and Protocol.HW_SWAP != 0) it.second to it.first else it }
            Text(
                if (buttons) "Up on the $padUp pad, Down on the $padDown pad. Clock: Up pet, Down last messages. " +
                    "Message: Up / Down older / newer, hold Down to clear. Call: Up silences, hold Down declines. " +
                    "Pet: Up pats, hold Up feeds it (marks all read), Down clock. Hold both for the info screen."
                else "The LED blinks for new messages. Wired buttons instead? Choose Buttons, or hold both on the pager for 3 seconds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("LED", !buttons, canSet) { a.setHardware(0) }
                Chip("Buttons", buttons, canSet) { a.setHardware(Protocol.HW_BUTTONS or (hw and (Protocol.HW_COMMON_BLUE or Protocol.HW_PADS_MASK))) }
            }
            if (buttons && link.info?.let { it.fwMajor > 2 || it.fwMinor >= 5 } == true) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Protocol.HW_PADS_RED_GREEN to "Red + green", Protocol.HW_PADS_BLUE_GREEN to "Blue + green", Protocol.HW_PADS_RED_BLUE to "Red + blue")
                        .forEach { (p, text) -> Chip(text, pads == p, canSet) { a.setHardware((hw and Protocol.HW_PADS_MASK.inv()) or p) } }
                }
            }
            if (buttons) {
                Spacer(Modifier.height(6.dp))
                ToggleRow("Swap Up and Down", null, hw and Protocol.HW_SWAP != 0, canSet) { on ->
                    a.setHardware(if (on) hw or Protocol.HW_SWAP else hw and Protocol.HW_SWAP.inv())
                }
                if (pads == Protocol.HW_PADS_RED_GREEN) ToggleRow("Common wire on the blue pad", "Off: the buttons go to ground", hw and Protocol.HW_COMMON_BLUE != 0, canSet) { on ->
                    a.setHardware(if (on) hw or Protocol.HW_COMMON_BLUE else hw and Protocol.HW_COMMON_BLUE.inv())
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Divider()

        Spacer(Modifier.height(28.dp))
        SectionLabel("NFC")
        var tapMsg by remember { mutableStateOf<String?>(null) }
        NavRow("Tap to open this app", tapMsg ?: "Set", link.connected) {
            a.setTapLink { ok -> tapMsg = if (ok) "Done" else "Failed" }
        }
        Text(
            "Stores a link in the pager's NFC tag. Tapping it with your phone then opens Pager.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )

        Spacer(Modifier.height(28.dp))
        SectionLabel("Firmware")
        val ota = p.ota
        if (ota != null) {
            OtaProgress(ota, a)
        } else {
            val current = link.firmware
            val newer = current != null && newer(bundledFirmware, current)
            NavRow(
                when {
                    current == null -> "Version unknown"
                    newer -> "Version $current, $bundledFirmware available"
                    else -> "Version $current, up to date"
                },
                if (newer) "Update" else "Reinstall",
                link.connected,
            ) { a.updateFirmware() }
            NavRow("Install from a file", "Choose", link.connected) { a.updateFromFile() }
            Text(
                "The pager stores the new firmware next to the running one and only switches when " +
                    "its checksum matches. Keep the phone close; it takes about a minute.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(40.dp))
        TextAction("Forget this pager") { a.forget() }
        Spacer(Modifier.height(56.dp))
    }
}

@Composable
private fun OtaProgress(ota: OtaState, a: PagerActions) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(ota.error ?: ota.step, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)) {
            Box(Modifier.fillMaxWidth(ota.progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.onBackground))
        }
        if (ota.done) {
            Spacer(Modifier.height(12.dp))
            TextAction("OK") { a.closeUpdate() }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "Keep the app open and the phone near the pager.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    Box(
        Modifier.clip(CircleShape)
            .then(if (selected) Modifier.background(ink) else Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge,
            color = when {
                selected -> MaterialTheme.colorScheme.background
                enabled -> ink
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        )
    }
}

/** "2.1" > "2.0" > "1.x" */
internal fun newer(a: String, b: String): Boolean {
    fun parts(v: String) = v.split('.').map { it.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}

/** "3.92 V · 74 % · LiPo curve" */
internal fun batteryText(info: PagerInfo): String {
    val parts = mutableListOf<String>()
    info.batteryMv?.takeIf { it > 0 }?.let { parts += "%.2f V".format(java.util.Locale.ROOT, it / 1000f) }
    parts += "${info.battery} %"
    parts += when (info.batteryType) {
        Protocol.BATTERY_LIPO -> "LiPo curve"
        Protocol.BATTERY_COIN -> "coin cell, 2.2-3.1 V"
        else -> "auto: switches to LiPo above 3.45 V"
    }
    return parts.joinToString(" · ")
}
