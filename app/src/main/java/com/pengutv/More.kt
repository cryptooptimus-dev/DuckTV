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
internal class CatalogWindow {
    val items = mutableStateOf<List<Item>>(emptyList())
    val seen = HashSet<Int>()
    val page = mutableIntStateOf(1)
    val rows = mutableIntStateOf(0)
    val done = mutableStateOf(false)
}

@Composable
internal fun MoreScreen(window: CatalogWindow, prefs: Prefs, name: String, providerId: Int, kind: String, onOpen: (Item) -> Unit) {
    val repo = remember { Repository(prefs) }
    val scope = rememberCoroutineScope()
    val cols = 6
    var items by window.items
    val seen = window.seen
    var page by window.page
    var rows by window.rows
    var done by window.done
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
    LaunchedEffect(Unit) {
        if (rows == 0) more()
        else if (!done && items.size < rows * cols) {
            busy = true
            try { fill(rows * cols) } finally { busy = false }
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
            itemsIndexed(items.take(rows * cols), key = { _, item -> itemKey(item) }) { i, item ->
                PosterCard(item, onClick = { onOpen(item) }, modifier = Modifier.tvTarget("poster/${itemKey(item)}", i == 0))
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (!done || items.size > rows * cols) Btn(if (busy) "Loading…" else "Show 4 more rows", { more() }, Modifier.tvTarget("load", items.isEmpty() && !busy))
                else Text("That's everything on $name.", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}
