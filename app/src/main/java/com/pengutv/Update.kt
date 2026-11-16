package com.pengutv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Request
import java.io.File

/** The small version.json published next to every release APK. */
@Serializable
data class UpdateInfo(val versionCode: Int = 0, val versionName: String = "", val apkUrl: String = "", val notes: String = "")

/**
 * In-app updates. The build publishes DuckTV.apk and version.json as a release; the app compares versionCode,
 * downloads the APK and hands it to Android's installer. Every build is signed with the same key, so it installs
 * OVER the current app and keeps all data: nothing has to be uninstalled.
 */
object Updater {
    /** Returns the newer release, or null when you are up to date (or the update address is not set). */
    suspend fun check(): UpdateInfo? {
        val url = BuildConfig.UPDATE_URL
        if (url.isBlank()) return null
        return try {
            val info: UpdateInfo = Net.json.decodeFromString(Net.get(url, 15, 64L * 1024))
            info.takeIf { it.versionCode > BuildConfig.VERSION_CODE && it.apkUrl.isNotBlank() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
    }

    /** Downloads the APK into the cache folder; onProgress gets 0..100. */
    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "DuckTV.apk")
        val req = Request.Builder().url(info.apkUrl).header("User-Agent", "DuckTV/1.0").build()
        val c = Net.client.newBuilder().readTimeout(60, java.util.concurrent.TimeUnit.SECONDS).build()
        c.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val body = r.body ?: throw java.io.IOException("Empty download")
            val total = body.contentLength()
            var done = 0L
            var last = -1
            body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val p = (done * 100 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
        }
        out
    }

    /** Opens Android's installer on the downloaded file. Returns a message when the user still has to allow installs. */
    fun install(ctx: Context, apk: File): String? {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            return try {
                ctx.startActivity(
                    Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                "Allow DuckTV to install apps, go back, then press Update again."
            } catch (e: Exception) {
                "Allow installs from DuckTV in your TV's settings (Apps → Special access → Install unknown apps), then try again."
            }
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return null
    }
}

/** "Update available" card with Update now / Later. Shown over the app; the screen behind it is frozen by the caller. */
@Composable
fun UpdateDialog(info: UpdateInfo, onLater: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); try { first.requestFocus() } catch (e: Exception) { /* not laid out yet */ } }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)), Alignment.Center) {
        GlassPanel(Modifier.width(560.dp)) {
            Column(Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Update available", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("Version ${info.versionName}  (you have ${BuildConfig.VERSION_NAME})", color = TextDim, fontSize = 15.sp)
                if (info.notes.isNotBlank()) Text(info.notes.take(400), color = Color.White, fontSize = 14.sp, maxLines = 6)
                Text(
                    status ?: "It installs over the current app. Your profiles, library and settings are kept.",
                    color = if (status != null) Accent else TextDim, fontSize = 14.sp
                )
                LayoutRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Btn(if (busy) "Please wait…" else "Update now", {
                        if (!busy) {
                            busy = true
                            scope.launch {
                                try {
                                    status = "Downloading… 0%"
                                    val f = Updater.download(ctx, info) { p -> status = "Downloading… $p%" }
                                    status = Updater.install(ctx, f) ?: "Installing… confirm on the screen that appears."
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (e: Exception) { status = "Download failed: ${e.message}" }
                                busy = false
                            }
                        }
                    }, Modifier.focusRequester(first))
                    Btn("Later", onLater)
                }
            }
        }
    }
}
