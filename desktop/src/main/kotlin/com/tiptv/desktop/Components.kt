package com.tiptv.desktop

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import com.tiptv.app.data.Imdb
import com.tiptv.app.data.Tmdb
import com.tiptv.app.data.Tvdb
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** The basic clickable surface: lifts slightly and gets a light ring under the mouse. */
@Composable
fun HoverCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    hoverScale: Float = 1.04f,
    background: Color = Palette.Card,
    hoverBackground: Color = background,
    ring: Boolean = true,
    glassy: Boolean = false,
    content: @Composable BoxScope.(hovered: Boolean) -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val scale by animateFloatAsState(
        if (hovered) hoverScale else 1f,
        tween(180, easing = FastOutSlowInEasing),
        label = "hover",
    )
    Box(
        modifier
            .zIndex(if (hovered) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (glassy && !hovered) Modifier.frosted(shape) else Modifier)
            .then(if (hovered && ring) Modifier.border(2.dp, Palette.Text, shape) else Modifier)
            .clip(shape)
            .background(if (hovered) hoverBackground else background)
            .hoverable(source)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
    ) { content(hovered) }
}

fun initials(s: String): String =
    s.split(' ', '-', '_', '.', ':').filter { it.isNotBlank() && it[0].isLetterOrDigit() }.take(2)
        .joinToString("") { it.take(1).uppercase() }

/** Remote image with an initials placeholder until it loads. */
@Composable
fun Img(
    url: String?,
    label: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    background: Color = Palette.Card,
    alignment: Alignment = Alignment.Center,
    onError: (() -> Unit)? = null,
) {
    var loaded by remember(url) { mutableStateOf(false) }
    Box(modifier.background(background), contentAlignment = Alignment.Center) {
        if (!loaded) {
            Text(initials(label), color = Palette.Faint, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = label,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
                alignment = alignment,
                onSuccess = { loaded = true },
                onError = { onError?.invoke() },
            )
        }
    }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
) {
    HoverCard(
        onClick = onClick,
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(50),
        hoverScale = 1.04f,
        background = if (primary) Palette.Accent else Color.Transparent,
        hoverBackground = Color.White,
        ring = false,
        glassy = !primary,
    ) { hovered ->
        val color = if (hovered || primary) Color.Black else Palette.Text
        Row(Modifier.fillMaxHeight().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = color, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** A button that needs a second click within a few seconds (destructive actions). */
@Composable
fun ConfirmButton(text: String, onConfirm: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) {
        if (armed) {
            delay(4000)
            armed = false
        }
    }
    PillButton(if (armed) "Click again to confirm" else text, {
        if (armed) {
            armed = false
            onConfirm()
        } else {
            armed = true
        }
    }, modifier, icon)
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HoverCard(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(50),
        hoverScale = 1.03f,
        background = if (selected) Palette.Accent else Color.Transparent,
        hoverBackground = if (selected) Palette.Accent else Color(0x33FFFFFF),
        ring = false,
        glassy = !selected,
    ) {
        Box(Modifier.fillMaxHeight().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(text, color = if (selected) Color.Black else Palette.Text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Round icon button with a tooltip-like label next to it when [label] is shown. */
@Composable
fun IconButtonGlass(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, size: Dp = 42.dp) {
    HoverCard(
        onClick = onClick,
        modifier = Modifier.size(size),
        shape = CircleShape,
        hoverScale = 1.06f,
        background = if (active) Palette.AccentSoft else Color.Transparent,
        hoverBackground = Color.White,
        ring = false,
        glassy = !active,
    ) { hovered ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = if (hovered) Color.Black else if (active) Palette.Accent else Palette.Text, modifier = Modifier.size(size * 0.5f))
        }
    }
}

/** Icon with its label underneath (My List, Watched, …). */
@Composable
fun LabeledAction(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false) {
    HoverCard(
        onClick = onClick,
        modifier = Modifier.width(84.dp),
        shape = RoundedCornerShape(12.dp),
        hoverScale = 1f,
        background = Color.Transparent,
        hoverBackground = Palette.Raised,
        ring = false,
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, tint = if (active) Palette.Accent else Palette.Text, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, color = Palette.Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x66FFFFFF))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(Palette.Accent))
    }
}

/** IMDb rating (IMDb ratings add-on), looked up when first shown. */
@Composable
fun imdbRating(title: String, year: String?, tv: Boolean): String? {
    if (!Imdb.enabled) return null
    val r by produceState(Imdb.cached(title, year, tv), title, year, tv) {
        if (value == null) {
            delay(400) // only for cards that stay on screen a moment
            value = runCatching { Imdb.rating(title, year, tv) }.getOrNull()
        }
    }
    return r
}

fun posterMeta(year: String?, rating: String?): String? =
    listOfNotNull(year, rating?.let { "IMDb $it" }).joinToString("  ·  ").ifEmpty { null }

/** [image], or with TMDB / TheTVDB on, a poster looked up by title. */
@Composable
fun fallbackArt(image: String?, title: String, tv: Boolean?): String? {
    if (!image.isNullOrBlank() || (!Tmdb.enabled && !Tvdb.enabled)) return image
    val found by produceState<String?>(null, title, tv) {
        delay(250) // skip cards that are only scrolled past
        value = runCatching {
            (if (Tmdb.enabled) Tmdb.posterFor(title, tv) else null)
                ?: if (Tvdb.enabled) Tvdb.find(title, tv ?: false)?.poster else null
        }.getOrNull()
    }
    return found
}

/** 2:3 poster with title and meta underneath. */
@Composable
fun PosterCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    width: Dp? = 150.dp,
    subtitle: String? = null,
    tv: Boolean? = null,
) {
    // A provider poster that doesn't load falls back to TMDB / TheTVDB artwork.
    var failed by remember(image) { mutableStateOf(false) }
    val art = fallbackArt(if (failed) null else image, title, tv)
    Column(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()) {
        HoverCard(onClick = onClick, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            Img(art, title, Modifier.fillMaxSize(), onError = { if (art == image) failed = true })
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1)
        }
    }
}

