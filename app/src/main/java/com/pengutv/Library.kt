package com.pengutv

import android.content.Context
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One title (or episode) you started watching. key = title key, plus "|S1 E2" for episodes. */
@Serializable
data class Progress(
    val key: String, val item: Item, val streamType: String, val streamId: String,
    val label: String = "", val positionMs: Long = 0, val durationMs: Long = 0, val updatedAt: Long = 0
)

/** Stable identity of a title across screens. */
fun itemKey(item: Item): String =
    item.id ?: item.tmdbId?.let { "tmdb:${item.type}:$it" } ?: item.title

/** Continue-watching progress and the watchlist, stored on the device. */
class Library private constructor(ctx: Context) {
    private val sp = ctx.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val app = ctx.getSharedPreferences("pengutv", Context.MODE_PRIVATE)

    /** Every profile keeps its own Continue Watching and Watchlist. The first profile ("p0") uses the original keys. */
    private fun pid(): String = app.getString("activeProfile", "p0") ?: "p0"
    private fun key(base: String): String = if (pid() == "p0") base else "${base}_${pid()}"

    /** Forget everything stored for a deleted profile. */
    fun deleteProfileData(profileId: String) {
        sp.edit().remove("continue_$profileId").remove("watchlist_$profileId").apply()
    }

    private val progSer = ListSerializer(Progress.serializer())
    private val itemSer = ListSerializer(Item.serializer())

    private fun readProgress(): List<Progress> =
        try { Net.json.decodeFromString(progSer, sp.getString(key("continue"), "[]") ?: "[]") } catch (e: Exception) { emptyList() }
    private fun writeProgress(l: List<Progress>) {
        sp.edit().putString(key("continue"), Net.json.encodeToString(progSer, l.take(40))).apply()
    }
    private fun readWatch(): List<Item> =
        try { Net.json.decodeFromString(itemSer, sp.getString(key("watchlist"), "[]") ?: "[]") } catch (e: Exception) { emptyList() }
    private fun writeWatch(l: List<Item>) {
        sp.edit().putString(key("watchlist"), Net.json.encodeToString(itemSer, l)).apply()
    }

    // ---- continue watching ----
    /** Titles with real progress (over 30 s), most recent first, one entry per title. */
    fun continueList(): List<Progress> =
        readProgress().filter { it.positionMs > 30_000 }.sortedByDescending { it.updatedAt }.distinctBy { itemKey(it.item) }

    fun progress(key: String): Progress? = readProgress().firstOrNull { it.key == key }

    /** Most recently played entry of a title (any episode), even if it has barely started. */
    fun latestFor(titleKey: String): Progress? =
        readProgress().filter { itemKey(it.item) == titleKey }.maxByOrNull { it.updatedAt }

    /** Label of the last episode you finished ("S1 E3"), so auto-play can pick the next one. */
    fun lastDone(titleKey: String): String? = sp.getString(key("done_$titleKey"), null)

    fun hasProgress(titleKey: String): Boolean = readProgress().any { itemKey(it.item) == titleKey && it.positionMs > 30_000 }

    /** Called when playback starts: registers/refreshes the entry but keeps any saved position. */
    fun upsertProgress(p: Progress) {
        val l = readProgress().toMutableList()
        val i = l.indexOfFirst { it.key == p.key }
        val now = System.currentTimeMillis()
        if (i >= 0) l[i] = p.copy(positionMs = l[i].positionMs, durationMs = l[i].durationMs, updatedAt = now)
        else l.add(p.copy(updatedAt = now))
        writeProgress(l)
    }

    /** Called when playback stops. Finished titles (over 93%) drop out of Continue Watching. */
    fun updatePosition(key: String, pos: Long, dur: Long) {
        val l = readProgress().toMutableList()
        val i = l.indexOfFirst { it.key == key }
        if (i < 0) return
        if (dur > 0 && pos > dur * 0.93) {
            val done = l.removeAt(i)
            if (done.label.isNotEmpty()) sp.edit().putString(key("done_${itemKey(done.item)}"), done.label).apply()
        }
        else l[i] = l[i].copy(positionMs = pos, durationMs = dur, updatedAt = System.currentTimeMillis())
        writeProgress(l)
    }

    fun removeTitleProgress(titleKey: String) = writeProgress(readProgress().filter { itemKey(it.item) != titleKey })
    fun clearProgress() = writeProgress(emptyList())

    // ---- watchlist ----
    fun watchlist(): List<Item> = readWatch()
    fun inWatchlist(item: Item): Boolean = readWatch().any { itemKey(it) == itemKey(item) }
    fun addWatch(item: Item) = writeWatch(listOf(item) + readWatch().filter { itemKey(it) != itemKey(item) })
    fun removeWatch(item: Item) = writeWatch(readWatch().filter { itemKey(it) != itemKey(item) })

    companion object {
        @Volatile private var inst: Library? = null
        fun get(ctx: Context): Library =
            inst ?: synchronized(this) { inst ?: Library(ctx.applicationContext).also { inst = it } }
    }
}

// ---------------- Continue Watching card ----------------
@Composable
fun ContinueCard(p: Progress, modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: () -> Unit, onFocus: () -> Unit) {
    Focusable(onClick, modifier.size(width = 230.dp, height = 130.dp), onFocus, onLongClick = onLongClick) {
        Box(Modifier.fillMaxSize().background(Color(0xFF1C1C1E))) {
            (p.item.backdrop ?: p.item.poster)?.let {
                AsyncImage(it, p.item.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD000000)))))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 10.dp)) {
                Text(p.item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = if (p.durationMs > 0) ((p.durationMs - p.positionMs) / 60_000).toInt().coerceAtLeast(1) else 0
                Text(
                    listOfNotNull(p.label.takeIf { it.isNotBlank() }, if (left > 0) "$left min left" else null).joinToString(" · "),
                    color = Color.LightGray, fontSize = 11.sp, maxLines = 1
                )
            }
            // progress bar
            val frac = if (p.durationMs > 0) (p.positionMs.toFloat() / p.durationMs).coerceIn(0f, 1f) else 0.1f
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF)))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(frac).height(4.dp).background(Accent))
        }
    }
}

// ---------------- Watchlist tab ----------------
@Composable
fun WatchlistScreen(onOpen: (Item) -> Unit) {
    val ctx = LocalContext.current
    val lib = remember { Library.get(ctx) }
    var items by remember { mutableStateOf(lib.watchlist()) }
    var edit by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LayoutRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Library", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterVertically))
            if (items.isNotEmpty()) Btn(if (edit) "Done" else "Edit", { edit = !edit })
        }
        if (edit) Text("Edit mode: press OK on a title to remove it from your Library.", color = Accent, fontSize = 14.sp)
        if (items.isEmpty()) {
            Centered("Your Library is empty. Open any title and choose \"Add to Library\".")
        } else {
            LazyVerticalGrid(
                GridCells.Adaptive(140.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                gridItems(items, key = { itemKey(it) }) { item ->
                    Box {
                        PosterCard(item, modifier = Modifier.tvTarget(itemKey(item), item == items.firstOrNull()), onClick = {
                            if (edit) { lib.removeWatch(item); items = lib.watchlist(); if (items.isEmpty()) edit = false }
                            else onOpen(item)
                        })
                        if (edit) {
                            Text("✕", color = Color.Black, fontSize = 14.sp,
                                modifier = Modifier.align(Alignment.TopEnd).background(Accent).padding(horizontal = 7.dp, vertical = 2.dp))
                        }
                    }
                }
            }
        }
    }
}
