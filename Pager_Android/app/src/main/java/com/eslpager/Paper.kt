package com.eslpager

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How a pager draws: from its info record. */
data class PaperLook(
    val inverse: Boolean = false,
    val red: Boolean = false,     // three colour panel with red accents on
    val aspect: Float = 250f / 122f,
    val label: String = "",
    val battery: Int? = null,
)

fun PaperLook(link: LinkState) = PaperLook(
    inverse = link.info?.inverse == true,
    red = link.info?.let { it.colors == 3 && it.redAccents } == true,
    aspect = link.info?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (250f / 122f),
    label = link.title,
    battery = link.battery,
)

/** What a pager shows right now, drawn like the real thing. */
@Composable
fun PaperPreview(shown: Shown?, now: Long, look: PaperLook, ambient: Ambient = Ambient(), unread: Int = 0, modifier: Modifier = Modifier) {
    val paperC = if (MaterialTheme.colorScheme.background == Ink.paperLight) Color(0xFFECEAE4) else Color(0xFFE4E2DB)
    val inkC = Ink.inkLight
    val paper = if (look.inverse) inkC else paperC
    val ink = if (look.inverse) paperC else inkC
    val accent = if (look.red) Ink.red else ink
    BoxWithConstraints(
        modifier.fillMaxWidth().aspectRatio(look.aspect).clip(RoundedCornerShape(6.dp))
            .background(paper).border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), RoundedCornerShape(6.dp))
    ) {
        // 1 pager pixel in sp, so sizes match the firmware (panel is 250 px wide, 200 on 1.54")
        val panelW = if (look.aspect < 1.2f) 200f else 250f
        val px = with(LocalDensity.current) { (maxWidth / panelW).toSp().value }
        fun s(v: Float): TextUnit = (v * px).sp
        val small = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = s(13.5f), color = ink)
        Box(Modifier.fillMaxSize().padding(horizontal = (maxWidth / panelW * 6), vertical = (maxWidth / panelW * 3))) {
            AnimatedContent(shown, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "paper") { sh ->
                Column(Modifier.fillMaxSize()) {
                    val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now))
                    if (sh == null) {
                        // clock screen
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                SimpleDateFormat("EEEE d MMM", Locale.ENGLISH).format(Date(now)).uppercase(),
                                style = small, maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f),
                            )
                            if (unread > 0) Pill("$unread", accent, paper, small)
                            val low = (look.battery ?: 100) <= Protocol.BATTERY_LOW
                            if (low) Text(" LOW", style = small.copy(color = accent))
                            Spacer(Modifier.width(4.dp))
                            BatteryIcon(look.battery ?: 70, if (low) accent else ink, s(1f).value)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            Text(time, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = s(60f), letterSpacing = s(-1.5f), color = ink, maxLines = 1)
                        }
                        ambient.event?.takeIf { it.isNotBlank() }?.let {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.EVENT, ink, s(14f))
                                Spacer(Modifier.width(4.dp))
                                Text(it, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(2.dp))
                        }
                        HorizontalDivider(thickness = 1.dp, color = ink)
                        Spacer(Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(look.label, style = small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            ambient.phoneBattery?.let {
                                val c = if (it <= Protocol.BATTERY_LOW) accent else ink
                                Icon(Icons.PHONE, c, s(14f))
                                Text("$it%  ", style = small.copy(color = c))
                            }
                            ambient.weather?.let {
                                Icon(it.icon, ink, s(14f))
                                Text(" ${it.tempC}\u00b0", style = small)
                            }
                        }
                    } else {
                        val m = sh.message
                        val call = m.kind != Protocol.KIND_NOTE
                        val missed = m.kind == Protocol.KIND_MISSED
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val icon = when (m.kind) {
                                Protocol.KIND_CALL -> Icons.CALL
                                Protocol.KIND_MISSED -> Icons.MISSED
                                else -> m.icon
                            }
                            if (icon != Icons.NONE) {
                                Icon(icon, if (missed) accent else ink, s(15f))
                                Spacer(Modifier.width(5.dp))
                            }
                            val title = when (m.kind) {
                                Protocol.KIND_CALL -> "INCOMING CALL"
                                Protocol.KIND_MISSED -> "MISSED CALL"
                                else -> m.title.uppercase()
                            }
                            Text(
                                title, style = small.copy(color = if (missed) accent else ink),
                                maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.weight(1f),
                            )
                            if (m.unread > 1) {
                                Pill("+${m.unread - 1}", accent, paper, small)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(time, style = small)
                        }
                        Spacer(Modifier.height(3.dp))
                        HorizontalDivider(thickness = 1.dp, color = ink)
                        Spacer(Modifier.height(5.dp))
                        if (!call) {
                            FittedBody(m.body, ink, px)
                        } else {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(if (missed) Icons.MISSED else Icons.CALL, if (missed) accent else ink, s(40f))
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        m.title.ifEmpty { "Unknown" }, fontFamily = Inter, fontWeight = FontWeight.SemiBold,
                                        fontSize = s(30f), lineHeight = s(32f), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                    if (m.body.isNotEmpty()) Text(m.body, style = small, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Same rule as the firmware: the largest of 32/23/17 px at which the whole text fits. */
@Composable
private fun FittedBody(body: String, ink: Color, px: Float) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val measurer = rememberTextMeasurer()
        fun styleFor(size: Int, w: FontWeight) =
            TextStyle(fontFamily = Inter, fontWeight = w, fontSize = (size * px * 1.03f).sp, lineHeight = (size * px * 1.06f).sp, color = ink)
        val options = listOf(styleFor(32, FontWeight.SemiBold), styleFor(23, FontWeight.Medium), styleFor(17, FontWeight.Medium))
        val style = options.firstOrNull { st ->
            measurer.measure(body, st, constraints = Constraints(maxWidth = constraints.maxWidth)).size.height <= constraints.maxHeight
        } ?: options.last()
        Text(body, style = style, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Icon(icon: Int, color: Color, size: TextUnit) {
    Text(Icons.glyph(icon), fontFamily = PagerIcons, fontSize = size, lineHeight = size, color = color)
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color, style: TextStyle) {
    Box(Modifier.clip(CircleShape).background(bg).padding(horizontal = 5.dp)) {
        Text(text, style = style.copy(color = fg))
    }
}

@Composable
private fun BatteryIcon(level: Int, color: Color, px: Float) {
    val d = LocalDensity.current
    val w = with(d) { (19 * px).sp.toDp() }
    val h = with(d) { (9 * px).sp.toDp() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(w, h).border(1.dp, color).padding(2.dp)) {
            Box(Modifier.fillMaxSize().padding(end = w * (1f - level.coerceIn(0, 100) / 100f)).background(color))
        }
        Box(Modifier.size(2.dp, h / 2).background(color))
    }
}

/** Little row used in lists: the pager's name and how it is doing. */
@Composable
internal fun PagerStatus(link: LinkState) {
    val (label, on) = when (link.status) {
        LinkState.Status.Connected -> "Connected" to true
        LinkState.Status.Connecting -> "Connecting" to false
        LinkState.Status.Disconnected -> "Out of range" to false
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Start) {
        Box(
            Modifier.size(7.dp).clip(CircleShape).then(
                if (on) Modifier.background(MaterialTheme.colorScheme.onBackground)
                else Modifier.border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant, CircleShape)
            )
        )
        Spacer(Modifier.width(8.dp))
        val parts = listOfNotNull(
            label,
            link.battery?.let { "$it%" },
            link.firmware?.let { "firmware $it" },
        )
        Text(parts.joinToString("  \u00b7  "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
