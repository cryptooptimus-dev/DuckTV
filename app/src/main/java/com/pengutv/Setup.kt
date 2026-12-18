package com.pengutv

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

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
internal class SearchMemory {
    val pages = object : LinkedHashMap<String, SearchPage>(6, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchPage>) = size > 5
    }
    val recent = androidx.compose.runtime.mutableStateListOf<String>()
    fun record(query: String) {
        recent.removeAll { it.equals(query, ignoreCase = true) }
        recent.add(0, query)
        if (recent.size > 10) recent.removeAt(10)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SearchScreen(prefs: Prefs, memory: SearchMemory, onOpen: (Item) -> Unit) {
    val client = remember { Repository(prefs).tmdb }
    SearchContent(memory, client?.let { it::search }, onOpen)
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun SearchContent(memory: SearchMemory, client: (suspend (String, Int) -> SearchPage)?, onOpen: (Item) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    var input by rememberSaveable { mutableStateOf("") }
    val query = input.trim()
    val key = query.lowercase()
    val grid = androidx.compose.runtime.key(key) { rememberLazyGridState() }
    var attempt by remember { mutableStateOf(0) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var focusIndex by remember { mutableStateOf(-1) }
    var result by remember(key) { mutableStateOf(memory.pages[key]) }
    var error by remember(key) { mutableStateOf(false) }
    var loading by remember(key) { mutableStateOf(false) }
    var next by remember { mutableStateOf(false) }
    val titles = result?.titles.orEmpty()

    fun submit() {
        if (client == null || query.isEmpty()) return
        keyboard?.hide()
        memory.record(query)
        if (loading && submitted && !next) return
        submitted = true
        focusIndex = 0
        next = false
        attempt++
    }

    var voiceMissing by remember { mutableStateOf(false) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { reply ->
        val word = reply.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()?.trim().orEmpty()
        if (reply.resultCode == android.app.Activity.RESULT_OK && word.isNotBlank()) {
            input = word
            next = false
            memory.record(word)
            submitted = true
            focusIndex = 0
            attempt++
        }
    }

    LaunchedEffect(key, attempt) {
        val api = client ?: return@LaunchedEffect
        if (query.isBlank() || (query.length < 2 && !submitted)) return@LaunchedEffect
        val previous = result
        if (previous != null && !next) {
            error = false
            if (previous.titles.isEmpty()) focusIndex = -1
            if (attempt > 0 && submitted && previous.titles.isNotEmpty()) grid.scrollToItem(0)
            return@LaunchedEffect
        }
        error = false
        loading = true
        try {
            if (!submitted && !next) delay(400)
            val page = api(query, (previous?.page ?: 0) + 1)
            val merged = (previous?.titles.orEmpty() + page.titles).distinctBy(::itemKey)
            val current = page.copy(titles = merged)
            result = current
            memory.pages[key] = current
            if (previous == null) grid.scrollToItem(0)
            else if (merged.size > previous.titles.size && focusIndex >= 0) grid.scrollToItem(previous.titles.size)
            if (focusIndex >= merged.size) focusIndex = -1
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            error = true
            focusIndex = -1
        } finally {
            loading = false
        }
    }
    Column(Modifier.fillMaxSize().padding(32.dp)
        .onFocusChanged { if (!it.hasFocus) focusIndex = -1 }
        .focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            input, {
                input = it
                submitted = false
                focusIndex = -1
                next = false
            }, label = { Text("Search movies & series") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().tvTarget("query", true).dpadEscape(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() })
        )
        if (client == null) {
            Text("Add a TMDB key in Settings to search.", color = Color.LightGray)
            return@Column
        }
        LayoutRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (query.isNotEmpty()) Btn("Search", { submit() }, Modifier.tvTarget("submit"))
            if (voiceMissing) Text("Voice input unavailable on this device.", color = TextDim)
            else Btn("Voice search", {
                try {
                    voice.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                } catch (_: android.content.ActivityNotFoundException) {
                    voiceMissing = true
                } catch (_: SecurityException) {
                    voiceMissing = true
                }
            }, Modifier.tvTarget("voice"))
        }
        when {
            error -> Btn("Search failed · Retry", { attempt++ })
            loading -> Text("Searching…", color = Color.LightGray)
            query.isEmpty() -> {
                if (memory.recent.isNotEmpty()) {
                    Text("Recent searches", color = TextDim)
                    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(memory.recent.size) { i ->
                            val term = memory.recent[i]
                            Btn(term, { input = term; next = false; submitted = true; focusIndex = 0; attempt++ })
                        }
                    }
                    Btn("Clear history", { memory.recent.clear(); memory.pages.clear() })
                }
            }
            result == null -> Text("Enter another character or press Search.", color = TextDim)
            titles.isEmpty() -> Text("No matching movies or series.", color = TextDim)
        }
        LazyVerticalGrid(
            GridCells.Adaptive(140.dp), state = grid,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(titles, key = { _, item -> itemKey(item) }) { i, item ->
                val requested = if (i == focusIndex && !loading) {
                    val target = remember { FocusRequester() }
                    LaunchedEffect(attempt) {
                        target.requestFocus()
                        focusIndex = -1
                    }
                    Modifier.focusRequester(target)
                } else Modifier
                PosterCard(item, onClick = { memory.record(query); onOpen(item) },
                    modifier = Modifier.tvTarget("result/${itemKey(item)}").then(requested))
            }
            if (result?.hasNext == true && !error) item {
                Btn(if (loading) "Loading…" else "More results", {
                    if (!loading) { next = true; focusIndex = titles.size; attempt++ }
                })
            }
        }
    }
}
