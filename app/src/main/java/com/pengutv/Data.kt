package com.pengutv

import android.content.Context
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// ---------- Stremio addon protocol models ----------
@Serializable data class Manifest(val id: String = "", val name: String = "", val catalogs: List<CatalogDef> = emptyList())
@Serializable data class CatalogDef(
    val type: String, val id: String, val name: String? = null,
    val extra: List<ExtraDef> = emptyList(), val extraRequired: List<String> = emptyList()
)
@Serializable data class ExtraDef(val name: String, val isRequired: Boolean = false, val options: List<String> = emptyList())
@Serializable data class CatalogResponse(val metas: List<Meta> = emptyList())
@Serializable data class MetaResponse(val meta: Meta? = null)
@Serializable data class Meta(
    val id: String, val type: String = "movie", val name: String = "",
    val poster: String? = null, val background: String? = null, val description: String? = null,
    val releaseInfo: String? = null, val imdbRating: String? = null,
    val videos: List<Video> = emptyList()
)
/** Episode entry of a series meta (Stremio "videos"). */
@Serializable data class Video(
    val id: String, val title: String? = null, val name: String? = null,
    val season: Int? = null, val episode: Int? = null, val thumbnail: String? = null
)
@Serializable data class StreamResponse(val streams: List<Stream> = emptyList())
@Serializable data class Stream(
    val name: String? = null, val title: String? = null, val description: String? = null,
    val url: String? = null, val infoHash: String? = null,
    val subtitles: List<Sub> = emptyList(), val behaviorHints: Hints? = null,
    /** Which addon returned this link (set by us, shown as a filter chip in the stream picker). */
    val src: String? = null
)
@Serializable data class Sub(val url: String, val lang: String? = null)
@Serializable data class Hints(val proxyHeaders: ProxyHeaders? = null)
@Serializable data class ProxyHeaders(val request: Map<String, String>? = null)

// ---------- TMDB models ----------
@Serializable data class TmdbList(val total_pages: Int = 1, val results: List<TmdbItem> = emptyList())
@Serializable data class TmdbItem(
    val id: Int, val title: String? = null, val name: String? = null, val overview: String? = null,
    val poster_path: String? = null, val backdrop_path: String? = null,
    val release_date: String? = null, val first_air_date: String? = null,
    val vote_average: Double? = null, val media_type: String? = null, val original_language: String? = null
)
@Serializable data class TmdbProviders(val results: List<TmdbProvider> = emptyList())
@Serializable data class TmdbProvider(val provider_id: Int, val provider_name: String = "", val logo_path: String? = null)
@Serializable data class TmdbExt(val imdb_id: String? = null)
@Serializable data class TmdbShow(val number_of_seasons: Int = 1)
@Serializable data class TmdbSeason(val episodes: List<TmdbEp> = emptyList())
@Serializable data class TmdbEp(val episode_number: Int, val name: String? = null, val overview: String? = null, val still_path: String? = null)
@Serializable data class TmdbFind(val tv_results: List<TmdbItem> = emptyList())

// ---------- UI models ----------
/** type is "movie" or "series" (Stremio naming). id = IMDb id when known. */
@Serializable
data class Item(
    val id: String?, val tmdbId: Int?, val type: String, val title: String,
    val poster: String?, val backdrop: String?, val overview: String?, val year: String?, val rating: String?,
    /** Set for live channels from M3U playlists: play this URL directly. */
    val streamUrl: String? = null, val headers: Map<String, String> = emptyMap(),
    /** Set when the id is an addon-native one (e.g. "cnc:..."): the addon base URL that must answer meta/streams. */
    val source: String? = null, val nativeType: String = "movie",
    /** Original language (TMDB code, e.g. "te", "hi"), when known. Used to put Telugu first, then Hindi. */
    val lang: String? = null
)
data class Row(val title: String, val items: List<Item>)

/** Stable sort: Telugu titles first, then Hindi, Tamil, Malayalam, Kannada, then everything else. */
fun List<Item>.langSorted(): List<Item> = sortedBy {
    when (it.lang) { "te" -> 0; "hi" -> 1; "ta" -> 2; "ml" -> 3; "kn" -> 4; else -> 5 }
}
data class Episode(val number: Int, val title: String, val overview: String?, val still: String?)

// ---------- Networking ----------
private val metadataGate = Semaphore(5)

