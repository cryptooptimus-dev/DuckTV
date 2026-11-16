package com.pengutv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** A rounded filter pill. The selected one uses the theme accent. */
@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Focusable(onClick, modifier, shape = RoundedCornerShape(50)) { f ->
        Text(
            label, color = if (selected) OnAccent else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.background(if (selected) Accent else if (f) Pill else PanelDeep)
                .padding(horizontal = 18.dp, vertical = 9.dp)
        )
    }
}

@Composable
fun IconChip(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Focusable(onClick, shape = CircleShape) { f ->
        Box(Modifier.size(38.dp).background(if (f) Pill else PanelDeep), Alignment.Center) {
            Icon(icon, desc, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The list of links for a title, with a filter row: refresh, All, then one chip per source (addon) that answered.
 * [onPick] receives the chosen link and the list currently shown, so auto-next stays inside the filter.
 */
@Composable
fun StreamPicker(
    title: String,
    streams: List<Stream>,
    onPick: (Stream, List<Stream>) -> Unit,
    modifier: Modifier = Modifier,
    current: Int = -1,
    onRefresh: (() -> Unit)? = null
) {
    val sources = remember(streams) { streams.mapNotNull { it.src }.distinct() }
    var sel by remember(streams) { mutableStateOf<String?>(null) }
    val shown = remember(streams, sel) { if (sel == null) streams else streams.filter { it.src == sel } }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        try { first.requestFocus() } catch (e: Exception) { /* list not laid out yet */ }
    }
    Column(modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Choose a stream", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(title, color = TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRefresh != null) item { IconChip(Icons.Rounded.Refresh, "Refresh", onRefresh) }
            item { Chip("All", sel == null, { sel = null }) }
            items(sources) { s -> Chip(s, sel == s, { sel = s }) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
            itemsIndexed(shown) { i, s ->
                val isCurrent = current >= 0 && streams.getOrNull(current) === s
                GlassItem({ onPick(s, shown) }, if (i == 0) Modifier.focusRequester(first) else Modifier) { f ->
                    Text(
                        (if (isCurrent) "▶ " else "") + (s.name ?: "Stream"),
                        color = if (f) Color(0xFF111215) else Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        s.title ?: s.description ?: "",
                        color = if (f) Color(0xFF50555E) else TextDim, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
