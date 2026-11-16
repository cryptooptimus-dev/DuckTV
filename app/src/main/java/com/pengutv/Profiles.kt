package com.pengutv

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Avatar shades: black / grey / white / yellow only, like the rest of the app. Returns (background, letter). */
fun avatarColors(tone: Int): Pair<Color, Color> = when (tone % PROFILE_TONES) {
    0 -> Accent to OnAccent
    1 -> Color.White to Color.Black
    2 -> Color(0xFF8E8E93) to Color.Black
    3 -> Color(0xFF48484A) to Color.White
    4 -> Color(0xFFD1D1D6) to Color.Black
    else -> Color(0xFF2C2C2E) to Accent
}

@Composable
fun Avatar(p: Profile, size: Dp, modifier: Modifier = Modifier) {
    val (bg, fg) = avatarColors(p.tone)
    Box(modifier.size(size).background(bg, CircleShape), Alignment.Center) {
        Text(p.name.take(1).uppercase(), color = fg, fontSize = (size.value * 0.46f).sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * "Who's watching?" Profiles are optional: every profile keeps its own Continue Watching, Library and
 * "Because you watched" picks. Addons and settings are shared.
 */
@Composable
fun ProfilesScreen(prefs: Prefs, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var profiles by remember { mutableStateOf(prefs.profiles) }
    var active by remember { mutableStateOf(prefs.activeProfile) }
    var manage by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(prefs.askProfile) }

    fun refresh() { profiles = prefs.profiles; active = prefs.activeProfile }
    fun choose(id: String) {
        prefs.activeProfile = id
        HomeCache.byKey.clear()   // the "Because you watched" rows belong to the profile
        onDone()
    }
    fun create(name: String) {
        if (name.isBlank()) return
        prefs.addProfile(name)
        newName = ""
        refresh()
    }

    LayoutRow(Modifier.fillMaxSize().padding(48.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("Who's watching?", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text("Each profile keeps its own Continue Watching, Library and recommendations. Profiles are optional.",
                color = Color.LightGray, fontSize = 14.sp)

            LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.fillMaxWidth()) {
                items(profiles) { p ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.pengutv.AvatarButton(p, p.id == active) { choose(p.id) }
                        Text(p.name, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                        if (manage && p.id != "p0") {
                            Btn("✕ Remove", {
                                Library.get(ctx).deleteProfileData(p.id)
                                prefs.removeProfile(p.id)
                                HomeCache.byKey.clear()
                                refresh()
                            })
                        }
                    }
                }
            }

            LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val focus = androidx.compose.ui.platform.LocalFocusManager.current
                OutlinedTextField(
                    newName, { newName = it }, label = { Text("New profile name") }, singleLine = true,
                    modifier = Modifier.width(260.dp).dpadEscape(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    // "Done" on the on-screen keyboard saves the profile and hands the cursor back to the remote
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { create(newName); focus.clearFocus() })
                )
                Btn("＋ Add profile", { create(newName) }, Modifier.align(Alignment.CenterVertically))
            }
            LayoutRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(if (manage) "Done managing" else "Manage profiles", { manage = !manage })
                Btn(if (ask) "Ask at startup: ON" else "Ask at startup: OFF", {
                    ask = !ask; prefs.askProfile = ask
                })
            }
        }
        QrPanel(
            fields = listOf("name" to "New profile name"),
            title = "Add a profile from your phone",
            onReceived = { m -> m["name"]?.let { create(it) } },
            modifier = Modifier.width(240.dp)
        )
    }
}

/** A round, focusable avatar; the active profile gets a yellow ring. */
@Composable
fun AvatarButton(p: Profile, isActive: Boolean, onClick: () -> Unit) {
    Focusable(onClick, shape = CircleShape) {
        Avatar(p, 110.dp, Modifier.border(if (isActive) 4.dp else 0.dp, Accent, CircleShape))
    }
}