object Net {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = true }

    /**
     * maxBytes guards memory: some addon catalogs are several MB (e.g. thousands of live channels).
     * Oversized answers throw instead of being parsed, which a low-RAM TV may not survive.
     */
    suspend fun get(url: String, readTimeoutSec: Long = 30, maxBytes: Long = 8L * 1024 * 1024): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", "DuckTV/1.0").build()
        val c = client.newBuilder().readTimeout(readTimeoutSec, TimeUnit.SECONDS).callTimeout(readTimeoutSec + 15, TimeUnit.SECONDS).build()
        val call = c.newCall(req)
        kotlinx.coroutines.suspendCancellableCoroutine<String> { pending ->
            pending.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                    pending.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    pending.resumeWith(runCatching {
                        response.use { r ->
                            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
                            val src = r.body?.source() ?: return@use ""
                            if (src.request(maxBytes + 1)) throw java.io.IOException("Response too large")
                            src.readUtf8()
                        }
                    })
                }
            })
        }
    }
}

private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")


const val DEFAULT_ADDON2 =
    "https://hd.plavio.site/%7B%22source_4KHDHub%22%3A%22on%22%2C%22source_Cinezo%22%3A%22on%22%2C%22source_HDHub4u%22%3A%22on%22%2C%22source_KmMovies%22%3A%22on%22%2C%22source_MovieBox%22%3A%22on%22%2C%22source_MoviesDrive%22%3A%22on%22%2C%22source_MoviesHunt%22%3A%22on%22%2C%22source_MultiMovies%22%3A%22on%22%2C%22source_NetMirror%22%3A%22on%22%2C%22source_PixalDrain%22%3A%22on%22%2C%22source_SpaceDom%22%3A%22on%22%2C%22source_StreamPlay%22%3A%22on%22%2C%22source_VegaMovies%22%3A%22on%22%2C%22source_VidFast%22%3A%22on%22%2C%22source_Vidrock%22%3A%22on%22%2C%22multi%22%3A%22on%22%2C%22en%22%3A%22on%22%7D/manifest.json"

