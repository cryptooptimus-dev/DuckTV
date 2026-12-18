package com.pengutv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private class SettingsCat(val title: String, val subtitle: String, val icon: ImageVector)

private val CATS = listOf(
    SettingsCat("Profiles", "Separate watch history and library for each person", Icons.Rounded.Person),
    SettingsCat("Appearance", "Choose your color theme", Icons.Rounded.Brush),
    SettingsCat("Playback", "Player, audio language and quality", Icons.Rounded.PlayCircle),
    SettingsCat("Content", "Language and clock", Icons.Rounded.Language),
    SettingsCat("Sources", "Accounts, addons and live channels", Icons.Rounded.Extension),
    SettingsCat("Data", "Watch history", Icons.Rounded.DeleteSweep),
    SettingsCat("About", "Version, addons and crash report", Icons.Rounded.Info),
    SettingsCat("Exit", "Close the app", Icons.Rounded.ExitToApp)
)

/**
 * Everything that used to be spread over Settings, Info, Profile and Exit, in one place:
 * categories on the left, the options of the highlighted category on the right.
 */
@Composable
fun SettingsHub(
    prefs: Prefs, onChanged: () -> Unit, onOpenSetup: () -> Unit, onOpenSources: () -> Unit,
    onOpenProfiles: () -> Unit, onExit: () -> Unit, onUpdate: (UpdateInfo) -> Unit = {}
) {
    var cat by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxSize().padding(20.dp)) {
        LayoutRow(
            Modifier.fillMaxSize().background(Panel, shape).border(1.dp, PanelEdge, shape).padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Column(Modifier.width(250.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CATS.forEachIndexed { i, c ->
                    Focusable({ if (i == CATS.lastIndex) onExit() else cat = i }, Modifier.fillMaxWidth().tvTarget("category/$i", i == cat), shape = RoundedCornerShape(50)) { f ->
                        LayoutRow(
                            Modifier.fillMaxWidth().background(if (f) Pill else if (cat == i) Color(0xFF22252B) else PanelDeep)
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(c.icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            Text(c.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1)
                            Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
            val scroll = androidx.compose.runtime.key(cat) { rememberScrollState() }
            Column(Modifier.weight(1f).fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(CATS[cat].title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(CATS[cat].subtitle, color = TextDim, fontSize = 14.sp)
                when (cat) {
                    0 -> ProfilesPane(prefs, onOpenProfiles)
                    1 -> AppearancePane(prefs)
                    2 -> PlaybackPane(prefs)
                    3 -> ContentPane(prefs, onChanged)
                    4 -> SourcesPane(prefs, onChanged, onOpenSetup, onOpenSources)
                    5 -> DataPane()
                    6 -> AboutPane(prefs, onUpdate)
                    else -> SettingRow("Exit app", "Close and return to the TV home screen", onExit) { Chevron() }
                }
            }
        }
    }
}

// ---------------- building blocks ----------------
@Composable
private fun Chevron() = Icon(Icons.Rounded.ChevronRight, null, tint = TextDim, modifier = Modifier.size(22.dp))

@Composable
private fun SwitchPill(on: Boolean) {
    Box(Modifier.width(46.dp).size(width = 46.dp, height = 26.dp).background(if (on) Accent else Color(0xFF3C4048), CircleShape)) {
        Box(
            Modifier.padding(3.dp).size(20.dp).align(if (on) Alignment.CenterEnd else Alignment.CenterStart)
                .background(if (on) OnAccent else Color(0xFFD5D8DE), CircleShape)
        )
    }
}

@Composable
private fun SettingRow(title: String, subtitle: String?, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Focusable(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) { f ->
        LayoutRow(
            Modifier.fillMaxWidth().background(if (f) Color(0xFF22252B) else PanelDeep).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle != null) Text(subtitle, color = TextDim, fontSize = 13.sp)
            }
            trailing()
        }
    }
}

@Composable
private fun ValueText(v: String) = Text(v, color = TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(260.dp), textAlign = TextAlign.End)

// ---------------- panes ----------------
@Composable
private fun ProfilesPane(prefs: Prefs, onOpenProfiles: () -> Unit) {
    var ask by remember { mutableStateOf(prefs.askProfile) }
    SettingRow("Current profile", "Press to switch, add or remove profiles", onOpenProfiles) { ValueText(prefs.activeName) }
    SettingRow("Ask who's watching at startup", "Shown when there is more than one profile", { ask = !ask; prefs.askProfile = ask }) { SwitchPill(ask) }
}

@Composable
private fun AppearancePane(prefs: Prefs) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().background(PanelDeep.copy(alpha = 0.6f), shape).border(1.dp, PanelEdge, shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Color Theme", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text("Pick the accent color used across the app", color = TextDim, fontSize = 13.sp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(THEMES) { i, t ->
                Focusable({ Theme.idx = i; prefs.themeIdx = i }, shape = RoundedCornerShape(18.dp)) { f ->
                    Column(
                        Modifier.width(104.dp).background(if (f) Color(0xFF22252B) else PanelDeep).padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(Modifier.size(46.dp).background(t.accent, CircleShape), Alignment.Center) {
                            if (Theme.idx == i) Icon(Icons.Rounded.Check, null, tint = Color(0xFF111215), modifier = Modifier.size(24.dp))
                        }
                        Text(t.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
    SettingRow("AMOLED Mode", "Use pure black for app backgrounds", { Theme.amoled = !Theme.amoled; prefs.amoled = Theme.amoled }) { SwitchPill(Theme.amoled) }
}

@Composable
private fun PlaybackPane(prefs: Prefs) {
    var autoPlay by remember { mutableStateOf(prefs.autoPlay) }
    var player by remember { mutableStateOf(prefs.playerMode) }
    var audio by remember { mutableStateOf(prefs.audioLang) }
    var cap by remember { mutableStateOf(prefs.cap1080) }
    var hd by remember { mutableStateOf(prefs.onlyHd) }
    val modes = listOf(
        "auto" to "Auto (ExoPlayer, then VLC)", "exo" to "ExoPlayer only", "vlc" to "VLC only", "external" to "External app"
    )
    SettingRow("Auto-play when a title is opened", "Series always wait for you to pick an episode", { autoPlay = !autoPlay; prefs.autoPlay = autoPlay }) { SwitchPill(autoPlay) }
    SettingRow("Player", "Dead links are always skipped automatically", {
        val i = modes.indexOfFirst { it.first == player }
        player = modes[(i + 1) % modes.size].first; prefs.playerMode = player
    }) { ValueText(modes.firstOrNull { it.first == player }?.second ?: player) }
    SettingRow("Audio language", "Preferred track when a file has several", {
        val i = AUDIO_LANGS.indexOfFirst { it.second == audio }
        audio = AUDIO_LANGS[(i + 1) % AUDIO_LANGS.size].second; prefs.audioLang = audio
    }) { ValueText(AUDIO_LANGS.firstOrNull { it.second == audio }?.first ?: audio) }
    SettingRow("1080p first", "Put 4K links last for steadier playback", { cap = !cap; prefs.cap1080 = cap }) { SwitchPill(cap) }
    SettingRow("Only 1080p and above", "Hide 720p and lower links in the source list", { hd = !hd; prefs.onlyHd = hd }) { SwitchPill(hd) }
}

@Composable
private fun ContentPane(prefs: Prefs, onChanged: () -> Unit) {
    var langs by remember { mutableStateOf(prefs.languages) }
    var clock24 by remember { mutableStateOf(prefs.clock24) }
    Text("Languages for Home, Movies and Series (pick one or several)", color = TextDim, fontSize = 13.sp)
    LANGUAGES.forEach { (name, code) ->
        val on = code in langs
        SettingRow(name, null, {
            val next = if (on) langs - code else langs + code
            if (next.isNotEmpty()) {   // at least one language stays selected
                langs = LANGUAGES.map { it.second }.filter { it in next }
                prefs.languages = langs
                HomeCache.byKey.clear(); HomeCache.sel.clear()
                HomeCache.live = null; HomeCache.liveAddon = null
                onChanged()
            }
        }) { SwitchPill(on) }
    }
    SettingRow("24-hour clock", null, { clock24 = !clock24; prefs.clock24 = clock24; onChanged() }) { SwitchPill(clock24) }
}
@Composable
private fun SourcesPane(prefs: Prefs, onChanged: () -> Unit, onOpenSetup: () -> Unit, onOpenSources: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var netResult by remember { mutableStateOf("") }
    SettingRow("PenguPlay URL and TMDB key", "Set up with a QR code from your phone", onOpenSetup) { Chevron() }
    SettingRow("Stream sources", "Add or remove addons", onOpenSources) { Chevron() }
    SettingRow("Test addon connections", "Checks every addon and shows how fast it answers", {
        netResult = "Testing…"
        scope.launch {
            val list = Repository(prefs).addons
            if (list.isEmpty()) {
                netResult = "No addon URL set."
            } else {
                val lines = ArrayList<String>()
                for (a in list) {
                    lines += try {
                        val t0 = System.nanoTime()
                        val m = a.manifest()
                        "OK: ${m.name} in ${(System.nanoTime() - t0) / 1_000_000} ms"
                    } catch (e: Exception) { "Failed: ${a.label}: ${e.message}" }
                }
                netResult = lines.joinToString("\n")
            }
        }
    }) { Chevron() }
    if (netResult.isNotEmpty()) Text(netResult, color = Color.White, fontSize = 14.sp)
    SettingRow("Re-test live channels", "Reloads Live TV and checks every channel again", {
        LiveLoader.clearCache(ctx); HomeCache.live = null; HomeCache.liveAddon = null
        onChanged()
    }) { Chevron() }
    Text("Device address: ${localIp() ?: "not connected"}", color = TextDim, fontSize = 13.sp)
}

@Composable
private fun DataPane() {
    val ctx = LocalContext.current
    var cleared by remember { mutableStateOf(false) }
    SettingRow(
        if (cleared) "Watch history cleared" else "Clear all watch history",
        "Empties Continue Watching. Your Library stays.", {
            ctx.getSharedPreferences("resume", Context.MODE_PRIVATE).edit().clear().apply()
            Library.get(ctx).clearProgress()
            HomeCache.byKey.clear(); HomeCache.live = null; HomeCache.liveAddon = null
            cleared = true
        }
    ) { if (cleared) Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(22.dp)) else Chevron() }
}

@Composable
private fun AboutPane(prefs: Prefs, onUpdate: (UpdateInfo) -> Unit) {
    val ctx = LocalContext.current
    var addonInfo by remember { mutableStateOf("Loading…") }
    LaunchedEffect(Unit) {
        val list = Repository(prefs).addons
        addonInfo = if (list.isEmpty()) "Not configured" else {
            val lines = ArrayList<String>()
            for (a in list) lines += try { a.manifest().name } catch (e: Exception) { "${a.label}: unreachable" }
            lines.joinToString("\n")
        }
    }
    val scope = rememberCoroutineScope()
    var upd by remember { mutableStateOf<String?>(null) }
    if (!BuildConfig.APPLICATION_ID.endsWith(".preview")) SettingRow("Check for updates", upd ?: "You have version ${BuildConfig.VERSION_NAME}. New versions install over this one.", {
        upd = "Checking…"
        scope.launch {
            val u = Updater.check()
            upd = if (u == null) "You have the latest version." else "Version ${u.versionName} is available"
            if (u != null) onUpdate(u)
        }
    }) { Chevron() }
    var crash by remember { mutableStateOf(CrashLog.last(ctx)) }
    crash?.let { c ->
        Text("The app crashed last time. Details:", color = Accent, fontSize = 13.sp)
        Text(c.take(900), color = TextDim, fontSize = 11.sp)
        Btn("Clear crash report", { CrashLog.clear(ctx); crash = null })
    }
    listOf(
        "Version" to BuildConfig.VERSION_NAME,
        "Addons" to addonInfo,
        "TMDB metadata" to if (prefs.tmdbKey.isBlank()) "No key set" else "Key set",
        "Device address" to (localIp() ?: "not connected")
    ).forEach { (k, v) ->
        Text(k, color = TextDim, fontSize = 13.sp)
        Text(v, color = Color.White, fontSize = 16.sp)
    }
    Text("Play only content you are licensed to access.", color = TextDim, fontSize = 12.sp)
}
