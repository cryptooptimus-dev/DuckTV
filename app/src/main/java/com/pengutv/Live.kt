package com.pengutv

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class Channel(
    val name: String, val url: String, val logo: String? = null, val group: String = "Other",
    val lang: String = "", val h: Int = 0, val headers: Map<String, String> = emptyMap()
)

/** Minimal M3U / M3U8 playlist parser (EXTINF attributes + EXTVLCOPT headers). */
object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")
    private val resTag = Regex("""\((\d{3,4})p\)""")
    private val junk = Regex("""\s*\(\d{3,4}p\)|\s*\[[^\]]*]""")

    fun parse(text: String, lang: String): List<Channel> {
        val out = ArrayList<Channel>()
        var attrs: Map<String, String>? = null
        var name = ""
        var declared = 0
        var hdr = HashMap<String, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF")) {
                attrs = attr.findAll(line).associate { it.groupValues[1] to it.groupValues[2] }
                val rawName = line.substringAfterLast(',').trim()
                declared = resTag.find(rawName)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                name = rawName.replace(junk, "").trim()
                hdr = HashMap()
            } else if (line.startsWith("#EXTVLCOPT:")) {
                val kv = line.removePrefix("#EXTVLCOPT:")
                val v = kv.substringAfter('=', "")
                when (kv.substringBefore('=').lowercase()) {
                    "http-referrer", "http-referer" -> hdr["Referer"] = v
                    "http-user-agent" -> hdr["User-Agent"] = v
                    "http-origin" -> hdr["Origin"] = v
                }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                val a = attrs
                if (a != null) {
                    out += Channel(
                        name = name.ifBlank { "Channel" }, url = line,
                        logo = a["tvg-logo"]?.takeIf { it.isNotBlank() },
                        group = a["group-title"]?.takeIf { it.isNotBlank() } ?: "Other",
                        lang = lang, h = declared, headers = hdr
                    )
                    attrs = null
                }
            }
        }
        return out
    }
}

/** Loads the free Telugu/Hindi lists (iptv-org) plus any custom M3U URLs, keeps only working streams. */
object LiveLoader {
    private const val UA = "Mozilla/5.0 (Linux; Android 11) DuckTV"
    private const val MIN_HEIGHT = 720
    private const val CACHE_HOURS = 6L
    private val BUILTIN = listOf(
        "Telugu" to "https://iptv-org.github.io/iptv/languages/tel.m3u",
        "Hindi" to "https://iptv-org.github.io/iptv/languages/hin.m3u"
    )
    private val resH = Regex("""RESOLUTION=\d+x(\d+)""")

    // ---- cache (so the TV doesn't re-test hundreds of channels each time) ----
    private fun sig(prefs: Prefs) = prefs.m3uUrls.joinToString("|")
    private fun readCache(ctx: Context, prefs: Prefs): List<Channel>? {
        val sp = ctx.getSharedPreferences("live", Context.MODE_PRIVATE)
        val age = System.currentTimeMillis() - sp.getLong("ts", 0L)
        if (sp.getString("sig", null) != sig(prefs) || age > TimeUnit.HOURS.toMillis(CACHE_HOURS)) return null
        return try { Net.json.decodeFromString(ListSerializer(Channel.serializer()), sp.getString("json", "") ?: "") }
        catch (e: Exception) { null }
    }
    private fun writeCache(ctx: Context, prefs: Prefs, list: List<Channel>) {
        ctx.getSharedPreferences("live", Context.MODE_PRIVATE).edit()
            .putLong("ts", System.currentTimeMillis()).putString("sig", sig(prefs))
            .putString("json", Net.json.encodeToString(ListSerializer(Channel.serializer()), list)).apply()
    }
    fun clearCache(ctx: Context) { ctx.getSharedPreferences("live", Context.MODE_PRIVATE).edit().clear().apply() }

    // ---- stream testing ----
    private fun get(cl: OkHttpClient, url: String, headers: Map<String, String>, range: Boolean = false): Response? = try {
        val rb = Request.Builder().url(url).header("User-Agent", UA)
        headers.forEach { (k, v) -> rb.header(k, v) }
        if (range) rb.header("Range", "bytes=0-2047")
        cl.newCall(rb.build()).execute()
    } catch (e: Exception) { null }

    private class Head(val direct: Boolean, val text: String)

    private fun head(cl: OkHttpClient, url: String, headers: Map<String, String>): Head? =
        get(cl, url, headers)?.use { r ->
            if (!r.isSuccessful) return@use null
            val ct = r.header("Content-Type").orEmpty().lowercase()
            if (ct.startsWith("video/") && !ct.contains("mpegurl")) Head(true, "") else Head(false, r.peekBody(65536).string())
        }

