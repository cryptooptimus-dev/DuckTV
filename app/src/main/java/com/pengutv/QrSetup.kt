package com.pengutv

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import fi.iki.elonen.NanoHTTPD
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Tiny LAN web server: serves a form with the given fields (name to label).
 * A POST with the right key hands the non-empty values to the app.
 */
class QrServer(
    port: Int,
    private val key: String,
    private val fields: List<Pair<String, String>>,
    private val onSave: (Map<String, String>) -> Unit
) : NanoHTTPD(port) {

    override fun serve(session: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        try { session.parseBody(HashMap()) } catch (e: Exception) { /* no body on GET */ }
        val p = session.parms
        if (p["k"] != key) return html(NanoHTTPD.Response.Status.FORBIDDEN, "<h3>Access denied. Scan the QR code on the TV again.</h3>")

        if (session.method == NanoHTTPD.Method.POST) {
            val got = HashMap<String, String>()
            for ((name, _) in fields) {
                val v = p[name]?.trim().orEmpty()
                if (v.isNotEmpty()) got[name] = v
            }
            if (got.isNotEmpty()) {
                onSave(got)
                return html(NanoHTTPD.Response.Status.OK, "<h2>Saved ✔</h2><p>Look at your TV. You can close this page.</p>")
            }
        }
        val inputs = fields.joinToString("\n") { (name, label) ->
            "<label>$label</label><textarea name=\"$name\" rows=\"3\"></textarea>"
        }
        return html(
            NanoHTTPD.Response.Status.OK,
            "<h2>Setup</h2><form method=\"post\" action=\"/\">" +
                "<input type=\"hidden\" name=\"k\" value=\"$key\">$inputs" +
                "<button type=\"submit\">Send to TV</button></form>"
        )
    }

    private fun html(status: NanoHTTPD.Response.IStatus, body: String): NanoHTTPD.Response = NanoHTTPD.newFixedLengthResponse(
        status, "text/html; charset=utf-8",
        "<!doctype html><html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<style>body{font-family:sans-serif;background:#0b0b0f;color:#fff;padding:20px;max-width:560px;margin:auto}" +
            "label{display:block;margin:16px 0 6px;color:#bbb}textarea{width:100%;box-sizing:border-box;padding:12px;font-size:16px;border-radius:8px;border:0}" +
            "button{margin-top:20px;width:100%;padding:14px;font-size:18px;background:#e50914;color:#fff;border:0;border-radius:8px}" +
            "</style></head><body>$body</body></html>"
    )
}

fun localIp(): String? = try {
    NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { it.isSiteLocalAddress }?.hostAddress
} catch (e: Exception) { null }

fun qrBitmap(text: String, size: Int = 480): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
    for (x in 0 until size) for (y in 0 until size) {
        bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bmp
}

@Composable
fun QrPanel(
    fields: List<Pair<String, String>>,
    onReceived: (Map<String, String>) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "Set up from your phone"
) {
    val callback by rememberUpdatedState(onReceived)
    val key = remember { (100000..999999).random().toString() }
    var url by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val main = Handler(Looper.getMainLooper())
        var server: QrServer? = null
        val ip = localIp()
        if (ip == null) {
            err = "TV isn't on a local network (Wi-Fi/Ethernet)."
        } else {
            for (port in 8080..8090) {
                try {
                    val s = QrServer(port, key, fields) { m -> main.post { callback(m) } }
                    s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                    server = s
                    url = "http://$ip:$port/?k=$key"
                    break
                } catch (e: Exception) { /* try next port */ }
            }
            if (server == null) err = "Couldn't start the local setup server."
        }
        onDispose { server?.stop() }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
        val u = url
        if (u != null) {
            Image(remember(u) { qrBitmap(u).asImageBitmap() }, "QR code", Modifier.size(220.dp))
            Text("Scan with your phone camera (same Wi-Fi), fill the form, tap Send.",
                color = Color.LightGray, fontSize = 13.sp, textAlign = TextAlign.Center)
            Text(u, color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center)
        } else {
            Text(err ?: "Starting…", color = Color.LightGray, fontSize = 14.sp)
        }
    }
}
