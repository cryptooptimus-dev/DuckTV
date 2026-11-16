package com.pengutv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.delay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Everything on one streaming platform (the "More" card at the end of a row).
 * Telugu titles come first, then Hindi, then Tamil, Malayalam, Kannada, then anything else made in India.
 */
@Composable
fun MoreScreen(prefs: Prefs, name: String, providerId: Int, kind: String, onOpen: (Item) -> Unit) {
    val repo = remember { Repository(prefs) }
    val scope = rememberCoroutineScope()
    val cols = 6
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    val seen = remember { HashSet<Int>() }
    var page by remember { mutableIntStateOf(1) }
    var rows by remember { mutableIntStateOf(0) }       // rows on screen: 4 first, 4 more per click
    var done by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    /** Pulls pages (newest first) until [need] titles are loaded or the platform is exhausted. */
    suspend fun fill(need: Int) {
        while (items.size < need && !done) {
            val got = repo.morePage(providerId, kind, page)
            val fresh = got.filter { it.tmdbId != null && seen.add(it.tmdbId) }
            if (fresh.isNotEmpty()) items = items + fresh
            if (got.isEmpty() || page >= 25) done = true else page++
        }
    }

    fun more() {
        if (busy) return
        busy = true
        rows += 4
        scope.launch { try { fill(rows * cols) } finally { busy = false } }
    }
    LaunchedEffect(Unit) { more() }

    // Keep the remote cursor on THIS page: park it on the button while the first titles load, then move it
    // onto the first poster. Without this Compose hands focus back to the first item of the menu (Home).
    val firstPoster = remember { FocusRequester() }
    val loadBtn = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        try { loadBtn.requestFocus() } catch (e: Exception) { /* not laid out yet */ }
    }
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty()) {
            delay(150)
            try { firstPoster.requestFocus() } catch (e: Exception) { /* grid not laid out yet */ }
        }
    }

    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("$name · ${if (kind == "tv") "Series" else "Movies"}", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Everything on $name · newest releases first", color = Color.Gray, fontSize = 13.sp)
        if (busy && items.isEmpty()) GlassLoading(modifier = Modifier.padding(vertical = 8.dp))
        LazyVerticalGrid(
            GridCells.Fixed(cols),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(items.take(rows * cols)) { i, item ->
                PosterCard(item, onClick = { onOpen(item) }, modifier = if (i == 0) Modifier.focusRequester(firstPoster) else Modifier)
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (!done || items.size > rows * cols) Btn(if (busy) "Loading…" else "Show 4 more rows", { more() }, Modifier.focusRequester(loadBtn))
                else Text("That's everything on $name.", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}
