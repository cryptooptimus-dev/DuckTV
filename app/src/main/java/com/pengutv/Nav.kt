package com.pengutv

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

private class NavEntry(val label: String, val icon: ImageVector, val target: Screen)

/** Screens that live under the Settings entry of the rail. */
private fun isSettingsArea(s: Screen) = s == Screen.Settings || s == Screen.Profiles || s == Screen.Sources || s == Screen.Setup || s == Screen.Info

// ---------------- Left navigation rail ----------------
/**
 * Slim icon rail. Pressing Left from the content (or moving onto it) expands it over the page and shows the names;
 * moving back to the content collapses it again.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun NavRail(current: Screen, focus: FocusRoute, onNav: (Screen) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val width = if (expanded) 220.dp else 72.dp
    val selectedItem = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val section = when (current) {
        is Screen.More -> current.back
        Screen.M3u -> Screen.Live
        else -> current
    }
    fun returnToContent(): Boolean {
        val previous = focus.active
        if (previous != null) {
            previous.requestFocus()
            if (!expanded) return true
        }
        return manager.moveFocus(FocusDirection.Right)
    }
    BackHandler(enabled = expanded) { if (!returnToContent()) onNav(Screen.Home) }
    val entries = remember {
        listOf(
            NavEntry("Home", Icons.Rounded.Home, Screen.Home),
            NavEntry("Search", Icons.Rounded.Search, Screen.Search),
            NavEntry("Library", Icons.Rounded.Bookmarks, Screen.Watchlist),
            NavEntry("Movies", Icons.Rounded.Movie, Screen.Movies),
            NavEntry("Series", Icons.Rounded.VideoLibrary, Screen.Series),
            NavEntry("Live TV", Icons.Rounded.LiveTv, Screen.Live),
            NavEntry("Settings", Icons.Rounded.Settings, Screen.Settings)
        )
    }
    Column(
        modifier.width(width).fillMaxHeight()
            .onFocusChanged { expanded = it.hasFocus; if (it.hasFocus) focus.pending = false }
            .onPreviewKeyEvent {
                it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight && returnToContent()
            }
            .focusProperties { enter = { selectedItem } }
            .focusGroup()
            .background(if (expanded) Panel.copy(alpha = 0.97f) else Bg)
            .padding(vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        entries.forEach { e ->
            val selected = if (e.target == Screen.Settings) isSettingsArea(section) else section == e.target
            NavItem(e.label, e.icon, selected, expanded, selectedItem) { if (current == e.target) returnToContent() else onNav(e.target) }
        }
        }
        NavItem("Buy me a coffee", Icons.Rounded.LocalCafe, current == Screen.Coffee, expanded, selectedItem) { onNav(Screen.Coffee) }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, expanded: Boolean, selectedItem: FocusRequester, onClick: () -> Unit) {
    Focusable(onClick, Modifier.then(if (selected) Modifier.focusRequester(selectedItem) else Modifier).padding(horizontal = 10.dp).fillMaxWidth(), shape = RoundedCornerShape(50), ring = false) { f ->
        val dark = selected && !f
        LayoutRow(
            Modifier.fillMaxWidth().height(46.dp).background(if (f) Pill else if (selected) Accent else Color.Transparent),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(52.dp), Alignment.Center) {
                Icon(icon, label, tint = if (dark) OnAccent else Color.White, modifier = Modifier.size(24.dp))
            }
            if (expanded) {
                Text(
                    label, color = if (dark) OnAccent else Color.White, fontSize = 16.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Clip
                )
            }
        }
    }
}

@Composable
fun LiveCard(item: Item, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Focusable(onClick, modifier.size(width = 200.dp, height = 112.dp)) {
        Box(Modifier.fillMaxSize().background(PanelDeep)) {
            // channel logos are small and often square: fit them, don't crop
            item.poster?.let { AsyncImage(it, item.title, Modifier.fillMaxSize().padding(bottom = 26.dp, top = 8.dp), contentScale = ContentScale.Fit) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))))
            Text(item.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            item.rating?.let {
                Text(it, color = OnAccent, fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopEnd).background(Accent).padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
    }
}
