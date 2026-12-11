package com.tiptv.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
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

/**
 * Slate palette: true OLED black, a ladder of neutral greys, and a light slate grey (from the
 * logo) for highlights. White marks focus. No colour accents apart from LIVE red.
 */
object Palette {
    val Bg = Color(0xFF000000)
    val Panel = Color(0xFF0B0B0D)
    val Card = Color(0xFF151518)
    val Raised = Color(0xFF202024)
    /** Light slate grey; anything drawn on it uses dark text ([OnAccent]). */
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

/** Phone text: a touch larger than the TV's, read at arm's length instead of across a room. */
private val MobileTypography = AppTypography.copy(
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 19.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
    labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
)

/**
 * Frosted glass without a blur source: a milky grey tint, a soft sheen from the top and a thin
 * light rim. Used where there's nothing behind to blur (plain black screens, over video).
 */
fun Modifier.glass(shape: Shape, strong: Boolean = false): Modifier = this
    .background(if (strong) Color(0xC21E1F23) else Color(0x9E1E1F23), shape)
    .background(Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x0FFFFFFF), Color(0x08FFFFFF))), shape)
    .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x1AFFFFFF), Color(0x24FFFFFF))), shape)

/** The blur source for frosted glass in this part of the screen (set by whoever draws the backdrop). */
val LocalFrostSource = staticCompositionLocalOf<HazeState?> { null }

private val FrostStyle = HazeStyle(
    backgroundColor = Color.Black,
    tint = HazeTint(Color(0x4D202226)),
    blurRadius = 28.dp,
    noiseFactor = 0.08f,
    // Android 11 and older can't blur: a denser frosted tint instead.
    fallbackTint = HazeTint(Color(0xD91A1B1F)),
)

/**
 * Frosted / blurred glass: blurs what's behind it (Android 12+) when a blur source is provided via
 * [LocalFrostSource], otherwise falls back to the frosted tint of [glass].
 */
@Composable
fun Modifier.frosted(shape: Shape, strong: Boolean = false): Modifier {
    val source = LocalFrostSource.current ?: return glass(shape, strong)
    return this
        .clip(shape)
        .hazeChild(source, FrostStyle)
        .background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x05FFFFFF))), shape)
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x4DFFFFFF), Color(0x14FFFFFF), Color(0x24FFFFFF))), shape)
}

/** True in Slate Mobile (the phone/tablet app); false in the TV app. */
val MobileApp: Boolean = com.tiptv.app.BuildConfig.MOBILE

/** Side margin of screens: roomy on a TV, tight on a phone. */
val Gutter = if (MobileApp) 16.dp else 40.dp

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
    // Phones: keep clear of camera cutouts and system bars. (TVs have none.)
    val touch = isTouchDevice(androidx.compose.ui.platform.LocalContext.current)
    val insets = if (touch) Modifier.windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.safeDrawing) else Modifier
    BoxWithConstraints(Modifier.fillMaxSize().then(insets)) {
        val base = LocalDensity.current
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight || w <= 0f || h <= 0f) {
            content()
            return@BoxWithConstraints
        }
        // Slate Mobile only uses this inside the player, on a smaller design canvas so the
        // controls come out big enough for fingers on a phone.
        val density = if (MobileApp) minOf(w / 720f, h / 405f) else minOf(w / 960f, h / 540f)
        CompositionLocalProvider(
            LocalDensity provides Density(density, base.fontScale),
            LocalBringIntoViewSpec provides CalmScrolling,
        ) {
            content()
        }
    }
}

/**
 * How lists scroll to keep the highlighted item in view: instantly (no glide that lags behind
 * the remote), and only when the item gets near an edge instead of re-centring on every press.
 */
@OptIn(ExperimentalFoundationApi::class)
private object CalmScrolling : BringIntoViewSpec {
    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = snap()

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
        typography = if (MobileApp) MobileTypography else AppTypography,
    ) {
        Surface(color = if (transparent) Color.Transparent else Palette.Bg, contentColor = Palette.Text) { content() }
    }
}
