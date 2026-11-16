package com.pengutv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Manage stream addons by hand: add any Stremio-style manifest URL (typed or sent from your phone by QR),
 * check it is reachable before saving, and remove ones you don't want.
 */
@Composable
fun SourcesScreen(prefs: Prefs, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var extras by remember { mutableStateOf(prefs.extraAddons) }
    var input by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }

    fun changed() {
        extras = prefs.extraAddons
        HomeCache.byKey.clear(); HomeCache.liveAddon = null
    }

    /** Fetch the manifest first so a typo can't silently break streams. */
    fun add(raw: String) {
        val url = normalizeAddonUrl(raw)
        if (!url.startsWith("http")) { msg = "That doesn't look like an addon link (needs http/https or stremio://)."; return }
        if ((listOf(prefs.addonUrl) + prefs.extraAddons).any { normalizeAddonUrl(it) == url }) { msg = "Already added."; return }
        msg = "Checking addon…"
        scope.launch {
            try {
                val m = AddonClient(url).manifest()
                prefs.extraAddons = prefs.extraAddons + url
                changed()
                msg = "Added ✔  ${m.name.ifBlank { url.substringAfter("://").substringBefore('/') }}"
            } catch (e: Exception) {
                msg = "Couldn't read that addon: ${e.message}"
            }
        }
    }

    LayoutRow(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Sources", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "All sources are searched together when you open a title, and results are merged and ranked. " +
                    "Add any Stremio addon manifest URL, by typing it or scanning the QR code with your phone.",
                color = Color.LightGray, fontSize = 14.sp
            )

            Text("Primary (change it in Settings → Setup)", color = Color.Gray, fontSize = 13.sp)
            Text(prefs.addonUrl.takeIf { it.isNotBlank() }?.let { AddonClient(it).label } ?: "not set", color = Color.White, fontSize = 15.sp)

            Text("Extra sources", color = Color.Gray, fontSize = 13.sp)
            if (extras.isEmpty()) Text("none", color = Color.White, fontSize = 15.sp)
            extras.forEach { u ->
                Btn("✕ Remove  ${AddonClient(u).label}", {
                    prefs.extraAddons = prefs.extraAddons - u
                    changed()
                    msg = "Removed."
                })
            }

            OutlinedTextField(
                input, { input = it }, label = { Text("Addon manifest URL") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
            Btn("Add source", { add(input); input = "" })
            if (msg.isNotEmpty()) Text(msg, color = Color.White, fontSize = 14.sp)
            Btn("Done", onDone)
        }
        QrPanel(
            fields = listOf("addon" to "Addon manifest URL"),
            title = "Add a source from your phone",
            onReceived = { m -> m["addon"]?.let { add(it) } },
            modifier = Modifier.width(260.dp)
        )
    }
}
