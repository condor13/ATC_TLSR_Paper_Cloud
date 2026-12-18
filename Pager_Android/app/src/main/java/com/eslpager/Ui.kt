package com.eslpager

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One pager as the lists show it. */
data class PagerModel(
    val link: LinkState,
    val shown: Shown?,
    val mirror: Boolean,
    val ota: OtaState? = null,
)

/** Everything the home screen shows. */
data class HomeModel(
    val settings: Settings,
    val pagers: List<PagerModel>,
    val ambient: Ambient,
    val unread: Int,
    val notificationAccess: Boolean,
    val appLabels: List<Pair<String, String>>, // package to label, sorted
    val nowMs: Long,
)

interface HomeActions {
    fun clear() {}
    fun ack() {}
    fun syncTime() {}
    fun send(title: String, body: String, onDone: (Boolean) -> Unit) {}
    fun openNotificationAccess() {}
    fun setForward(v: Boolean) {}
    fun setAlert(v: Boolean) {}
    fun setClearOnDismiss(v: Boolean) {}
    fun setCalls(v: Boolean) {}
    fun setPhoneBattery(v: Boolean) {}
    fun setCalendar(v: Boolean) {}
    fun setWeather(v: Boolean) {}
    fun setLowBatteryWarning(v: Boolean) {}
    fun setAppEnabled(pkg: String, on: Boolean) {}
    fun addPager() {}
    fun openPager(address: String) {}
}

// ---------------------------------------------------------------- pick