    private fun firstUri(t: String): String? =
        t.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }

    private fun resolve(base: String, ref: String): String =
        try { java.net.URL(java.net.URL(base), ref).toString() } catch (e: Exception) { ref }

    /** null = dead; otherwise best known video height (0 = unknown). Checks playlist AND first media segment. */
    private fun probe(c: Channel, cl: OkHttpClient): Int? = try {
        probeUnsafe(c, cl)
    } catch (e: Exception) {
        null // a timeout or reset on one channel must never abort the whole list
    }

    private fun probeUnsafe(c: Channel, cl: OkHttpClient): Int? {
        val h = head(cl, c.url, c.headers) ?: return null
        if (h.direct) return 0
        if (!h.text.trimStart().startsWith("#EXTM3U")) return null
        val height = resH.findAll(h.text).maxOfOrNull { it.groupValues[1].toInt() } ?: 0
        var mediaText = h.text
        var mediaUrl = c.url
        if (h.text.contains("#EXT-X-STREAM-INF")) {
            val variant = firstUri(h.text)?.let { resolve(c.url, it) } ?: return null
            val vh = head(cl, variant, c.headers) ?: return null
            if (!vh.text.trimStart().startsWith("#EXTM3U")) return null
            mediaText = vh.text; mediaUrl = variant
        }
        if (!mediaText.contains("#EXTINF")) return null
        val seg = firstUri(mediaText)?.let { resolve(mediaUrl, it) } ?: return null
        val ok = get(cl, seg, c.headers, range = true)?.use { r ->
            (r.code == 200 || r.code == 206) && (r.body?.source()?.request(1) == true)
        } ?: false
        return if (ok) height else null
    }

    suspend fun load(ctx: Context, prefs: Prefs, force: Boolean, onProgress: (Int, Int) -> Unit): List<Channel> =
        withContext(Dispatchers.IO) {
            if (!force) readCache(ctx, prefs)?.let { return@withContext it }

            val cands = ArrayList<Pair<Channel, Boolean>>() // channel to "must be >= 720p"
            for ((lang, url) in BUILTIN) {
                try { M3u.parse(Net.get(url), lang).filter { it.h >= MIN_HEIGHT }.forEach { cands += it to true } }
                catch (e: Exception) { /* list unreachable: skip */ }
            }
            for (u in prefs.m3uUrls) {
                try { M3u.parse(Net.get(u), "My playlist").take(400).forEach { cands += it to false } }
                catch (e: Exception) { /* skip */ }
            }
            val unique = cands.distinctBy { it.first.url }
            val total = unique.size
            val done = AtomicInteger(0)
            val cursor = AtomicInteger(0)
            val cl = Net.client.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()

            // Four workers, even if a playlist contains thousands of channels.
            val verified = arrayOfNulls<Channel>(total)
            coroutineScope {
                List(minOf(4, total)) {
                    async {
                        while (true) {
                            coroutineContext.ensureActive()
                            val i = cursor.getAndIncrement()
                            if (i >= total) break
                            val (c, strict) = unique[i]
                            val hgt = probe(c, cl)
                            val count = done.incrementAndGet()
                            if (count % 8 == 0 || count == total) onProgress(count, total)
                            if (hgt != null) {
                                val eff = if (hgt > 0) hgt else c.h
                                if (!strict || eff >= MIN_HEIGHT) verified[i] = c.copy(h = eff)
                            }
                        }
                    }
                }.awaitAll()
            }
            val working = verified.filterNotNull()
            writeCache(ctx, prefs, working)
            working
        }

    private fun Channel.toItem() = Item(
        id = null, tmdbId = null, type = "tv", title = name, poster = logo, backdrop = null,
        overview = null, year = null, rating = h.takeIf { it > 0 }?.let { "${it}p" },
        streamUrl = url, headers = headers
    )

    fun toRows(ch: List<Channel>): List<Row> {
        val rows = ArrayList<Row>()
        ch.groupBy { it.lang }.forEach { (lang, byLang) ->
            byLang.groupBy { it.group }.entries.sortedByDescending { it.value.size }.forEach { (g, list) ->
                rows += Row("$lang · $g", list.sortedBy { it.name.lowercase() }.map { it.toItem() })
            }
        }
        return rows
    }
}

private val CRICKET = Regex(
    "cricket|\\bipl\\b|bcci|\\bicc\\b|willow|star sports|sony ten|sony sports|\\bten [123]\\b|sports ?18|cricbuzz|t sports|ptv sports|dd sports",
    RegexOption.IGNORE_CASE
)

/** Live TV order: a Cricket row first, then Telugu rows, then Hindi rows, then everything else. */
fun orderLive(rows: List<Row>): List<Row> {
    val seen = HashSet<String>()
    val cricket = rows.flatMap { r ->
        val rowIsCricket = CRICKET.containsMatchIn(r.title)
        r.items.filter { rowIsCricket || CRICKET.containsMatchIn(it.title) }
    }.filter { seen.add(it.streamUrl ?: "${it.source}|${it.id}|${it.title}") }
    fun rank(r: Row): Int {
        val t = r.title.lowercase()
        return when { "telugu" in t -> 0; "hindi" in t -> 1; else -> 2 }
    }
    val rest = rows.sortedBy { rank(it) }   // stable: keeps the original order inside each group
    return if (cricket.isEmpty()) rest else listOf(Row("🏏 Cricket", cricket)) + rest
}