/** 16:9 card (continue watching, channels). */
@Composable
fun WideCard(
    title: String,
    image: String?,
    onClick: () -> Unit,
    width: Dp = 270.dp,
    subtitle: String? = null,
    progress: Float? = null,
    fit: Boolean = false,
) {
    Column(Modifier.width(width)) {
        HoverCard(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            background = if (fit) Palette.Raised else Palette.Card,
        ) {
            Img(
                image, title,
                Modifier.fillMaxSize().padding(if (fit) 20.dp else 0.dp),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                background = Color.Transparent,
            )
            if (progress != null) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

val Gutter = 40.dp

/** Titled horizontal row with ◀ ▶ buttons for the mouse; renders nothing when [list] is empty. */
@Composable
fun <T> RowSection(title: String, list: List<T>, itemContent: @Composable (T) -> Unit) {
    if (list.isEmpty()) return
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Column(Modifier.hoverable(hover)) {
        Row(Modifier.padding(start = Gutter, end = Gutter, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (hovered && list.size > 4) {
                IconButtonGlass(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Back", {
                    scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex - 5).coerceAtLeast(0)) }
                }, size = 32.dp)
                Spacer(Modifier.width(8.dp))
                IconButtonGlass(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "More", {
                    scope.launch { state.animateScrollToItem((state.firstVisibleItemIndex + 5).coerceAtMost(list.lastIndex)) }
                }, size = 32.dp)
            }
        }
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = Gutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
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
    Image(
        painter = painterResource("wordmark.png"),
        contentDescription = "Slate",
        modifier = modifier.height(size.value.dp * 0.82f),
        contentScale = ContentScale.FillHeight,
    )
}

@Composable
fun TextInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Palette.Accent,
            unfocusedBorderColor = Palette.Raised,
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
            focusedLabelColor = Palette.Accent,
            unfocusedLabelColor = Palette.Muted,
            cursorColor = Palette.Accent,
            focusedContainerColor = Palette.Card,
            unfocusedContainerColor = Palette.Card,
        ),
        shape = RoundedCornerShape(12.dp),
    )
}

/** Ticks every 30 s so guide progress bars stay current. */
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

/** "1:02:03" / "4:05". */
fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
