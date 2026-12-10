package com.tiptv.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Dark, cinematic palette: near-black canvas, soft panels, violet accent, white focus. */
object Palette {
    val Bg = Color(0xFF09090D)
    val Panel = Color(0xFF111118)
    val Card = Color(0xFF1A1A24)
    val Raised = Color(0xFF262634)
    val Accent = Color(0xFF8B5CF6)
    val AccentSoft = Color(0x338B5CF6)
    val Text = Color(0xFFF4F4F8)
    val Muted = Color(0xFFA3A3B8)
    val Faint = Color(0xFF5C5C70)
    val Live = Color(0xFFEF4444)
    val Danger = Color(0xFFF87171)
}

private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
)

/** True on phones and tablets (touch screen, not a TV). */
fun isTouchDevice(context: Context): Boolean {
    val ui = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val tv = ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return !tv && context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

/**
 * The layouts are designed for a 960 × 540 dp TV screen. On other screens (phones, tablets,
 * odd TV densities) this rescales so at least that much space is available and everything
 * keeps its proportions: phones get the same layout slightly smaller, tablets slightly larger.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight || w <= 0f || h <= 0f) {
            content()
            return@BoxWithConstraints
        }
        val density = minOf(w / 960f, h / 540f)
        CompositionLocalProvider(
            LocalDensity provides Density(density, base.fontScale),
            LocalBringIntoViewSpec provides CalmScrolling,
        ) {
            content()
        }
    }
}

/**
 * How lists scroll to keep the highlighted item in view. Only scrolls when the item gets near
 * an edge (instead of re-centring on every press), with a gentle eased glide.
 */
@OptIn(ExperimentalFoundationApi::class)
private object CalmScrolling : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 320, easing = FastOutSlowInEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val margin = containerSize * 0.12f
        val leading = offset
        val trailing = offset + size
        return when {
            size >= containerSize - 2 * margin -> leading - margin
            leading < margin -> leading - margin
            trailing > containerSize - margin -> trailing - (containerSize - margin)
            else -> 0f
        }
    }
}

@Composable
fun TiptvTheme(transparent: Boolean = false, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Color.White,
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
        Surface(color = if (transparent) Color.Transparent else Palette.Bg, contentColor = Palette.Text) { content() }
    }
}