// ---------- Settings ----------
/** tone picks the avatar shade (all within the grey / white / yellow palette). */
data class Profile(val id: String, val name: String, val tone: Int)
const val PROFILE_TONES = 6

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("pengutv", Context.MODE_PRIVATE)
    var addonUrl: String
        get() = sp.getString("addon", null) ?: BuildConfig.DEFAULT_ADDON_URL
        set(v) = sp.edit().putString("addon", v.trim()).apply()
    var tmdbKey: String
        get() = sp.getString("tmdb", null) ?: BuildConfig.DEFAULT_TMDB_KEY
        set(v) = sp.edit().putString("tmdb", v.trim()).apply()
    /**
     * Extra addon manifest URLs (managed on the Sources screen). First run: PlavioHD plus any
     * URLs preloaded at build time via the EXTRA_ADDON_URLS secret.
     */
    var extraAddons: List<String>
        get() {
            val s = sp.getString("extra", null)
            val stored: List<String> =
                if (s != null) s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                else {
                    val old2 = sp.getString("addon2", null) ?: DEFAULT_ADDON2 // migrate the earlier single second-addon setting
                    val built = BuildConfig.DEFAULT_EXTRA_ADDONS.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                    (listOf(old2) + built).filter { it.isNotBlank() }.distinct()
                }
            // Once, after updating to this version: add any addon URLs preloaded at build time through the
            // EXTRA_ADDON_URLS secret (e.g. your CNCVerse link). Removing one later sticks. Personal addon
            // links are never written into the source code.
            if (sp.getInt("extra_ver", 0) < 2) {
                val built = BuildConfig.DEFAULT_EXTRA_ADDONS.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
                val merged = stored + built.filter { b -> stored.none { normalizeAddonUrl(it) == normalizeAddonUrl(b) } }
                sp.edit().putString("extra", merged.joinToString("\n")).putInt("extra_ver", 2).apply()
                return merged
            }
            return stored
        }
        set(v) = sp.edit().putString("extra", v.joinToString("\n")).apply()
    // ---- profiles (optional): each has its own history, Continue Watching and Watchlist ----
    /** Profiles as "id|name|tone" lines. Always at least the default profile. */
    var profiles: List<Profile>
        get() {
            val l = (sp.getString("profiles", "") ?: "").split('\n').mapNotNull { line ->
                val p = line.split('|')
                if (p.size >= 3) Profile(p[0], p[1], p[2].toIntOrNull() ?: 0) else null
            }
            return l.ifEmpty { listOf(Profile("p0", "Me", 0)) }
        }
        set(v) = sp.edit().putString("profiles", v.joinToString("\n") { "${it.id}|${it.name.replace('|', ' ').replace('\n', ' ')}|${it.tone}" }).apply()
    var activeProfile: String
        get() = (sp.getString("activeProfile", "p0") ?: "p0").takeIf { id -> profiles.any { it.id == id } } ?: "p0"
        set(v) = sp.edit().putString("activeProfile", v).apply()
    /** Show the "Who's watching?" screen when the app starts (only if there is more than one profile). */
    var askProfile: Boolean
        get() = sp.getBoolean("askProfile", false)
        set(v) = sp.edit().putBoolean("askProfile", v).apply()
    val activeName: String get() = profiles.firstOrNull { it.id == activeProfile }?.name ?: "Me"
    fun addProfile(name: String): Profile {
        val list = profiles
        val p = Profile("p${System.currentTimeMillis()}", name.trim().ifBlank { "Profile ${list.size + 1}" }.take(16), list.size % PROFILE_TONES)
        profiles = list + p
        return p
    }
    fun removeProfile(id: String) {
        if (id == "p0") return // the first profile can be renamed but not deleted
        profiles = profiles.filter { it.id != id }
        sp.edit().remove("history_$id").apply()
        if (activeProfile == id) activeProfile = "p0"
    }
    fun renameProfile(id: String, name: String) {
        profiles = profiles.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }.take(16)) else it }
    }

    /** Recently opened TMDB titles ("kind|tmdbId|title"), newest first, per profile. Drives "Because you watched". */
    private val historyKey: String get() = if (activeProfile == "p0") "history" else "history_$activeProfile"
    var history: List<String>
        get() = (sp.getString(historyKey, "") ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit().putString(historyKey, v.take(8).joinToString("\n")).apply()
    fun addHistory(kind: String, tmdbId: Int, title: String) {
        val entry = "$kind|$tmdbId|${title.replace('\n', ' ').replace('|', ' ')}"
        history = (listOf(entry) + history.filter { !it.startsWith("$kind|$tmdbId|") })
    }
    /** Custom M3U playlist URLs for Live TV. */
    var m3uUrls: List<String>
        get() = (sp.getString("m3u", "") ?: "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("m3u", v.joinToString("\n")).apply()
    /** Content languages (TMDB codes) shown on Home, Movies and Series. Telugu and Hindi unless changed. */
    var languages: List<String>
        get() = (sp.getString("langs", null) ?: DEFAULT_LANGS).split(',')
            .filter { c -> LANGUAGES.any { it.second == c } }.ifEmpty { DEFAULT_LANGS.split(',') }
        set(v) = sp.edit().putString("langs", v.joinToString(",")).apply()
    /** Only list links that are 1080p or better (live TV is exempt). */
    var onlyHd: Boolean
        get() = sp.getBoolean("onlyhd", true)
        set(v) = sp.edit().putBoolean("onlyhd", v).apply()
    var clock24: Boolean
        get() = sp.getBoolean("clock24", false)
        set(v) = sp.edit().putBoolean("clock24", v).apply()
    /** Appearance: accent colour index (see THEMES) and pure-black backgrounds. */
    var themeIdx: Int
        get() = sp.getInt("themeIdx", 0)
        set(v) = sp.edit().putInt("themeIdx", v).apply()
    var amoled: Boolean
        get() = sp.getBoolean("amoled", false)
        set(v) = sp.edit().putBoolean("amoled", v).apply()
    /** Start playing as soon as a title is opened (the stream picker stays one button away). */
    var autoPlay: Boolean
        get() = sp.getBoolean("autoplay", true)
        set(v) = sp.edit().putBoolean("autoplay", v).apply()
    /** "auto" = ExoPlayer, then VLC, then the next link | "exo" | "vlc" | "external" (another app, e.g. VLC/MX Player) */
    var playerMode: String
        get() = sp.getString("player", "auto") ?: "auto"
        set(v) = sp.edit().putString("player", v).apply()
    /** Preferred audio language: te, hi, ta, ml, kn or en. Telugu by default. */
    var audioLang: String
        get() = sp.getString("audio", "te") ?: "te"
        set(v) = sp.edit().putString("audio", v).apply()
    /** Keep 4K remuxes at the back of the list: they stutter or crash weaker TV boxes. */
    var cap1080: Boolean
        get() = sp.getBoolean("cap1080", true)
        set(v) = sp.edit().putBoolean("cap1080", v).apply()
}

// ---------- Addon client (Stremio protocol) ----------
class AddonClient(rawUrl: String) {
    val base = normalizeAddonUrl(rawUrl)

    /** Short source label (the host name), shown in front of each stream in the picker. */
    val label: String = base.substringAfter("://").substringBefore('/')

    suspend fun manifest(): Manifest = Net.json.decodeFromString(Net.get("$base/manifest.json"))

    /** genre: optional Stremio "genre" extra, e.g. "Telugu-Language Movies". */
    suspend fun catalog(c: CatalogDef, genre: String? = null, search: String? = null): List<Item> {
        val extra = when {
            genre != null -> "/genre=${enc(genre).replace("+", "%20")}"
            search != null -> "/search=${enc(search).replace("+", "%20")}"
            else -> ""
        }
        // 1.5 MB cap: huge live catalogs (thousands of channels) are fetched via search/genre instead
        val r: CatalogResponse = Net.json.decodeFromString(Net.get("$base/catalog/${c.type}/${c.id}$extra.json", 30, 1_500_000))
        return r.metas.map { it.toItem(c.type) }
    }

    /** Full meta (description, episodes) for an addon-native id such as "cnc:...". */
    suspend fun meta(type: String, id: String): Meta? {
        val r: MetaResponse = Net.json.decodeFromString(Net.get("$base/meta/$type/${enc(id).replace("%3A", ":")}.json"))
        return r.meta
    }

    /** id: movie -> "tt123"; episode -> "tt123:season:episode" */
    suspend fun streams(type: String, id: String): List<Stream> {
        val r: StreamResponse = Net.json.decodeFromString(Net.get("$base/stream/$type/${enc(id).replace("%3A", ":")}.json", 90))
        return r.streams
    }

    /** catalogType: the type of the catalog this meta came from ("other" for CNCVerse OTT catalogs). */
    private fun Meta.toItem(catalogType: String) = Item(
        id = id, tmdbId = null,
        type = when (type) { "series" -> "series"; "tv" -> "tv"; "movie" -> "movie"; else -> "other" },
        title = name.replace("⠀", "").trim(),
        poster = poster, backdrop = background ?: poster, overview = description,
        year = releaseInfo, rating = imdbRating,
        // IMDb ids ("tt...") work on every addon; anything else only on the addon that produced it.
        source = if (id.startsWith("tt")) null else base,
        nativeType = if (type == "series" || type == "movie" || type == "tv") type else catalogType
    )
}

/** Accepts stremio:// links, trailing /manifest.json, stray spaces. */
fun normalizeAddonUrl(raw: String): String = raw.trim()
    .replaceFirst("stremio://", "https://")
    .removeSuffix("/manifest.json").trimEnd('/')

// ---------- TMDB client ----------
class TmdbClient(private val key: String) {
    private val base = "https://api.themoviedb.org/3"
    private val gate = metadataGate

    private suspend fun call(path: String, params: Map<String, String> = emptyMap()): String {
        val sb = StringBuilder("$base$path?api_key=${enc(key)}&language=en-US")
        params.forEach { (k, v) -> sb.append('&').append(k).append('=').append(enc(v)) }
        return gate.withPermit { Net.get(sb.toString()) }   // at most 5 TMDB calls at once: the home screen asks for a lot
    }

    suspend fun discover(kind: String, lang: String? = null, origin: String? = null): List<Item> {
        val p = mutableMapOf("sort_by" to "popularity.desc", "include_adult" to "false")
        lang?.let { p["with_original_language"] = it }
        origin?.let { p["with_origin_country"] = it }
        val r: TmdbList = Net.json.decodeFromString(call("/discover/$kind", p))
        return r.results.map { it.toItem(kind) }
    }

    /** Generic discover with any TMDB parameters (watch providers, date ranges, rating filters...). */
    suspend fun discoverWith(kind: String, extra: Map<String, String>): List<Item> {
        val p = mutableMapOf("sort_by" to "popularity.desc", "include_adult" to "false")
        p.putAll(extra)
        val r: TmdbList = Net.json.decodeFromString(call("/discover/$kind", p))
        return r.results.map { it.toItem(kind) }
    }

    /** "Because you watched": TMDB's own recommendations for one title. */
    suspend fun recommendations(kind: String, id: Int): List<Item> {
        val r: TmdbList = Net.json.decodeFromString(call("/$kind/$id/recommendations"))
        return r.results.map { it.toItem(kind) }
    }

    suspend fun search(q: String, page: Int = 1): SearchPage = withContext(Dispatchers.Default) {
        val r: TmdbList = Net.json.decodeFromString(call("/search/multi", mapOf("query" to q, "page" to page.toString())))
        val titles = r.results.filter { it.media_type == "movie" || it.media_type == "tv" }
            .map { it.toItem(it.media_type!!) }
        SearchPage(titles, page, page < minOf(r.total_pages, 500))
    }

    /** Logos of the streaming apps available in India: provider id to image URL. */
    suspend fun providerLogos(): Map<Int, String> {
        val r: TmdbProviders = Net.json.decodeFromString(call("/watch/providers/movie", mapOf("watch_region" to "IN")))
        return r.results.filter { it.logo_path != null }.associate { it.provider_id to "https://image.tmdb.org/t/p/w92${it.logo_path}" }
    }

    suspend fun imdbId(kind: String, id: Int): String? =
        Net.json.decodeFromString<TmdbExt>(call("/$kind/$id/external_ids")).imdb_id?.takeIf { it.isNotBlank() }

    suspend fun findTv(imdb: String): Int? =
        Net.json.decodeFromString<TmdbFind>(call("/find/$imdb", mapOf("external_source" to "imdb_id")))
            .tv_results.firstOrNull()?.id

    suspend fun seasonCount(tvId: Int): Int =
        Net.json.decodeFromString<TmdbShow>(call("/tv/$tvId")).number_of_seasons

    suspend fun episodes(tvId: Int, season: Int): List<Episode> =
        Net.json.decodeFromString<TmdbSeason>(call("/tv/$tvId/season/$season")).episodes.map {
            Episode(it.episode_number, it.name ?: "Episode ${it.episode_number}", it.overview,
                it.still_path?.let { p -> "https://image.tmdb.org/t/p/w300$p" })
        }

    private fun TmdbItem.toItem(kind: String) = Item(
        id = null, tmdbId = id, type = if (kind == "tv") "series" else "movie",
        title = title ?: name ?: "", poster = poster_path?.let { "https://image.tmdb.org/t/p/w342$it" },
        backdrop = backdrop_path?.let { "https://image.tmdb.org/t/p/w1280$it" },
        overview = overview, year = (release_date ?: first_air_date)?.take(4),
        rating = vote_average?.takeIf { it > 0 }?.let { "%.1f".format(it) },
        lang = original_language
    )
}

// ---------- Repository ----------
/** Content languages the user can pick (name to TMDB code). Telugu and Hindi are the defaults. */
val LANGUAGES = listOf("Telugu" to "te", "Hindi" to "hi", "Tamil" to "ta", "Malayalam" to "ml", "Kannada" to "kn", "English" to "en")
const val DEFAULT_LANGS = "te,hi"

/** A streaming app shown as an icon on top of Home. langs = the languages it is worth showing for. */
class Ott(val name: String, val id: Int, val langs: Set<String>)

private val EVERY_LANG = setOf("te", "hi", "ta", "ml", "kn", "en")

/** Indian OTT platforms (TMDB watch-provider ids, region IN), in the order they appear. */
val OTT_PROVIDERS = listOf(
    Ott("Aha", 532, setOf("te", "ta")),
    Ott("JioHotstar", 2336, EVERY_LANG),
    Ott("Netflix", 8, EVERY_LANG),
    Ott("ZEE5", 232, EVERY_LANG),
    Ott("Prime Video", 119, EVERY_LANG),
    Ott("Sony LIV", 237, setOf("hi", "te", "ta", "ml")),
    Ott("Sun NXT", 309, setOf("ta", "te", "ml", "kn")),
    Ott("ManoramaMAX", 482, setOf("ml"))
)

/** The app icons that make sense for the languages chosen in Settings. */
fun providersFor(langs: Collection<String>): List<Ott> = OTT_PROVIDERS.filter { p -> langs.any { it in p.langs } }

/** In-memory cache so Back from Details doesn't re-fetch every row. Cleared when settings change. */
data class SearchPage(val titles: List<Item>, val page: Int, val hasNext: Boolean)

object HomeCache {
    /** Home rows per "app|kind|languages" selection. */
    val byKey = object : LinkedHashMap<String, List<Row>>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Row>>) = size > 8
    }
    var logos: Map<Int, String>? = null
    /** Selected provider ID per screen (-1 = For You), kept when you go into a title and come back. */
    val sel = HashMap<String, Int>()
    var live: List<Row>? = null
    var liveAddon: List<Row>? = null
}

