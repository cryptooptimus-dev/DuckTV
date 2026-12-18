package com.pengutv

import android.app.Application
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Records the last crash to a file so it can be shown on the Info screen (a TV has no easy way to read logcat). */
object CrashLog {
    private fun file(ctx: android.content.Context) = File(ctx.filesDir, "last_crash.txt")

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val maxMb = Runtime.getRuntime().maxMemory() / 1_048_576
                val usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1_048_576
                file(app).writeText("$stamp  thread=${t.name}  heap=${usedMb}/${maxMb}MB\n" + e.stackTraceToString().take(4000))
            } catch (ignored: Throwable) { /* never crash the crash handler */ }
            previous?.uncaughtException(t, e)
        }
    }

    fun last(ctx: android.content.Context): String? = try { file(ctx).takeIf { it.exists() }?.readText() } catch (e: Exception) { null }
    fun clear(ctx: android.content.Context) { try { file(ctx).delete() } catch (ignored: Exception) { } }
}

/** One shared image loader tuned for low-RAM TV boxes: smaller bitmaps, disk cache, short fade-in. */
class PenguApp : Application(), coil.ImageLoaderFactory {
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .crossfade(false)
        .allowRgb565(true)
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(if ((getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).isLowRamDevice) 0.09 else 0.15).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(150L * 1024 * 1024).build() }
        .build()

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
