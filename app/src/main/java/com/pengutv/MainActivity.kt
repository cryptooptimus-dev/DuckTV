package com.pengutv

import android.app.Activity
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.focusProperties
import kotlinx.coroutines.delay
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

sealed interface Screen {
    object Home : Screen
    object Movies : Screen
    object Series : Screen
    object Live : Screen
    object Search : Screen
    object Settings : Screen
    object Info : Screen
    object Setup : Screen
    object Coffee : Screen
    object M3u : Screen
    object Sources : Screen
    object Watchlist : Screen
    object Profiles : Screen
    data class More(val name: String, val providerId: Int, val kind: String, val back: Screen) : Screen
    data class Detail(val item: Item, val back: Screen, val resume: Progress? = null) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }

    /**
     * Known Compose bug: pressing a D-pad key while a list is changing (rows finishing loading, items removed)
     * makes focus search touch a node that was just detached and throws
     * "LayoutCoordinate operations are only valid when isAttached is true". Drop that one key press
     * instead of crashing the app; every other exception still propagates.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        try {
            super.dispatchKeyEvent(event)
        } catch (e: IllegalStateException) {
            if (e.message?.contains("isAttached") == true) true else throw e
        }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx).also { Theme.load(it) } }   // saved colour theme and AMOLED mode
    var screen by remember {
        mutableStateOf<Screen>(
            when {
                prefs.addonUrl.isBlank() && prefs.tmdbKey.isBlank() -> Screen.Setup
                prefs.askProfile && prefs.profiles.size > 1 -> Screen.Profiles   // "Who's watching?" at startup (optional)
                else -> Screen.Home
            }
        )
    }
    var version by remember { mutableIntStateOf(0) } // bump to reload after setup changes
    val saved = key(version) { androidx.compose.runtime.saveable.rememberSaveableStateHolder() }
    // Only keep the most recently opened provider grid while visiting its details.
    val catalog = remember(version) { mutableStateOf(CatalogWindow()) }
    val searches = remember(version) { SearchMemory() }
    var tick by remember { mutableIntStateOf(0) }    // bump to refresh the clock format
    var update by remember { mutableStateOf<UpdateInfo?>(null) }   // a newer version is available
    LaunchedEffect(Unit) { if (!BuildConfig.APPLICATION_ID.endsWith(".preview")) { delay(4000); update = Updater.check() } }

    BackHandler(enabled = screen != Screen.Home) {
        val s = screen
        screen = when (s) {
            is Screen.Detail -> s.back
            is Screen.More -> s.back
            Screen.M3u -> Screen.Live
            Screen.Profiles, Screen.Sources -> Screen.Settings   // sub-pages of Settings go back to Settings
            Screen.Setup -> if (prefs.addonUrl.isBlank() && prefs.tmdbKey.isBlank()) Screen.Home else Screen.Settings
            else -> Screen.Home
        }
    }
    val open: (Item) -> Unit = { screen = Screen.Detail(it, screen) }
    val resume: (Progress) -> Unit = { p -> screen = Screen.Detail(p.item, screen, p) }
    // "More" card at the end of a platform row: nativeType is "providerId:kind"
    val openMore: (Item) -> Unit = { m ->
        val parts = m.nativeType.split(":")
        val pid = parts.getOrNull(0)?.toIntOrNull()
        if (pid != null) {
            val kind = parts.getOrElse(1) { "movie" }
            saved.removeState("more/$pid/$kind")
            catalog.value = CatalogWindow()
            screen = Screen.More(m.title, pid, kind, screen)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, onPrimary = OnAccent, background = Bg, surface = Bg)) {
        Surface(color = Bg, modifier = Modifier.fillMaxSize()) {
          Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().then(if (update != null) Modifier.focusProperties { canFocus = false } else Modifier)) {
            when (val s = screen) {
                Screen.Setup -> SetupScreen(prefs) { version++; screen = Screen.Home }
                Screen.Profiles -> ProfilesScreen(prefs) { version++; tick++; screen = Screen.Home }
                is Screen.Detail -> DetailScreen(s.item, remember(s.item) { Repository(prefs) }, s.resume, prefs.autoPlay)
                else -> {
                    val route = when (s) {
                        is Screen.More -> "more/${s.providerId}/${s.kind}"
                        Screen.Home, Screen.Movies, Screen.Series -> "${s.javaClass.name}/${prefs.languages.joinToString()}"
                        else -> s.javaClass.name
                    }
                    saved.SaveableStateProvider(route) {
                    RouteContent(route) { focus ->
                    Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().padding(start = 72.dp)) {
                        when (s) {
                            Screen.Home -> key(version) { HomeScreen(prefs, null, open, resume, openMore, { screen = Screen.Search }) }
                            Screen.Movies -> HomeScreen(prefs, "movie", open, resume, openMore, { screen = Screen.Search })
                            is Screen.More -> MoreScreen(catalog.value, prefs, s.name, s.providerId, s.kind, open)
                            Screen.Series -> HomeScreen(prefs, "series", open, resume, openMore, { screen = Screen.Search })
                            Screen.Watchlist -> WatchlistScreen(open)
                            Screen.Live -> LiveScreen(
                                prefs,
                                onPlay = { ch ->
                                    if (ch.streamUrl != null) {
                                        // free-playlist channel: we already know the stream URL
                                        PlayerActivity.launch(
                                            ctx,
                                            Stream(url = ch.streamUrl, behaviorHints = Hints(ProxyHeaders(ch.headers))),
                                            live = true,
                                            title = ch.title
                                        )
                                    } else {
                                        // channel from an addon (CNCVerse etc.): look up its streams on the detail screen
                                        open(ch)
                                    }
                                },
                                onAddM3u = { screen = Screen.M3u }
                            )
                            Screen.M3u -> M3uScreen(prefs) { screen = Screen.Live }
                            Screen.Search -> SearchScreen(prefs, searches, open)
                            Screen.Coffee -> CoffeeScreen()
                            Screen.Settings, Screen.Info -> SettingsHub(
                                prefs, onChanged = { tick++ },
                                onOpenSetup = { screen = Screen.Setup },
                                onOpenSources = { screen = Screen.Sources },
                                onOpenProfiles = { screen = Screen.Profiles },
                                onExit = { (ctx as? Activity)?.finishAffinity() },
                                onUpdate = { update = it }
                            )
                            Screen.Sources -> SourcesScreen(prefs) { screen = Screen.Settings }
                            else -> {}
                        }
                    }
                    NavRail(current = s, onNav = { screen = it }, focus = focus, modifier = Modifier.align(Alignment.CenterStart))
                    }
                    }
                    }
                }
            }
            }
            // new version found: card over the app, the screen behind it can't take the remote
            update?.let { UpdateDialog(it) { update = null } }
        }
    }
}
}