class Repository(private val prefs: Prefs) {
    /** All configured stream addons (PenguPlay + the second source). Streams are merged from all of them. */
    val addons: List<AddonClient> =
        (listOf(prefs.addonUrl) + prefs.extraAddons).filter { it.isNotBlank() }.distinctBy { normalizeAddonUrl(it) }.map { AddonClient(it) }

    fun addonByBase(base: String?): AddonClient? = addons.firstOrNull { it.base == base }
    /** Primary addon, used for catalogs and the connection test. */
    val addon: AddonClient? = addons.firstOrNull()
    val tmdb: TmdbClient? = prefs.tmdbKey.takeIf { it.isNotBlank() }?.let { TmdbClient(it) }

    private suspend fun <T> safe(f: suspend () -> T): T? =
        try { f() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }

    /** The languages chosen in Settings, Telugu first, then Hindi, Tamil, Malayalam, Kannada, English. */
    fun langPriority(): List<String> = LANGUAGES.map { it.second }.filter { it in prefs.languages }

    /** Automatic app icons: TMDB's own logo for every platform (one small request, cached). */
    suspend fun providerLogos(): Map<Int, String> {
        HomeCache.logos?.let { return it }
        val t = tmdb ?: return emptyMap()
        val m = safe { t.providerLogos() } ?: return emptyMap()
        HomeCache.logos = m
        return m
    }

