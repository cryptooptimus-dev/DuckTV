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
    val langs = remember { repo.langPriority() }
    var items by remember { mutableStateOf<List<Item>>(emptyList()) }
    val seen = remember { HashSet<Int>() }
    var stage by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var done by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    /** Pulls pages (language by language) until at least [minNew] new titles were added or the platform is exhausted. */
    suspend fun fill(minNew: Int) {
        var added = 0
        while (added < minNew && !done) {
            val lang = langs.getOrNull(stage)   // past the language list: anything made in India
            val got = repo.morePage(providerId, kind, lang, page)
            val fresh = got.filter { it.tmdbId != null && seen.add(it.tmdbId) }
            if (fresh.isNotEmpty()) { items = items + fresh; added += fresh.size }
            if (got.isEmpty() || page >= 6) {
                stage++; page = 1
                if (stage > langs.size) done = true
            } else page++
        }
    }

    fun more() {
        if (busy || done) return
        busy = true
        scope.launch { try { fill(24) } finally { busy = false } }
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
        Text("Everything on $name · Telugu first, then Hindi, then other languages", color = Color.Gray, fontSize = 13.sp)
        if (busy && items.isEmpty()) GlassLoading(modifier = Modifier.padding(vertical = 8.dp))
        LazyVerticalGrid(
            GridCells.Adaptive(140.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(items) { i, item ->
                PosterCard(item, onClick = { onOpen(item) }, modifier = if (i == 0) Modifier.focusRequester(firstPoster) else Modifier)
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (!done) Btn(if (busy) "Loading…" else "Load more", { more() }, Modifier.focusRequester(loadBtn))
                else Text("That's everything on $name.", color = Color.Gray, fontSize = 14.sp)
            }
        }
    }
}