@Composable
fun PickScreen(
    hasBt: Boolean, found: List<Found>, scanning: Boolean, known: Set<String>,
    onGrant: () -> Unit, onPick: (Found) -> Unit, onSearch: () -> Unit, onCancel: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp).verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(48.dp))
        Text(if (known.isEmpty()) "Find your pager" else "Add a pager", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text(
            if (!hasBt) "Bluetooth permission is needed to look for it."
            else "Keep it close. Its name is printed at the bottom of the clock screen.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
        if (!hasBt) {
            TextAction("Allow Bluetooth", onGrant)
            return@Column
        }
        SectionLabel(if (scanning) "Nearby, searching" else "Nearby")
        val fresh = found.filter { it.address !in known }
        if (fresh.isEmpty()) {
            Text("Nothing yet", Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        fresh.forEach { f ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(f) }.padding(vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(f.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                SignalBars(f.rssi)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (!scanning) TextAction("Search again", onSearch)
            onCancel?.let { TextAction("Cancel", it) }
        }
    }
}

// ---------------------------------------------------------------- home

@Composable
fun HomeScreen(m: HomeModel, a: HomeActions, sharedText: String? = null, onSharedConsumed: () -> Unit = {}) {
    val anyConnected = m.pagers.any { it.link.connected }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(40.dp))
        Text("Pager", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        val n = m.pagers.count { it.link.connected }
        Text(
            when {
                m.pagers.size == 1 -> m.pagers[0].link.title
                else -> "$n of ${m.pagers.size} pagers connected"
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))

        m.pagers.forEach { p ->
            Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { a.openPager(p.link.address) }.padding(vertical = 8.dp)) {
                PaperPreview(p.shown, m.nowMs, PaperLook(p.link), if (p.link.v2) m.ambient else Ambient(), if (p.link.v2) m.unread else 0)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.link.title, style = MaterialTheme.typography.titleMedium)
                        PagerStatus(p.link)
                    }
                    Text("Settings", style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            TextAction("Clear", anyConnected) { a.clear() }
            TextAction("Stop blinking", anyConnected) { a.ack() }
            TextAction("Sync time", anyConnected) { a.syncTime() }
        }
        Spacer(Modifier.height(8.dp))
        TextAction("+ Add another pager", true) { a.addPager() }

        Spacer(Modifier.height(40.dp))
        Composer(anyConnected, m.pagers.size, a, sharedText, onSharedConsumed)

        Spacer(Modifier.height(40.dp))
        SectionLabel("Notifications")
        if (!m.notificationAccess) {
            Row(
                Modifier.fillMaxWidth().clickable { a.openNotificationAccess() }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 16.dp)) {
                    Text("Allow notification access", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Needed to mirror notifications and calls. They only go to your pagers.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Open", style = MaterialTheme.typography.labelLarge)
            }
            Divider()
        }
        ToggleRow("Mirror notifications", null, m.settings.forward, a::setForward)
        ToggleRow("Calls", "Incoming and missed calls", m.settings.calls, a::setCalls)
        ToggleRow("Blink for new ones", "Until you tap the pager with your phone", m.settings.alert, a::setAlert)
        ToggleRow(
            "Clear when dismissed", "Shows the next one, or the clock, once you've read it on the phone",
            m.settings.clearOnDismiss, a::setClearOnDismiss,
        )

        Spacer(Modifier.height(28.dp))
        SectionLabel("Clock screen")
        ToggleRow("Phone battery", null, m.settings.phoneBattery, a::setPhoneBattery)
        ToggleRow("Next calendar event", "From the calendars on this phone", m.settings.calendar, a::setCalendar)
        ToggleRow(
            "Weather", "Open-Meteo, with your approximate location (about 1 km). Also drives the pet scene",
            m.settings.weather, a::setWeather,
        )
        ToggleRow("Warn when a pager runs low", "A phone notification below ${Protocol.BATTERY_LOW}%", m.settings.lowBatteryWarning, a::setLowBatteryWarning)

        if (m.appLabels.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            SectionLabel("Apps")
            m.appLabels.forEach { (pkg, label) ->
                ToggleRow(label, null, pkg !in m.settings.mutedApps) { on -> a.setAppEnabled(pkg, on) }
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

@Composable
private fun Composer(connected: Boolean, pagers: Int, a: HomeActions, shared: String?, onSharedConsumed: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shared) { shared?.let { body = it.take(Protocol.BODY_MAX); onSharedConsumed() } }
    LaunchedEffect(note) { if (note != null) { delay(2500); note = null } }

    SectionLabel(if (pagers > 1) "Write to all" else "Write")
    UnderlineField(title, { title = it.take(Protocol.TITLE_MAX) }, "From", singleLine = true)
    Spacer(Modifier.height(4.dp))
    UnderlineField(body, { body = it.take(Protocol.BODY_MAX) }, "Message", singleLine = false)
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            note ?: "${body.length} / ${Protocol.BODY_MAX}",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        PillButton(if (sending) "Sending" else "Send", enabled = connected && body.isNotBlank() && !sending) {
            sending = true
            a.send(title.ifBlank { "Phone" }, body) { ok ->
                sending = false
                note = if (ok) "Sent" else "Could not reach the pager"
                if (ok) body = ""
            }
        }
    }
}

// ---------------------------------------------------------------- pieces

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}

@Composable
internal fun Divider() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) =
    ToggleRow(title, subtitle, checked, true, onChange)

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleMedium,
                color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked, onCheckedChange = onChange, enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.background,
                checkedTrackColor = MaterialTheme.colorScheme.onBackground,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.background,
                uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
    }
    Divider()
}

@Composable
internal fun NavRow(title: String, action: String, onClick: () -> Unit) = NavRow(title, action, true, onClick)

@Composable
internal fun NavRow(title: String, action: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text(
            action, style = MaterialTheme.typography.labelLarge,
            color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Divider()
}

@Composable
internal fun TextAction(text: String, onClick: () -> Unit) = TextAction(text, true, onClick)

@Composable
internal fun TextAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Text(
        text, style = MaterialTheme.typography.labelLarge,
        color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outlineVariant,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
    )
}

@Composable
internal fun PillButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val bg = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier.clip(CircleShape).background(bg).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 12.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.background)
    }
}

@Composable
internal fun UnderlineField(value: String, onChange: (String) -> Unit, hint: String, singleLine: Boolean) {
    val ink = MaterialTheme.colorScheme.onBackground
    Column {
        Box(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = singleLine,
                minLines = if (singleLine) 1 else 3,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = ink),
                cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
internal fun SignalBars(rssi: Int) {
    val level = when {
        rssi > -60 -> 3
        rssi > -75 -> 2
        else -> 1
    }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 1..3) Box(
            Modifier.width(3.dp).height((4 + i * 4).dp).background(
                if (i <= level) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outlineVariant
            )
        )
    }
}
