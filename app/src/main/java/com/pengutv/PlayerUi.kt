package com.pengutv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** One audio or subtitle track the player can switch to. */
class TrackOpt(val id: String, val label: String, val selected: Boolean)

/** Everything the on-screen player controls show. The activity updates it; the overlay only reads it. */
class PlayerUiState {
    /** 0 = hidden, 1 = progress only (after a seek), 2 = full controls */
    var mode by mutableIntStateOf(0)
    /** "subs" | "audio" | "source" | "info" | null */
    var panel by mutableStateOf<String?>(null)
    var playing by mutableStateOf(true)
    var pos by mutableLongStateOf(0L)
    var dur by mutableLongStateOf(0L)
    var live by mutableStateOf(false)
    var title by mutableStateOf("")
    var via by mutableStateOf("")
    var engine by mutableStateOf("")
    var stamp by mutableLongStateOf(0L)          // last remote-key press: restarts the auto-hide timer
    var streams by mutableStateOf<List<Stream>>(emptyList())
    var current by mutableIntStateOf(0)
    var audio by mutableStateOf<List<TrackOpt>>(emptyList())
    var subs by mutableStateOf<List<TrackOpt>>(emptyList())
}

interface PlayerActions {
    fun togglePlay()
    fun pickAudio(id: String)
    fun pickSub(id: String)
    fun pickStream(index: Int)
    fun nextLink()
    fun loadTracks()
}

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = s % 3600 / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
private fun CtlButton(icon: ImageVector, desc: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Focusable(onClick, modifier, shape = CircleShape, ring = false) { f ->
        Box(Modifier.size(56.dp).background(if (f) Color.White else Color.Transparent), Alignment.Center) {
            Icon(icon, desc, tint = if (f) Color(0xFF111215) else Color.White, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
fun PlayerOverlay(st: PlayerUiState, act: PlayerActions) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(st.mode, st.panel) {
        if (st.mode == 2 && st.panel == null) {
            delay(80)
            try { playFocus.requestFocus() } catch (e: Exception) { /* not laid out yet */ }
        }
    }
    // auto-hide: progress-only after 2.5s; full controls after 5s while playing (they stay up when paused)
    LaunchedEffect(st.mode, st.stamp, st.panel) {
        if (st.mode != 0 && st.panel == null) {
            delay(if (st.mode == 1) 2500L else 5000L)
            if (st.mode == 1 || st.playing) st.mode = 0
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (st.mode != 0) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .padding(start = 40.dp, end = 40.dp, top = 40.dp, bottom = 20.dp)
                    .then(if (st.mode == 1 || st.panel != null) Modifier.focusProperties { canFocus = false } else Modifier),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(st.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (st.via.isNotBlank()) Text("via ${st.via}", color = Color(0xFFD5D8DE), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!st.live) {
                    val frac = if (st.dur > 0) (st.pos.toFloat() / st.dur).coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().height(6.dp).background(Color(0x40FFFFFF), CircleShape)) {
                        Box(Modifier.fillMaxWidth(frac).height(6.dp).background(Accent, CircleShape))
                    }
                }
                LayoutRow(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (st.mode == 2) {
                        CtlButton(if (st.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", { act.togglePlay() }, Modifier.focusRequester(playFocus))
                        CtlButton(Icons.Rounded.ClosedCaption, "Subtitles", { act.loadTracks(); st.panel = "subs" })
                        CtlButton(Icons.Rounded.Audiotrack, "Audio", { act.loadTracks(); st.panel = "audio" })
                        CtlButton(Icons.Rounded.SwapHoriz, "Change source", { st.panel = "source" })
                        CtlButton(Icons.Rounded.Info, "Source details", { st.panel = "info" })
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (st.live) "LIVE" else "${fmt(st.pos)} / ${fmt(st.dur)}",
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        st.panel?.let { p ->
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), Alignment.Center) {
                when (p) {
                    "subs" -> TrackPanel("Subtitles", st.subs) { act.pickSub(it); st.panel = null }
                    "audio" -> TrackPanel("Audio", st.audio) { act.pickAudio(it); st.panel = null }
                    "source" -> GlassPanel(Modifier.width(780.dp).height(480.dp)) {
                        Column {
                            StreamPicker(
                                title = st.title, streams = st.streams, current = st.current,
                                onPick = { s, _ ->
                                    val i = st.streams.indexOfFirst { it === s }
                                    if (i >= 0) act.pickStream(i)
                                    st.panel = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                            LayoutRow(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 16.dp)) {
                                Btn("Skip to next link", { act.nextLink(); st.panel = null })
                            }
                        }
                    }
                    "info" -> GlassPanel(Modifier.width(720.dp).height(420.dp)) {
                        val s = st.streams.getOrNull(st.current)
                        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Source details", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(s?.name ?: "Stream", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                Text(s?.title ?: s?.description ?: "No extra details from this source.", color = Color(0xFFD5D8DE), fontSize = 14.sp)
                                if (s?.title != null && s.description != null) Text(s.description, color = TextDim, fontSize = 13.sp)
                                Text("Link ${st.current + 1} of ${st.streams.size}  ·  Player: ${st.engine}", color = TextDim, fontSize = 13.sp)
                            }
                            Btn("Close", { st.panel = null })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackPanel(title: String, opts: List<TrackOpt>, onPick: (String) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        try { first.requestFocus() } catch (e: Exception) { /* not laid out yet */ }
    }
    GlassPanel(Modifier.width(460.dp).height(380.dp)) {
        Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            if (opts.isEmpty()) {
                Text("No $title tracks found in this file.", color = TextDim, fontSize = 14.sp)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(opts) { i, o ->
                        GlassItem({ onPick(o.id) }, if (i == 0) Modifier.focusRequester(first) else Modifier) { f ->
                            LayoutRow(verticalAlignment = Alignment.CenterVertically) {
                                Text(o.label, color = if (f) Color(0xFF111215) else Color.White, fontSize = 15.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (o.selected) Icon(Icons.Rounded.Check, "Selected", tint = if (f) Color(0xFF111215) else Accent, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
