package com.eslpager

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

/** The pager's icon font (Material Icons subset), see [Icons.glyph]. */
val PagerIcons = FontFamily(Font(R.font.pager_icons))

/** Paper and ink: the app looks like the e-paper it drives. */
object Ink {
    val red = Color(0xFFC4302B) // third colour of BWR panels
    val paperLight = Color(0xFFF7F6F2)
    val inkLight = Color(0xFF111111)
    val paperDark = Color(0xFF111111)
    val inkDark = Color(0xFFF2F1EC)
}

private val light = lightColorScheme(
    primary = Ink.inkLight, onPrimary = Ink.paperLight,
    background = Ink.paperLight, onBackground = Ink.inkLight,
    surface = Ink.paperLight, onSurface = Ink.inkLight,
    surfaceVariant = Color(0xFFECEAE4), onSurfaceVariant = Color(0xFF6B6A66),
    outline = Color(0xFF111111), outlineVariant = Color(0xFFD9D7D0),
    secondaryContainer = Color(0xFFE4E2DB), onSecondaryContainer = Ink.inkLight,
)

private val dark = darkColorScheme(
    primary = Ink.inkDark, onPrimary = Ink.paperDark,
    background = Ink.paperDark, onBackground = Ink.inkDark,
    surface = Ink.paperDark, onSurface = Ink.inkDark,
    surfaceVariant = Color(0xFF1E1E1C), onSurfaceVariant = Color(0xFF9C9B96),
    outline = Color(0xFFF2F1EC), outlineVariant = Color(0xFF34332F),
    secondaryContainer = Color(0xFF2A2A27), onSecondaryContainer = Ink.inkDark,
)

private fun t(size: Int, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f, line: Int = 0) = TextStyle(
    fontFamily = Inter, fontWeight = weight, fontSize = size.sp, letterSpacing = spacing.sp,
    lineHeight = if (line > 0) line.sp else (size * 1.35f).sp,
)

private val typography = Typography(
    displaySmall = t(34, FontWeight.SemiBold, -0.8f, 40),
    titleMedium = t(17, FontWeight.Medium),
    bodyLarge = t(16, line = 23),
    bodyMedium = t(14),
    labelLarge = t(14, FontWeight.Medium),
    labelMedium = t(12, FontWeight.SemiBold, 1.2f), // section labels, upper case
    labelSmall = t(11, FontWeight.Medium, 0.4f),
)

@Composable
fun PagerTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light, typography = typography, content = content)
}
