package com.pengutv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

// Apple TV / macOS look: near-black canvas, graphite surfaces, one yellow accent, frosted-glass controls.
/** A selectable accent colour: name, accent, and the softer pill used for the item under the cursor. */
class AppTheme(val name: String, val accent: Color, val pill: Color)

val THEMES = listOf(
    AppTheme("Silver", Color(0xFFE4E6EA), Color(0xFF5A5E66)),
    AppTheme("Titanium", Color(0xFFA7AFBB), Color(0xFF454B55)),
    AppTheme("Gold", Color(0xFFD9B44E), Color(0xFF7A642B)),
    AppTheme("Crimson", Color(0xFFFF4D5A), Color(0xFF8C3340)),
    AppTheme("Ocean", Color(0xFF2F86FF), Color(0xFF3A5F9E)),
    AppTheme("Emerald", Color(0xFF4DDC6A), Color(0xFF3F7F52)),
)

/** Live theme state: changing it recomposes everything that reads Accent / Bg / Panel. */
object Theme {
    var idx by mutableIntStateOf(0)
    var amoled by mutableStateOf(false)
    val current: AppTheme get() = THEMES[idx.coerceIn(0, THEMES.size - 1)]
    fun load(p: Prefs) { idx = p.themeIdx; amoled = p.amoled }
}

// Metallic graphite palette (black, silver, white, a touch of gold). Getters so the colours follow the chosen theme / AMOLED mode.
val Bg: Color get() = if (Theme.amoled) Color.Black else Color(0xFF08090B)
val Panel: Color get() = if (Theme.amoled) Color(0xFF0B0B10) else Color(0xFF15171B)
val PanelDeep: Color get() = if (Theme.amoled) Color(0xFF050508) else Color(0xFF0F1114)
val PanelEdge = Color(0xFF2E3138)
val Accent: Color get() = Theme.current.accent
val Pill: Color get() = Theme.current.pill
val OnAccent: Color get() = if (Theme.current.accent.luminance() > 0.5f) Color(0xFF111215) else Color.White
val TextDim = Color(0xFFA5A9B1)
val GlassFill = Color(0x2EFFFFFF)      // resting glass button
val GlassFocus = Color(0xF2EEF0F3)     // focused: bright white, dark text
val GlassEdge = Color(0x40FFFFFF)

/**
 * A D-pad focusable box. Focus lifts the element (scale + soft shadow) the way tvOS does.
 * ring = true adds a thin white outline (good for posters); glass buttons draw their own highlight instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocus: () -> Unit = {},
    shape: Shape = RoundedCornerShape(12.dp),
    /** Hold OK on the remote (or long-press on touch) */
    onLongClick: (() -> Unit)? = null,
    ring: Boolean = true,
    content: @Composable BoxScope.(Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val zoom = animateFloatAsState(if (focused) 1.04f else 1f, tween(115), label = "focusScale")
    Box(
        modifier
            .graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocus() }
            .shadow(if (focused) 4.dp else 0.dp, shape, clip = false)
            .border(2.dp, if (focused && ring) Color(0xCCFFFFFF) else Color.Transparent, shape)
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) { content(focused) }
}

/** Frosted-glass capsule button (macOS style). */
@Composable
fun Btn(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val capsule = RoundedCornerShape(50)
    Focusable(onClick, modifier, shape = capsule, ring = false) { f ->
        Box(
            Modifier.background(if (f) GlassFocus else GlassFill)
                .border(1.dp, if (f) Color.Transparent else GlassEdge, capsule)
                .padding(horizontal = 24.dp, vertical = 11.dp)
        ) {
            Text(text, color = if (f) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** A translucent rounded panel with a soft top highlight: the "glass" container for pickers and dialogs. */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier
            .clip(shape)
            .background(Panel.copy(alpha = 0.94f))
            .background(Brush.verticalGradient(listOf(Color(0x26FFFFFF), Color(0x08FFFFFF))))
            .border(1.dp, PanelEdge, shape),
        content = content
    )
}

/** A full-width glass row (stream links, menu entries). */
@Composable
fun GlassItem(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.(Boolean) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Focusable(onClick, modifier.fillMaxWidth(), shape = shape, ring = false) { f ->
        Column(
            Modifier.fillMaxWidth()
                .background(if (f) GlassFocus else Color(0x1FFFFFFF))
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) { content(f) }
    }
}

private fun langTag(code: String?): String? = when (code) {
    "te" -> "TEL"; "hi" -> "HIN"; "ta" -> "TAM"; "ml" -> "MAL"; "kn" -> "KAN"; else -> null
}

/** Rounded poster with a language tag (top-left), rating pill (top-right) and the title underneath. */
@Composable
fun PosterCard(item: Item, onClick: () -> Unit, onFocus: () -> Unit = {}, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.width(130.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Focusable(onClick, modifier.size(width = 130.dp, height = 195.dp), onFocus, shape = shape) {
            if (item.poster != null) {
                AsyncImage(item.poster, item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF1C1C1E)).padding(8.dp), Alignment.Center) {
                    Text(item.title, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            }
            langTag(item.lang)?.let { tag ->
                Text(
                    tag, color = OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart)
                        .background(Accent, RoundedCornerShape(bottomEnd = 10.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
            item.rating?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }?.let { r ->
                Text(
                    "★ $r", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Text(item.title, color = Color(0xFFD1D1D6), fontSize = 12.sp, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

/** "Top 10" card: a big rank number beside the poster. */
@Composable
fun RankCard(rank: Int, item: Item, onClick: () -> Unit, onFocus: () -> Unit = {}) {
    LayoutRow(verticalAlignment = Alignment.Bottom) {
        Text(
            "$rank", color = Color(0x99FFFFFF), fontSize = 84.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.width(if (rank >= 10) 112.dp else 64.dp).padding(bottom = 26.dp)
        )
        PosterCard(item, onClick, onFocus)
    }
}

/** A glossy macOS-style capsule banner with a spinner: shown while something is loading. */
@Composable
fun GlassLoading(text: String = "Loading…", modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    LayoutRow(
        modifier
            .shadow(18.dp, shape, clip = false)
            .clip(shape)
            .background(Panel.copy(alpha = 0.92f))
            .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color(0x0AFFFFFF))))
            .border(1.dp, PanelEdge, shape)
            .padding(horizontal = 30.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        androidx.compose.material3.CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
        Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
    }
}

/** TV remotes: lets D-pad Up/Down leave a text field, so the cursor never gets stuck inside it. */
@Composable
fun Modifier.dpadEscape(): Modifier {
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    return onPreviewKeyEvent { e ->
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
            when (e.key) {
                androidx.compose.ui.input.key.Key.DirectionDown -> { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                androidx.compose.ui.input.key.Key.DirectionUp -> { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Up) }
                else -> false
            }
        } else false
    }
}

/** The "More ▸" card at the end of a row: opens the full list for that source. */
@Composable
fun MoreCard(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(12.dp)
    Focusable(onClick, modifier.size(width = 130.dp, height = 195.dp), shape = shape, ring = false) { f ->
        Box(
            Modifier.fillMaxSize()
                .background(if (f) GlassFocus else GlassFill)
                .border(1.dp, if (f) Color.Transparent else GlassEdge, shape)
                .padding(10.dp),
            Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("More", color = if (f) Color.Black else Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("▸", color = if (f) Color.Black else Accent, fontSize = 28.sp)
                Text(label, color = if (f) Color.DarkGray else Color.LightGray, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}
