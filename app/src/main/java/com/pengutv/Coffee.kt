package com.pengutv

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row as LayoutRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** "Buy me a coffee": scan the QR code with a phone (a TV has no real browser), or open the page here if there is one. */
@Composable
fun CoffeeScreen() {
    val ctx = LocalContext.current
    val url = BuildConfig.COFFEE_URL
    var note by remember { mutableStateOf<String?>(null) }
    LayoutRow(
        Modifier.fillMaxSize().padding(48.dp),
        horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Buy me a coffee", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(
                "DuckTV is free and built in spare time. If it makes your evenings better, a coffee keeps the updates coming. Thank you!",
                color = TextDim, fontSize = 16.sp
            )
            Btn("Open in browser", {
                note = try {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); null
                } catch (e: Exception) { "No browser on this TV: scan the code with your phone instead." }
            })
            note?.let { Text(it, color = Accent, fontSize = 14.sp) }
        }
        Column(Modifier.width(280.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(remember(url) { qrBitmap(url, 360).asImageBitmap() }, "QR code", Modifier.size(240.dp))
            Text("Scan with your phone", color = Color.White, fontSize = 15.sp)
            Text(url.removePrefix("https://"), color = TextDim, fontSize = 12.sp)
        }
    }
}
