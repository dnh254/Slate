package com.tiptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild

/** Slate's palette (same as the TV and phone apps): OLED black, neutral greys, light slate highlights. */
object Palette {
    val Bg = Color(0xFF000000)
    val Panel = Color(0xFF0B0B0D)
    val Card = Color(0xFF151518)
    val Raised = Color(0xFF202024)
    val Accent = Color(0xFFCBD3DD)
    val OnAccent = Color(0xFF000000)
    val AccentSoft = Color(0x24FFFFFF)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFF9EA3AB)
    val Faint = Color(0xFF5B5F66)
    val Live = Color(0xFFEF4444)
    val Danger = Color(0xFFF87171)
}

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, lineHeight = 42.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold, lineHeight = 27.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

/** Frosted glass without a blur source: milky grey tint, soft sheen, thin light rim. */
fun Modifier.glass(shape: Shape, strong: Boolean = false): Modifier = this
    .background(if (strong) Color(0xC21E1F23) else Color(0x9E1E1F23), shape)
    .background(Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x0FFFFFFF), Color(0x08FFFFFF))), shape)
    .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x1AFFFFFF), Color(0x24FFFFFF))), shape)

/** The blur source for frosted glass in this part of the window. */
val LocalFrostSource = staticCompositionLocalOf<HazeState?> { null }

private val FrostStyle = HazeStyle(
    backgroundColor = Color.Black,
    tint = HazeTint(Color(0x4D202226)),
    blurRadius = 28.dp,
    noiseFactor = 0.08f,
    fallbackTint = HazeTint(Color(0xD91A1B1F)),
)

/** Frosted / blurred glass over whatever is behind it (falls back to [glass]). */
@Composable
fun Modifier.frosted(shape: Shape, strong: Boolean = false): Modifier {
    val source = LocalFrostSource.current ?: return glass(shape, strong)
    return this
        .clip(shape)
        .hazeChild(source, FrostStyle)
        .background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x05FFFFFF))), shape)
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x14FFFFFF), Color(0x24FFFFFF))), shape)
}

@Composable
fun SlateTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Color.Black,
            background = Palette.Bg,
            onBackground = Palette.Text,
            surface = Palette.Panel,
            onSurface = Palette.Text,
            surfaceVariant = Palette.Card,
            onSurfaceVariant = Palette.Muted,
            outline = Palette.Faint,
            error = Palette.Danger,
        ),
        typography = AppTypography,
    ) {
        Surface(color = Palette.Bg, contentColor = Palette.Text) { content() }
    }
}