// ---------------- Live TV screen ----------------
@Composable
fun LiveScreen(prefs: Prefs, onPlay: (Item) -> Unit, onAddM3u: () -> Unit) {
    val ctx = LocalContext.current
    var rows by remember { mutableStateOf(HomeCache.live ?: emptyList()) }
    var loading by remember { mutableStateOf(HomeCache.live == null) }
    var progress by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    // Channels from your sources (e.g. CNCVerse: JIO TV, SUN NXT, live sports) load fast and show up first
    var addonRows by remember { mutableStateOf(HomeCache.liveAddon ?: emptyList()) }
    var addonLoading by remember { mutableStateOf(HomeCache.liveAddon == null) }
    LaunchedEffect(reload) {
        if (HomeCache.liveAddon == null || reload > 0) {
            addonLoading = true
            val r = try { Repository(prefs).liveAddonRows() } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel } catch (e: Exception) { emptyList() }
            addonRows = r
            HomeCache.liveAddon = r
            addonLoading = false
        }
    }

    LaunchedEffect(reload) {
        if (HomeCache.live == null || reload > 0) {
            loading = true; progress = ""
            val ch = try {
                LiveLoader.load(ctx, prefs, force = reload > 0) { d, t -> progress = "Testing free channels… $d / $t" }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel } catch (e: Exception) { emptyList() }
            rows = LiveLoader.toRows(ch)
            HomeCache.live = rows
            loading = false
        }
    }
    val allRows = remember(addonRows, rows) { orderLive(addonRows + rows) }

    Column(Modifier.fillMaxSize().padding(top = 16.dp)) {
        LayoutRow(Modifier.padding(horizontal = 32.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Live TV", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterVertically).padding(end = 16.dp))
            Btn("Refresh", { if (!loading && !addonLoading) reload++ }, Modifier.tvTarget("refresh", true))
            Btn("Add M3U playlist (QR)", onAddM3u)
        }
        Text("Cricket first, then Telugu, then Hindi (free channels are 720p+ and tested). Press OK to play; dead links are skipped automatically.",
            color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(start = 32.dp, bottom = 8.dp))
        when {
            (loading || addonLoading) && allRows.isEmpty() ->
                Box(Modifier.fillMaxSize(), Alignment.Center) { GlassLoading(progress.ifEmpty { "Loading live channels…" }) }
            allRows.isEmpty() -> Centered("No working channels found right now. Try Refresh later.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxSize()) {
                if (loading && progress.isNotEmpty()) item {
                    Text(progress, color = Accent, fontSize = 13.sp, modifier = Modifier.padding(start = 32.dp))
                }
                items(allRows.size) { index ->
                    val row = allRows[index]
                    Column {
                        Text(row.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 32.dp, bottom = 8.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(row.items.size) { i ->
                                val ch = row.items[i]
                                LiveCard(ch, Modifier.tvTarget("live/$index/$i/${ch.title}")) { onPlay(ch) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Add M3U via QR / typing ----------------
@Composable
fun M3uScreen(prefs: Prefs, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var urls by remember { mutableStateOf(prefs.m3uUrls) }
    var input by remember { mutableStateOf("") }

    fun changed() {
        urls = prefs.m3uUrls
        HomeCache.live = null
        LiveLoader.clearCache(ctx)
    }
    fun add(u: String) {
        if (u.isNotBlank()) { prefs.m3uUrls = (prefs.m3uUrls + u.trim()).distinct(); changed() }
    }

    LayoutRow(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add M3U playlist", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Scan the QR code and send an M3U/M3U8 link from your phone or computer, or type it below. " +
                "Your channels appear under \"My playlist\" in Live TV (only working streams are shown).",
                color = Color.LightGray, fontSize = 14.sp)
            OutlinedTextField(
                input, { input = it }, label = { Text("M3U playlist URL") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().dpadEscape(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add(input); input = "" })
            )
            Btn("Add playlist", { add(input); input = "" })
            Btn("Done: load channels", onDone)
            if (urls.isNotEmpty()) Text("Saved playlists:", color = Color.LightGray, fontSize = 14.sp)
            urls.forEach { u ->
                Btn("✕ Remove  ${u.take(60)}", { prefs.m3uUrls = prefs.m3uUrls - u; changed() })
            }
        }
        QrPanel(
            fields = listOf("m3u" to "M3U playlist URL"),
            title = "Add playlist from your phone",
            onReceived = { m -> m["m3u"]?.let { add(it) }; onDone() },
            modifier = Modifier.width(260.dp)
        )
    }
}