    private fun ott(id: Int) = mapOf(
        "with_watch_providers" to id.toString(), "watch_region" to "IN", "with_watch_monetization_types" to "flatrate"
    )

    /**
     * One list that mixes the chosen languages (Telugu, Hindi, ... taking turns), no duplicates, capped at [cap].
     * Only the chosen languages are ever requested.
     */
    private suspend fun langMerged(t: TmdbClient, kind: String, extra: Map<String, String>, cap: Int = 30): List<Item> = coroutineScope {
        val lists = langPriority().map { code ->
            async { safe { t.discoverWith(kind, extra + ("with_original_language" to code)) } ?: emptyList() }
        }.awaitAll()
        val seen = HashSet<Int>()
        val out = ArrayList<Item>()
        var i = 0
        while (out.size < cap && lists.any { i < it.size }) {
            for (l in lists) {
                val item = l.getOrNull(i) ?: continue
                val id = item.tmdbId ?: continue
                if (seen.add(id)) out.add(item)
            }
            i++
        }
        out.take(cap)
    }

    /** One page of a platform's catalog for the "More" screen. lang = null means "any language made in India". */
    suspend fun morePage(providerId: Int, kind: String, page: Int): List<Item> = coroutineScope {
        val t = tmdb ?: return@coroutineScope emptyList<Item>()
        val tv = kind == "tv"
        val dateKey = if (tv) "first_air_date" else "primary_release_date"
        val extra = ott(providerId) + mapOf(
            "page" to page.toString(), "vote_count.gte" to "1",
            "sort_by" to "$dateKey.desc", "$dateKey.lte" to dateOffset(0)
        )
        // chosen languages only, fetched together, then merged newest first
        langPriority().map { code -> async { safe { t.discoverWith(kind, extra + ("with_original_language" to code)) } ?: emptyList() } }
            .awaitAll().flatten().sortedByDescending { it.year ?: "" }
    }

