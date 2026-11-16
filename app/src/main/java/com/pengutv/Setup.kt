package com.pengutv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------- Setup ----------------
@Composable
fun SetupScreen(prefs: Prefs, onDone: () -> Unit) {
    var addon by remember { mutableStateOf(prefs.addonUrl) }
    var tmdb by remember { mutableStateOf(prefs.tmdbKey) }

    fun saveAll(a: String?, t: String?) {
        a?.let { prefs.addonUrl = it }
        t?.let { prefs.tmdbKey = it }
        HomeCache.byKey.clear(); HomeCache.live = null; HomeCache.liveAddon = null
    }

    LayoutRow(Modifier.fillMaxSize().padding(48.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Setup", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text(
                "Paste your personal PenguPlay install URL and a free TMDB v3 API key. " +
                    "Easier: scan the QR code with your phone and paste them there. " +
                    "More stream addons can be added later under Settings → Sources.",
                color = Color.LightGray, fontSize = 15.sp
            )
            OutlinedTextField(
                addon, { addon = it }, label = { Text("PenguPlay addon URL") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
            )
            OutlinedTextField(
                tmdb, { tmdb = it }, label = { Text("TMDB API key (v3)") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
            Btn("Save & continue", { saveAll(addon, tmdb); onDone() })
        }
        QrPanel(
            fields = listOf(
                "addon" to "PenguPlay addon URL",
                "tmdb" to "TMDB API key (v3)"
            ),
            onReceived = { m -> saveAll(m["addon"], m["tmdb"]); onDone() },
            modifier = Modifier.width(260.dp)
        )
    }
}

// ---------------- Search ----------------
@Composable
fun SearchScreen(prefs: Prefs, onOpen: (Item) -> Unit) {
    val repo = remember { Repository(prefs) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val firstResult = remember { FocusRequester() }
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>(if (repo.tmdb == null) "Add a TMDB key in Settings to search." else null) }

    fun run() {
        val t = repo.tmdb ?: return
        focus.clearFocus() // closes the on-screen keyboard so the remote can reach the results
        scope.launch {
            msg = "Searching…"
            try { results = t.search(q); msg = if (results.isEmpty()) "No results." else "Use the remote to pick a result ▼" }
            catch (e: Exception) { msg = "Search failed: ${e.message}" }
        }
    }

    // When results arrive, move remote focus straight onto the first poster.
    LaunchedEffect(results) {
        if (results.isNotEmpty()) {
            delay(200)
            try { firstResult.requestFocus() } catch (e: Exception) { /* grid not laid out yet */ }
        }
    }

    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            q, { q = it }, label = { Text("Search movies & series") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().dpadEscape(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { run() })
        )
        Btn("Search", { run() })
        msg?.let { Text(it, color = Color.LightGray) }
        LazyVerticalGrid(
            GridCells.Adaptive(140.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(results) { i, item ->
                PosterCard(
                    item, onClick = { onOpen(item) },
                    modifier = if (i == 0) Modifier.focusRequester(firstResult) else Modifier
                )
            }
        }
    }
}
