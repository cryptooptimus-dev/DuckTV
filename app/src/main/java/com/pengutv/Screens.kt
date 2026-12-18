package com.pengutv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

// ---------------- Home ----------------
/**
 * Home / Movies / Series. Top: one icon per streaming app (Aha, Netflix, ...) for the chosen languages.
 * Below: at most four rows for the selected icon, one full row on screen at a time (Up/Down moves between them).
 */
@Composable
fun HomeScreen(prefs: Prefs, filter: String?, onOpen: (Item) -> Unit, onResume: (Progress) -> Unit, onMore: (Item) -> Unit = {}, onSearch: () -> Unit = {}) {
    val ctx = LocalContext.current
    val lib = remember { Library.get(ctx) }
    val langs = remember { prefs.languages }
    val langKey = remember(langs) { langs.joinToString(",") }
    val providers = remember(langKey) { providersFor(langs) }
    val selKey = remember(filter) { "${prefs.activeProfile}|${filter ?: "home"}" }
    var selected by remember { mutableIntStateOf(HomeCache.sel[selKey]?.takeIf { id -> providers.any { it.id == id } } ?: -1) }   // -1 = For You, else provider ID
    val provider = providers.firstOrNull { it.id == selected }
    var logos by remember { mutableStateOf(HomeCache.logos ?: emptyMap()) }
    LaunchedEffect(Unit) { if (logos.isEmpty()) logos = Repository(prefs).providerLogos() }

    // Continue Watching lives only on Home / For You and counts as one of the four rows
    var continueList by remember { mutableStateOf(if (filter == null) lib.continueList() else emptyList()) }
    var removedMsg by remember { mutableStateOf<String?>(null) }
    val key = "${provider?.id ?: 0}|$selKey|$langKey"
    var rows by remember(key) { mutableStateOf(HomeCache.byKey[key] ?: emptyList()) }
    var loading by remember(key) { mutableStateOf(HomeCache.byKey[key] == null) }
    LaunchedEffect(key) {
        if (HomeCache.byKey[key] == null) {
            loading = true
            val r = try { Repository(prefs).homeRows(provider, filter) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { emptyList() }
            if (r.isNotEmpty()) HomeCache.byKey[key] = r
            rows = r
            loading = false
        }
    }
    val showContinue = provider == null && continueList.isNotEmpty()
    val shown = remember(rows, showContinue) { if (showContinue) rows.take(3) else rows.take(4) }

    var focused by remember(key) { mutableStateOf<Item?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    val firstItem = continueList.takeIf { showContinue }?.firstOrNull()?.item ?: shown.firstOrNull()?.items?.firstOrNull()
    val info = focused ?: firstItem
    val positions = androidx.compose.runtime.saveable.rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize()) {
        // ---- app icons ----
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(76.dp)
        ) {
            item {
                SourceChip(-1, null, "For You", selected == -1, { selected = -1; HomeCache.sel[selKey] = -1 }, { hint = "For You · ${langNames(langs)}" })
            }
            itemsIndexed(providers, key = { _, p -> p.id }) { _, p ->
                SourceChip(p.id, logos[p.id], p.name, selected == p.id, { selected = p.id; HomeCache.sel[selKey] = p.id }, { hint = "${p.name} · ${langNames(langs)}" })
            }
        }
        // ---- what is under the cursor ----
        Column(Modifier.fillMaxWidth().height(70.dp).padding(horizontal = 32.dp), verticalArrangement = Arrangement.Center) {
            val h = hint
            if (h != null) {
                Text(h, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            } else if (info != null) {
                Text(
                    listOfNotNull(info.title, info.year, info.rating?.let { "★ $it" }).joinToString("  ·  "),
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(info.overview ?: "", color = TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        positions.SaveableStateProvider(key) {
        when {
            loading && !showContinue -> Box(Modifier.fillMaxSize(), Alignment.Center) { GlassLoading() }
            shown.isEmpty() && !showContinue ->
                Centered(if (provider != null) "Nothing from ${provider.name} in ${langNames(langs)} right now." else "Nothing to show. Check Settings: addon URL and TMDB key.")
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (showContinue) item {
                    // each block is exactly one screen of rows, so a row is never cut off
                    Column(Modifier.fillParentMaxHeight(), verticalArrangement = Arrangement.Center) {
                        Text(
                            removedMsg ?: "Continue Watching   ·   hold OK on a title to remove it",
                            color = if (removedMsg != null) Accent else Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 32.dp, bottom = 4.dp)
                        )
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(continueList, key = { itemKey(it.item) }) { p ->
                                ContinueCard(
                                    p, modifier = Modifier.tvTarget("continue/${itemKey(p.item)}"), onClick = { onResume(p) },
                                    onLongClick = {
                                        lib.removeTitleProgress(itemKey(p.item))
                                        continueList = lib.continueList()
                                        removedMsg = "Removed “${p.item.title}” from Continue Watching"
                                    },
                                    onFocus = { focused = p.item; hint = null }
                                )
                            }
                        }
                    }
                }
                items(shown, key = { "$key/${it.title}" }) { row ->
                    Column(Modifier.fillParentMaxHeight(), verticalArrangement = Arrangement.Center) {
                        Text(row.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 32.dp, bottom = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LazyRow(
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(row.items, key = { "${it.type}/${itemKey(it)}" }) { it2 ->
                                val target = Modifier.tvTarget("$key/${row.title}/${itemKey(it2)}")
                                if (it2.type == "more") MoreCard(it2.title, { onMore(it2) }, target)
                                else PosterCard(it2, modifier = target, onClick = { onOpen(it2) }, onFocus = { focused = it2; hint = null })
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

private fun langNames(codes: List<String>) = codes.mapNotNull { c -> LANGUAGES.firstOrNull { it.second == c }?.first }.joinToString(" + ")

/** One app icon in the strip on top of Home: the platform logo (or its name until the logo arrives). */
@Composable
private fun SourceChip(id: Int, logo: String?, name: String, selected: Boolean, onClick: () -> Unit, onFocus: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Focusable(onClick, Modifier.tvTarget("provider/$id", selected).size(width = if (id == -1) 104.dp else 56.dp, height = 56.dp), onFocus, shape = shape) { f ->
        Box(
            Modifier.fillMaxSize()
                .background(if (logo != null) Color(0xFF1A1C21) else if (f) GlassFocus else GlassFill)
                .border(3.dp, if (selected) Accent else Color.Transparent, shape),
            Alignment.Center
        ) {
            if (logo != null) AsyncImage(logo, name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(if (id == -1) name else name.take(3), color = if (f) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp))
        }
    }
}

@Composable
fun Hero(item: Item?, modifier: Modifier = Modifier) {
    Box(modifier) {
        val img = item?.backdrop ?: item?.poster
        if (img != null) AsyncImage(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Bg))))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Color.Transparent))))
        if (item != null) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 16.dp).width(520.dp)) {
                Text(item.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(item.year, item.rating?.let { "★ $it" }, when (item.type) { "series" -> "Series"; "tv" -> "Live"; else -> "Movie" }).joinToString("  ·  "),
                    color = Color.LightGray, fontSize = 14.sp)
                Text(item.overview ?: "", color = Color.White, fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun Centered(text: String) = Box(Modifier.fillMaxSize(), Alignment.Center) { Text(text, color = Color.LightGray, fontSize = 18.sp) }

// ---------------- Detail + stream picker ----------------
@Composable
fun DetailScreen(item: Item, repo: Repository, resume: Progress? = null, autoPlayOn: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lib = remember { Library.get(ctx) }
    val isLive = item.type == "tv"
    var inWatch by remember { mutableStateOf(lib.inWatchlist(item)) }
    var hasProgress by remember { mutableStateOf(lib.hasProgress(itemKey(item))) }
    /** What we are about to play, so progress is saved under the right title/episode. */
    var launchInfo by remember { mutableStateOf<Progress?>(null) }
    var imdb by remember { mutableStateOf(item.id) }
    var tvId by remember { mutableStateOf<Int?>(null) }
    var seasons by remember { mutableStateOf(1) }
    var season by remember { mutableStateOf(1) }
    var episodes by remember(tvId, season) { mutableStateOf<List<Episode>>(emptyList()) }
    var streams by remember { mutableStateOf<List<Stream>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var pickerTitle by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }          // a stream lookup is running
    var loadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val gen = remember { intArrayOf(0) }
    // Addon-native titles ("cnc:..." ids) are described by their addon's own meta, not TMDB/IMDb.
    val native = item.source != null
    var videos by remember { mutableStateOf<List<Video>>(emptyList()) }
    var metaLoaded by remember { mutableStateOf(!native) }
    var overview by remember { mutableStateOf(item.overview) }
    val isSeries = if (native) videos.isNotEmpty() else item.type == "series"
    val seasonNumbers = if (native) videos.mapNotNull { it.season }.distinct().sorted() else (1..seasons).toList()
    val shownEpisodes = if (native) {
        videos.filter { it.season == season }.sortedBy { it.episode }
            .map { Episode(it.episode ?: 0, it.title ?: it.name ?: "Episode ${it.episode}", null, it.thumbnail) }
    } else episodes

    LaunchedEffect(item) {
        if (native && isLive) { metaLoaded = true; return@LaunchedEffect }   // live channels have no episodes to fetch
        if (native) {
            try {
                val m = repo.addonByBase(item.source)?.meta(item.nativeType, item.id!!)
                if (m != null) {
                    videos = m.videos.filter { it.season != null && it.episode != null }
                    overview = m.description ?: overview
                    videos.mapNotNull { it.season }.minOrNull()?.let { season = it }
                }
            } catch (e: Exception) { status = "Couldn't load details: ${e.message}" }
            metaLoaded = true
            return@LaunchedEffect
        }
        repo.recordView(item)
        imdb = repo.resolveImdb(item)
        if (item.type == "series") {
            tvId = repo.tmdbTvId(item, imdb)
            tvId?.let { id -> seasons = try { repo.tmdb!!.seasonCount(id) } catch (e: Exception) { 1 } }
        }
    }
    LaunchedEffect(tvId, season) {
        val id = tvId ?: return@LaunchedEffect
        episodes = try { repo.tmdb!!.episodes(id, season) } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel } catch (e: Exception) { emptyList() }
    }

    fun play(s: Stream, all: List<Stream> = listOf(s)) {
        val info = launchInfo
        if (!isLive && info != null) lib.upsertProgress(info)   // appears under Continue Watching once you've watched a bit
        // the player gets the whole ranked list, starting at the chosen link, and moves on by itself if a link fails
        val queue = all.dropWhile { it !== s } + all.takeWhile { it !== s }
        PlayerActivity.launch(ctx, queue, live = isLive, key = if (isLive) null else info?.key, title = pickerTitle.ifBlank { item.title })
    }

    fun load(streamType: String, streamId: String?, title: String, label: String = "", autoPlay: Boolean = false) {
        if (streamId == null) { status = "Couldn't find an IMDb id for this title (TMDB key set?)."; return }
        status = null; pickerTitle = title
        launchInfo = Progress(
            key = if (label.isEmpty()) itemKey(item) else "${itemKey(item)}|$label",
            item = item, streamType = streamType, streamId = streamId, label = label
        )
        loadJob?.cancel()          // only one lookup at a time: a newer request replaces the older one
        loading = true
        val myGen = ++gen[0]
        loadJob = scope.launch {
            try {
                val list = repo.streams(streamType, streamId, only = if (native) item.source else null)
                ensureActive()     // the user left (or asked for something else) while we were fetching: do nothing
                if (autoPlay && list.isNotEmpty()) {   // "Continue" from Home: straight into the best stream
                    status = null
                    play(list.first(), list)
                    return@launch
                }
                if (list.isNotEmpty() && item.type == "tv") {
                    status = null
                    PlayerActivity.launch(ctx, list, live = true, title = item.title)
                    return@launch
                }
                status = if (list.isEmpty())"PenguPlay returned no playable streams for $streamType/$streamId after 3 tries. Try again in a minute, or try another title." else null
                if (list.isNotEmpty()) streams = list
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { status = "Stream lookup failed: ${e.message}"
            } finally { if (gen[0] == myGen) loading = false }
        }
    }

    BackHandler(enabled = streams != null) { streams = null }
    // Back while "Loading…" cancels the lookup instead of leaving it running in the background
    BackHandler(enabled = loading) { loadJob?.cancel(); loading = false }
    DisposableEffect(Unit) { onDispose { loadJob?.cancel() } }

    fun movieLoad(auto: Boolean) {
        when {
            item.type == "tv" -> load("tv", imdb, item.title)
            native -> load(item.nativeType, item.id, item.title, autoPlay = auto)
            else -> load("movie", imdb, item.title, autoPlay = auto)
        }
    }

    /** Opens the glass stream picker for whatever was last played (or the movie itself). */
    fun chooseStream() {
        val last = launchInfo
        if (last != null) load(last.streamType, last.streamId, if (last.label.isEmpty()) item.title else "${item.title} ${last.label}", last.label, autoPlay = false)
        else movieLoad(false)
    }

    // Auto-play: start as soon as the title is opened. Back from the player returns here; "Choose stream" picks a link by hand.
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(metaLoaded, imdb) {
        if (autoPlayOn && !autoStarted && resume == null && !isLive && !isSeries && metaLoaded &&
            (if (native) item.id != null else imdb != null)) {
            autoStarted = true
            movieLoad(true)
        }
    }

    // A live channel from an addon: go straight to playing it (the player skips dead links by itself)
    LaunchedEffect(item) {
        if (isLive && native) load("tv", item.id, item.title, autoPlay = true)
    }

    // Opened from Continue Watching: look up streams for that exact title/episode and start playing (resumes by key)
    LaunchedEffect(resume) {
        resume?.let { load(it.streamType, it.streamId, it.item.title, it.label, autoPlay = true) }
    }

    Box(Modifier.fillMaxSize()) {
        (item.backdrop ?: item.poster)?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg, Bg.copy(alpha = 0.87f), Bg.copy(alpha = 0.33f)))))

        val list = streams
        run {
            Column(
                Modifier.fillMaxSize().padding(48.dp).then(if (list != null) Modifier.focusProperties { canFocus = false } else Modifier),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(item.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                Text(listOfNotNull(item.year, item.rating?.let { "★ $it" }, if (isSeries) "Series" else if (item.type == "tv") "Live" else "Movie").joinToString("  ·  "),
                    color = Color.LightGray, fontSize = 15.sp)
                Text(overview ?: "", color = Color.White, fontSize = 15.sp, maxLines = 5,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.width(620.dp))
                LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!isSeries && metaLoaded) Btn("▶  Play", { movieLoad(autoPlayOn) })
                    // pick a link by hand (after auto-play, press Back from the player and come here)
                    if (!isLive && (!isSeries || launchInfo != null)) Btn("Choose stream", { chooseStream() })
                    if (!isLive) {
                        Btn(if (inWatch) "✓ In Library · remove" else "＋ Add to Library", {
                            if (inWatch) lib.removeWatch(item) else lib.addWatch(item)
                            inWatch = lib.inWatchlist(item)
                        })
                        if (hasProgress) Btn("✕ Remove from Continue Watching", {
                            lib.removeTitleProgress(itemKey(item))
                            hasProgress = false
                        })
                    }
                }
                if (native && !metaLoaded) Text("Loading details…", color = Color.LightGray, fontSize = 14.sp)
                status?.let { Text(it, color = Accent, fontSize = 14.sp) }
                if (isSeries) {
                    if (tvId == null && !native) Text("Add a TMDB key in Settings to browse episodes.", color = Color.LightGray, fontSize = 14.sp)
                    Text("Pick a season, then an episode to start playing.", color = Color.LightGray, fontSize = 13.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(seasonNumbers, key = { it }) { n ->
                            Btn(if (n == season) "● Season $n" else "Season $n", { season = n })
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(shownEpisodes, key = { i, ep -> "$season/${ep.number}/$i" }) { _, ep ->
                            Focusable({
                                if (native) load(item.nativeType, videos.firstOrNull { it.season == season && it.episode == ep.number }?.id, "${item.title} S$season E${ep.number}", "S$season E${ep.number}", autoPlayOn)
                                else load("series", imdb?.let { "$it:$season:${ep.number}" }, "${item.title} S$season E${ep.number}", "S$season E${ep.number}", autoPlayOn)
                            },
                                Modifier.width(220.dp)) { f ->
                                Column(Modifier.background(if (f) Color(0xFF2C2C2E) else Color(0xAA1C1C1E))) {
                                    if (ep.still != null) AsyncImage(ep.still, null, Modifier.fillMaxWidth().height(124.dp), contentScale = ContentScale.Crop)
                                    else Spacer(Modifier.height(124.dp))
                                    Text("${ep.number}. ${ep.title}", color = Color.White, fontSize = 14.sp, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(8.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (loading && list == null) Box(Modifier.fillMaxSize(), Alignment.Center) { GlassLoading() }
        // Stream picker: a frosted-glass panel floating over the details, not a full-screen list
        if (list != null) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), Alignment.Center) {
                GlassPanel(Modifier.width(780.dp).height(500.dp)) {
                    StreamPicker(
                        title = pickerTitle, streams = list, onPick = { s, shown -> play(s, shown) },
                        modifier = Modifier.fillMaxSize(), onRefresh = { streams = null; chooseStream() }
                    )
                }
            }
        }
    }
}