    private fun moreItem(name: String, providerId: Int, kind: String) = Item(
        id = null, tmdbId = null, type = "more", title = name, poster = null, backdrop = null,
        overview = null, year = null, rating = null, nativeType = "$providerId:$kind"
    )

    /**
     * The rows for one selection on Home: at most four, all in the chosen languages.
     * provider = null is "For You" (picks from your history, new releases, popular, top rated);
     * otherwise it is that streaming app's own movies and series. kind: null (both), "movie" or "series".
     */
    suspend fun homeRows(provider: Ott?, kind: String?): List<Row> = coroutineScope {
        val t = tmdb ?: return@coroutineScope emptyList<Row>()
        val langs = langPriority().toSet()
        val since = dateOffset(-120)
        val today = dateOffset(0)
        val kinds = when (kind) { "movie" -> listOf("movie"); "series" -> listOf("tv"); else -> listOf("movie", "tv") }
        fun nm(k: String) = if (k == "tv") "Series" else "Movies"
        val dated = mapOf("vote_count.gte" to "1")

        val cand = ArrayList<suspend () -> Row?>()
        if (provider == null) {
            // "Because you watched ...", from the last title you opened of this kind (kept to your languages)
            prefs.history.firstOrNull { h -> h.substringBefore('|') in kinds }?.let { h ->
                val p = h.split('|')
                val id = p.getOrNull(1)?.toIntOrNull()
                if (p.size >= 3 && id != null) cand += {
                    val r = safe { t.recommendations(p[0], id) }?.filter { it.lang in langs }.orEmpty()
                    if (r.isEmpty()) null else Row("Because you watched ${p[2]}", r)
                }
            }
            for (k in kinds) cand += {
                Row("New · ${nm(k)}", langMerged(t, k, dated + if (k == "tv") mapOf("first_air_date.gte" to since, "first_air_date.lte" to today)
                    else mapOf("primary_release_date.gte" to since, "primary_release_date.lte" to today)))
            }
            for (k in kinds) cand += { Row("Popular · ${nm(k)}", langMerged(t, k, dated)) }
            for (k in kinds) cand += {
                Row("Top rated · ${nm(k)}", langMerged(t, k, mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to if (k == "tv") "100" else "200")))
            }
        } else {
            // newest release first (already released only), with a More card at the end
            for (k in kinds) cand += {
                val key = if (k == "tv") "first_air_date" else "primary_release_date"
                Row("Latest on ${provider.name} · ${nm(k)}", langMerged(t, k, ott(provider.id) + dated + mapOf("sort_by" to "$key.desc", "$key.lte" to today)).let {
                    if (it.isEmpty()) it else it + moreItem(provider.name, provider.id, k)
                })
            }
            for (k in kinds) cand += { Row("Popular on ${provider.name} · ${nm(k)}", langMerged(t, k, ott(provider.id) + dated)) }
            for (k in kinds) cand += { Row("Top rated on ${provider.name} · ${nm(k)}", langMerged(t, k, ott(provider.id) + mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "20"))) }
        }
        // Fetch up to four candidates at a time; only ask for more when some of them came back empty.
        val out = ArrayList<Row>()
        var at = 0
        while (out.size < 4 && at < cand.size) {
            val batch = cand.subList(at, minOf(cand.size, at + (4 - out.size)))
            at += batch.size
            out += batch.map { f -> async { safe { f() } } }.awaitAll().filterNotNull().filter { r -> r.items.any { it.type != "more" } }
        }
        out.take(4)
    }

    /**
     * Live TV rows from the addons' own "tv" catalogs (CNCVerse: JIO TV, SUN NXT, live sports events, EasyPlay).
     * Huge catalogs (thousands of channels) are fetched through language searches, never in full.
     */
    suspend fun liveAddonRows(): List<Row> = coroutineScope {
        val jobs = ArrayList<Deferred<List<Row>>>()
        // chosen language first, then the rest
        val langOrder = LANGUAGES.filter { it.second != "en" }.sortedByDescending { it.second in prefs.languages }
        for (a in addons) {
            val m = safe { a.manifest() } ?: continue
            for (c in m.catalogs) {
                if (c.type != "tv" || c.extra.any { it.isRequired } || c.extraRequired.isNotEmpty()) continue
                val title = (c.name ?: c.id).replace(Regex("""\s*\((tv|other|movie|series)\)\s*$""", RegexOption.IGNORE_CASE), "")
                    .replace("⚡", "").replace("📺", "").trim()
                val canSearch = c.extra.any { it.name == "search" }
                val genres = c.extra.firstOrNull { it.name == "genre" }?.options.orEmpty()
                jobs += async {
                    val rows: List<Row> = when {
                        canSearch && c.id.contains("JIOTV", ignoreCase = true) ->
                            langOrder.map { (lname, _) -> async { safe { Row("$title · $lname", a.catalog(c, search = lname).take(100)) } } }
                                .awaitAll().filterNotNull()
                        genres.any { it.equals("India", ignoreCase = true) } ->
                            listOfNotNull(safe { Row("$title · India", a.catalog(c, genre = "India").take(100)) })
                        else -> listOfNotNull(safe { Row(title, a.catalog(c).take(100)) })
                    }
                    rows.filter { it.items.isNotEmpty() }
                }
            }
        }
        jobs.awaitAll().flatten()
    }

    /** Remember that you opened this title (feeds "Because you watched ..." on Home). */
    fun recordView(item: Item) {
        val id = item.tmdbId ?: return
        if (item.type == "tv") return
        prefs.addHistory(if (item.type == "series") "tv" else "movie", id, item.title)
    }

    suspend fun resolveImdb(item: Item): String? {
        item.id?.let { return it }
        val t = tmdb ?: return null
        return safe { t.imdbId(if (item.type == "series") "tv" else "movie", item.tmdbId!!) }
    }

    suspend fun tmdbTvId(item: Item, imdb: String?): Int? =
        item.tmdbId ?: imdb?.let { id -> tmdb?.let { safe { it.findTv(id) } } }

    /** The addon scrapes sources in the background: early tries can be empty or slow, so retry a few times. */
    suspend fun streams(type: String, id: String, only: String? = null): List<Stream> = coroutineScope {
        // addon-native ids ("cnc:...") only make sense on the addon that produced them
        val targets = if (only != null) addons.filter { it.base == only } else addons
        if (targets.isEmpty()) return@coroutineScope emptyList<Stream>()
        for (attempt in 0 until 3) {
            // Ask every configured addon in parallel and merge the results, tagging each stream with its source.
            val all = targets.map { a ->
                async {
                    try {
                        val nm = addonNames[a.base] ?: (try { a.manifest().name } catch (e: Exception) { a.label })
                            .also { addonNames[a.base] = it }
                        a.streams(type, id).filter { !it.url.isNullOrBlank() }
                            .map { it.copy(name = "$nm · ${it.name ?: ""}", src = nm) }
                    } catch (e: java.io.IOException) { emptyList<Stream>() }
                }
            }.awaitAll().flatten()
            if (all.isNotEmpty()) {
                // live: keep the addon's own order ("recommended" first); movies/series: 1080p and up only, best first
                if (type == "tv") return@coroutineScope all.take(60)
                val shown = if (prefs.onlyHd) all.filter { isHd(it) } else all
                return@coroutineScope shown.sortedByDescending { rank(it) }.take(120)
            }
            if (attempt < 2) kotlinx.coroutines.delay(6000)
        }
        emptyList<Stream>()
    }

    /** True when the link says it is 1080p or better (Full HD, 1440p, 4K / 2160p, UHD). */
    private fun isHd(s: Stream): Boolean {
        val t = "${s.name ?: ""} ${s.title ?: ""} ${s.description ?: ""}".lowercase()
        return "1080" in t || "1440" in t || "2160" in t || "4k" in t || "uhd" in t || "fhd" in t
    }

    /** Best-first ordering: 1080p, then 4K, then 720p; your language gets a boost; cam rips sink. */
    private fun rank(s: Stream): Int {
        val t = "${s.name ?: ""} ${s.title ?: ""} ${s.description ?: ""}".lowercase()
        var r = when {
            "1080" in t -> 50
            "2160" in t || "4k" in t -> 45
            "720" in t -> 30
            "480" in t -> 10
            else -> 20
        }
        // Audio language: your preferred one (Telugu by default) beats any quality difference
        val want = AUDIO_LANGS.firstOrNull { it.second == prefs.audioLang }?.first?.lowercase() ?: "telugu"
        if (want in t) r += 40
        else if (AUDIO_LANGS.any { it.first.lowercase() in t }) r += 5
        if (prefs.cap1080 && ("2160" in t || "4k" in t)) r -= 30
        if ("camrip" in t || "hdcam" in t || "telesync" in t || " cam " in t) r -= 40
        return r
    }
}

/** Addon base URL -> its display name (from the manifest), remembered for the session. */
private val addonNames = java.util.concurrent.ConcurrentHashMap<String, String>()

/** Audio languages you can prefer: name to ISO 639-1 code. */
val AUDIO_LANGS = listOf(
    "Telugu" to "te", "Hindi" to "hi", "Tamil" to "ta", "Malayalam" to "ml", "Kannada" to "kn", "English" to "en"
)

private fun dateOffset(days: Int): String {
    val c = java.util.Calendar.getInstance()
    c.add(java.util.Calendar.DAY_OF_YEAR, days)
    return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(c.time)
}
