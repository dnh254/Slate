package com.tiptv.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.tiptv.app.data.Tmdb
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * The basic D-pad focusable surface: scales up and gets a white ring when focused.
 * Every interactive element in the app is built on this.
 */
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    focusScale: Float = 1.07f,
    background: Color = Palette.Card,
    focusedBackground: Color = background,
    showRing: Boolean = true,
    onFocused: () -> Unit = {},
    /** Draw the unfocused state as liquid glass instead of [background]. */
    glass: Boolean = false,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // Touch screens: a slight press-in while a finger is down.
    val pressed by source.collectIsPressedAsState()
    // Eased (not springy) so moving through rows glides instead of jittering.
    val scale by animateFloatAsState(
        when {
            focused -> focusScale
            pressed -> 0.96f
            else -> 1f
        },
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "focusScale",
    )
    val fill by animateColorAsState(
        if (focused) focusedBackground else background,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "focusFill",
    )
    val ring by animateFloatAsState(
        if (focused && showRing) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "focusRing",
    )
    val latestOnFocused by rememberUpdatedState(onFocused)
    LaunchedEffect(focused) { if (focused) latestOnFocused() }

    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (glass && !focused) Modifier.frosted(shape) else Modifier)
            .then(if (ring > 0f) Modifier.border(2.5.dp, Palette.Text.copy(alpha = ring), shape) else Modifier)
            .clip(shape)
            .background(fill)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) {
        content(focused)
    }
}

/** Remote image with an initials placeholder shown until (or unless) it loads. */
@Composable
fun Img(
    url: String?,
    label: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    background: Color = Palette.Card,
    onError: (() -> Unit)? = null,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        if (!loaded) {
            Text(
                initials(label),
                color = Palette.Faint,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = label,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                onSuccess = { loaded = true },
                onError = { onError?.invoke() },
            )
        }
    }
}

fun initials(s: String): String =
    s.split(' ', '-', '_', '.', ':')
        .filter { it.isNotBlank() && it[0].isLetterOrDigit() }
        .take(2)
        .joinToString("") { it.take(1).uppercase() }

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(50),
        focusScale = 1.06f,
        background = if (primary) Palette.Accent else Color.Transparent,
        focusedBackground = Color.White,
        showRing = false,
        glass = !primary,
    ) { focused ->
        val color = if (focused || primary) Color.Black else Palette.Text
        Row(
            Modifier.fillMaxHeight().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** A button that needs a second press within a few seconds (for destructive actions). */
@Composable
fun ConfirmButton(text: String, onConfirm: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(4000)
            armed = false
        }
    }
    PillButton(
        text = if (armed) "Press again to confirm" else text,
        icon = icon,
        modifier = modifier,
        onClick = {
            if (armed) {
                armed = false
                onConfirm()
            } else {
                armed = true
            }
        },
    )
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onFocused: () -> Unit = {}) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.height(38.dp),
        shape = RoundedCornerShape(50),
        focusScale = 1.06f,
        background = if (selected) Palette.Accent else Color.Transparent,
        focusedBackground = Color.White,
        showRing = false,
        onFocused = onFocused,
        glass = !selected,
    ) { focused ->
        Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                color = if (focused || selected) Color.Black else Palette.Text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

/** Left-column category entry used by Live TV, Movies and Series. */
@Composable
fun CategoryItem(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(42.dp),
        shape = RoundedCornerShape(8.dp),
        focusScale = 1.02f,
        background = if (selected) Palette.AccentSoft else Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
        onFocused = onFocused,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                color = when {
                    focused -> Color.Black
                    selected -> Palette.Text
                    else -> Palette.Muted
                },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Portrait 2:3 poster with title underneath. Pass [width] = null to fill a grid cell. */
@Composable
fun PosterCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 124.dp,
    subtitle: String? = null,
    onFocused: () -> Unit = {},
    tv: Boolean? = null,
) {
    var failed by remember(image) { mutableStateOf(false) }
    val art = rememberFallbackArt(if (failed) null else image, title, tv)
    Column(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
        FocusCard(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().aspectRatio(2f / 3f),
            onFocused = onFocused,
        ) {
            Img(art, title, Modifier.fillMaxSize(), onError = { if (art == image) failed = true })
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1)
        }
    }
}

/**
 * [image] if there is one; otherwise, with the TMDB add-on on, a poster looked up by [title].
 * [tv]: true for series, false for movies, null if unknown.
 */
@Composable
fun rememberFallbackArt(image: String?, title: String, tv: Boolean? = null): String? {
    if (!image.isNullOrBlank() || (!Tmdb.enabled && !com.tiptv.app.data.Tvdb.enabled)) return image
    // TMDB first, then TheTVDB.
    val found by produceState<String?>(null, title, tv) {
        kotlinx.coroutines.delay(250) // skip cards that are only scrolled past
        value = (if (Tmdb.enabled) Tmdb.posterFor(title, tv) else null)
            ?: if (com.tiptv.app.data.Tvdb.enabled) com.tiptv.app.data.Tvdb.find(title, tv ?: false)?.poster else null
    }
    return found
}

/** Landscape 16:9 card (continue watching, channels). */
@Composable
fun WideCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 220.dp,
    subtitle: String? = null,
    progress: Float? = null,
    fit: Boolean = false,
    onFocused: () -> Unit = {},
) {
    Column(Modifier.width(width)) {
        FocusCard(
            onClick = onClick,
            modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f),
            background = if (fit) Palette.Raised else Palette.Card,
            onFocused = onFocused,
        ) {
            Img(
                image,
                title,
                Modifier.fillMaxSize().padding(if (fit) 18.dp else 0.dp),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                background = Color.Transparent,
            )
            if (progress != null) {
                ProgressLine(
                    progress,
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Palette.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x66FFFFFF))) {
        Box(
            Modifier.fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(Palette.Accent)
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.padding(start = Gutter, top = 18.dp, bottom = 4.dp),
    )
}

/** Titled horizontal row; renders nothing when [list] is empty. */
@Composable
fun <T> RowSection(title: String, list: List<T>, itemContent: @Composable (T) -> Unit) {
    if (list.isEmpty()) return
    Column {
        SectionTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Gutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(list) { itemContent(it) }
        }
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(Gutter), contentAlignment = Alignment.Center) {
        Text(text, color = Palette.Muted, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun Wordmark(size: TextUnit = 26.sp, modifier: Modifier = Modifier) {
    // The SLATE logo; [size] sets the letter height like a font size would.
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(com.tiptv.app.R.drawable.wordmark),
        contentDescription = "Slate",
        modifier = modifier.height(size.value.dp * 0.82f),
        contentScale = ContentScale.FillHeight,
    )
}

@Composable
fun fieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Palette.Accent,
    unfocusedBorderColor = Palette.Raised,
    focusedTextColor = Palette.Text,
    unfocusedTextColor = Palette.Text,
    focusedLabelColor = Palette.Accent,
    unfocusedLabelColor = Palette.Muted,
    cursorColor = Palette.Accent,
    focusedContainerColor = Palette.Card,
    unfocusedContainerColor = Palette.Card,
)

@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    TvTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = label,
        password = password,
        keyboardType = keyboardType,
    )
}

/** Ticks every 30 s so EPG progress bars stay current. */
@Composable
fun rememberNow(): State<Long> = produceState(System.currentTimeMillis()) {
    while (true) {
        delay(30_000)
        value = System.currentTimeMillis()
    }
}

fun fmtTime(ms: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms))

fun progressOf(position: Long, duration: Long): Float? =
    if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else null
