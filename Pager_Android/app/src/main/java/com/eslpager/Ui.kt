package com.eslpager

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale


/** Everything the home screen shows. */
data class HomeModel(
    val settings: com.eslpager.Settings,
    val link: LinkState,
    val shown: Shown?,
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
    fun setAppEnabled(pkg: String, on: Boolean) {}
    fun changePager() {}
    fun setTapLink(onDone: (Boolean) -> Unit) {}
}

// ---------------------------------------------------------------- pick

@Composable
fun PickScreen(
    hasBt: Boolean, found: List<Found>, scanning: Boolean,
    onGrant: () -> Unit, onPick: (Found) -> Unit, onSearch: () -> Unit, onCancel: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp).verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(48.dp))
        Text("Find your pager", style = MaterialTheme.typography.displaySmall)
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
        if (found.isEmpty()) {
            Text("Nothing yet", Modifier.padding(vertical = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        found.forEach { f ->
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
    val connected = m.link.status == LinkState.Status.Connected
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(40.dp))
        Text("Pager", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        StatusLine(m.link)
        Spacer(Modifier.height(28.dp))

        PaperPreview(m.shown, m.nowMs, m.settings.deviceName)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            TextAction("Clear", connected) { a.clear() }
            TextAction("Stop blinking", connected) { a.ack() }
            TextAction("Sync time", connected) { a.syncTime() }
        }

        Spacer(Modifier.height(40.dp))
        Composer(connected, a, sharedText, onSharedConsumed)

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
                        "Needed to mirror notifications. They only go to your pager.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text("Open", style = MaterialTheme.typography.labelLarge)
            }
            Divider()
        }
        ToggleRow("Mirror notifications", null, m.settings.forward, a::setForward)
        ToggleRow("Blink for new ones", "Until you tap the pager with your phone", m.settings.alert, a::setAlert)
        ToggleRow("Clear when dismissed", "Back to the clock once you've read it on the phone", m.settings.clearOnDismiss, a::setClearOnDismiss)

        if (m.appLabels.isNotEmpty()) {
            Spacer(Modifier.height(28.dp))
            SectionLabel("Apps")
            m.appLabels.forEach { (pkg, label) ->
                ToggleRow(label, null, pkg !in m.settings.mutedApps) { on -> a.setAppEnabled(pkg, on) }
            }
        }

        Spacer(Modifier.height(40.dp))
        SectionLabel("Pager")
        NavRow(m.settings.deviceName ?: "Pager", "Change", true) { a.changePager() }
        var tapMsg by remember { mutableStateOf<String?>(null) }
        NavRow("Tap to open this app", tapMsg ?: "Set", connected) {
            a.setTapLink { ok -> tapMsg = if (ok) "Done" else "Failed" }
        }
        Text(
            "Stores a link in the pager's NFC tag. Tapping it with your phone then opens Pager.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Spacer(Modifier.height(56.dp))
    }
}

@Composable
private fun Composer(connected: Boolean, a: HomeActions, shared: String?, onSharedConsumed: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shared) { shared?.let { body = it.take(Protocol.BODY_MAX); onSharedConsumed() } }
    LaunchedEffect(note) { if (note != null) { delay(2500); note = null } }

    SectionLabel("Write")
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
internal fun StatusLine(link: LinkState) {
    val (label, on) = when (link.status) {
        LinkState.Status.Connected -> "Connected" to true
        LinkState.Status.Connecting -> "Connecting" to false
        LinkState.Status.Disconnected -> "Out of range" to false
        LinkState.Status.NoDevice -> "No pager" to false
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(7.dp).clip(CircleShape).then(
                if (on) Modifier.background(MaterialTheme.colorScheme.onBackground)
                else Modifier.border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
            )
        )
        Spacer(Modifier.width(8.dp))
        val parts = listOfNotNull(link.name, label, link.battery?.let { "$it%" })
        Text(parts.joinToString("  \u00b7  "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What the e-paper shows right now, drawn like the real thing. */
@Composable
internal fun PaperPreview(shown: Shown?, now: Long, deviceName: String?) {
    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now))
    val paper = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onBackground
    Box(
        Modifier.fillMaxWidth().aspectRatio(250f / 122f).clip(RoundedCornerShape(6.dp))
            .background(paper).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(6.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        AnimatedContent(shown, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "paper") { s ->
            Column(Modifier.fillMaxSize()) {
                if (s == null) {
                    Row {
                        Text(
                            SimpleDateFormat("EEEE d MMM", Locale.ENGLISH).format(Date(now)).uppercase(),
                            fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = ink,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        Text(time, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 54.sp, letterSpacing = (-1.5).sp, color = ink)
                    }
                    HorizontalDivider(thickness = 1.dp, color = ink)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        deviceName ?: "", fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp, color = ink,
                    )
                } else {
                    Row {
                        Text(
                            s.title.uppercase(), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp,
                            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text(time, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, color = ink)
                    }
                    Spacer(Modifier.height(5.dp))
                    HorizontalDivider(thickness = 1.dp, color = ink)
                    Spacer(Modifier.height(7.dp))
                    // Same rule as the firmware: the largest of 32/23/17 px (on the
                    // 250 px panel) at which the whole text fits.
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val measurer = rememberTextMeasurer()
                        val pxToSp = with(LocalDensity.current) { (maxWidth / 250f * 1.03f).toSp().value }
                        fun styleFor(px: Int, w: FontWeight) =
                            TextStyle(fontFamily = Inter, fontWeight = w, fontSize = (px * pxToSp).sp, lineHeight = (px * pxToSp * 1.03f).sp, color = ink)
                        val options = listOf(styleFor(32, FontWeight.SemiBold), styleFor(23, FontWeight.Medium), styleFor(17, FontWeight.Medium))
                        val style = options.firstOrNull { st ->
                            measurer.measure(s.body, st, constraints = Constraints(maxWidth = constraints.maxWidth)).size.height <= constraints.maxHeight
                        } ?: options.last()
                        Text(s.body, style = style, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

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
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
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
