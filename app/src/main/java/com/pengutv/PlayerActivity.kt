package com.pengutv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.compose.ui.platform.ComposeView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.Locale

/** The list of candidate streams for the title being played, handed over from the details screen. */
object PlayQueue {
    var streams: List<Stream> = emptyList()
    var live: Boolean = false
    var key: String? = null
    var title: String = ""
}

/**
 * Plays the first working link of a ranked list.
 *
 * Failure handling (all automatic): if a link errors out or shows no picture within a timeout,
 * the same link is retried with the other engine (ExoPlayer <-> VLC) when mode is "auto",
 * and then playback moves on to the next link, until one works or the list is exhausted.
 *
 * Controls: a Compose overlay (play/pause, subtitles, audio, change source, source details) sits on top of
 * whichever engine is running, so ExoPlayer and VLC look and behave the same.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var prefs: Prefs
    private lateinit var queue: List<Stream>
    private var live = false
    private var key: String? = null

    private var idx = 0
    private var engineStep = 0
    private lateinit var engines: List<String>
    private var attemptId = 0
    private var started = false
    private var resumeAt = 0L
    private var finishing = false

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: FrameLayout
    private lateinit var exoView: PlayerView
    private lateinit var vlcLayout: VLCVideoLayout
    private lateinit var statusView: TextView
    private lateinit var composeView: ComposeView

    private var exo: ExoPlayer? = null
    private var vlcLib: LibVLC? = null
    private var vlcPlayer: MediaPlayer? = null

    private val ui = PlayerUiState()
    private val currentEngine: String get() = engines.getOrElse(engineStep) { "exo" }
    private val engineName: String get() = if (currentEngine == "exo") "ExoPlayer" else "VLC"

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Prefs(this)
        queue = PlayQueue.streams.filter { !it.url.isNullOrBlank() }
        live = PlayQueue.live
        key = PlayQueue.key
        if (queue.isEmpty()) { finish(); return }
        active = true

        // Resume point (by title/episode key, so it survives switching to a different link)
        resumeAt = if (live) 0L else key?.let { Library.get(this).progress(it)?.positionMs } ?: 0L

        engines = when (prefs.playerMode) {
            "exo" -> listOf("exo")
            "vlc" -> listOf("vlc")
            "external" -> if (launchExternal(queue[0])) { finish(); return } else listOf("exo", "vlc")
            else -> listOf("exo", "vlc")
        }

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        exoView = PlayerView(this).apply {
            useController = false          // our own Compose controls are used instead
            visibility = View.GONE
        }
        vlcLayout = VLCVideoLayout(this).apply { visibility = View.GONE }
        statusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setBackgroundColor(0xAA12132A.toInt())
            setPadding(24, 12, 24, 12)
            visibility = View.GONE
        }
        ui.live = live
        ui.streams = queue
        ui.title = PlayQueue.title
        composeView = ComposeView(this).apply { setContent { PlayerOverlay(ui, actions) } }
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(exoView, FrameLayout.LayoutParams(full, full))
        root.addView(vlcLayout, FrameLayout.LayoutParams(full, full))
        root.addView(composeView, FrameLayout.LayoutParams(full, full))
        root.addView(statusView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START).apply { setMargins(32, 24, 0, 0) })
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ui.panel != null -> ui.panel = null
                    ui.mode == 2 -> ui.mode = 0
                    else -> finish()
                }
            }
        })

        startAttempt()
        handler.post(ticker)
    }

    /** Leaving the player (Back, Home, another app) ends playback for good. */
    private var shut = false
    private fun shutDown() {
        if (shut) return
        shut = true
        finishing = true
        attemptId++
        saveProgress()
        handler.removeCallbacksAndMessages(null)
        releasePlayers()
    }

    override fun onStop() {
        shutDown()
        if (!isFinishing) finish()
        super.onStop()
    }

    override fun onDestroy() {
        active = false
        shutDown()
        super.onDestroy()
    }

    /** Pushes position, play state and the current link into the overlay twice a second. */
    private val ticker = object : Runnable {
        override fun run() {
            if (shut) return
            ui.playing = exo?.playWhenReady ?: vlcPlayer?.isPlaying ?: false
            ui.pos = currentPos()
            ui.dur = currentDur()
            ui.current = idx
            ui.engine = engineName
            ui.via = queue.getOrNull(idx)?.let { it.src ?: it.name?.substringBefore(" · ") } ?: ""
            handler.postDelayed(this, 500)
        }
    }

    // ---------------------------------------------------------------- attempts
    private fun say(text: String, hideAfterMs: Long = 0) {
        statusView.text = text
        statusView.visibility = View.VISIBLE
        if (hideAfterMs > 0) handler.postDelayed({ if (!finishing) statusView.visibility = View.GONE }, hideAfterMs)
    }

    private fun startAttempt() {
        if (finishing) return
        releasePlayers()
        val id = ++attemptId
        started = false
        val s = queue[idx]
        val engine = currentEngine
        say("Link ${idx + 1}/${queue.size} · $engineName · connecting…")
        try {
            if (engine == "exo") startExo(s, id) else startVlc(s, id)
        } catch (e: Throwable) {
            fail(id, e.message ?: "start error")
            return
        }
        handler.postDelayed({ if (id == attemptId && !started) fail(id, "no picture after ${if (live) 20 else 25}s") }, if (live) 20_000L else 25_000L)
    }

    private fun onStarted(id: Int) {
        if (id != attemptId || started) return
        started = true
        say("Playing · link ${idx + 1}/${queue.size} · $engineName", 2500)
        if (currentEngine == "vlc") handler.postDelayed({ if (id == attemptId) pickVlcAudio() }, 1500)
    }

    /** Called for any failure of attempt [id]; stale callbacks (older attempts) are ignored. */
    private fun fail(id: Int, reason: String) {
        if (id != attemptId || finishing) return
        attemptId++ // invalidates timers/callbacks of the failed attempt
        if (started) resumeAt = currentPos().takeIf { it > 5_000 } ?: resumeAt
        if (engineStep + 1 < engines.size) {
            engineStep++
            Toast.makeText(this, "Link ${idx + 1} failed ($reason). Trying $engineName…", Toast.LENGTH_SHORT).show()
        } else {
            engineStep = 0
            idx++
            if (idx >= queue.size) {
                finishing = true
                say("No working link found (tried ${queue.size}).")
                Toast.makeText(this, "No working link found. Try another title, source or player.", Toast.LENGTH_LONG).show()
                handler.postDelayed({ finish() }, 2500)
                return
            }
            Toast.makeText(this, "Link failed ($reason). Trying link ${idx + 1}/${queue.size}…", Toast.LENGTH_SHORT).show()
        }
        startAttempt()
    }

    // ---------------------------------------------------------------- ExoPlayer
    private fun audioPrefs(): Array<String> {
        val aliases = mapOf(
            "te" to listOf("te", "tel"), "hi" to listOf("hi", "hin"), "ta" to listOf("ta", "tam"),
            "ml" to listOf("ml", "mal"), "kn" to listOf("kn", "kan"), "en" to listOf("en", "eng")
        )
        val order = listOf(prefs.audioLang) + aliases.keys.filter { it != prefs.audioLang }
        return order.flatMap { aliases[it] ?: listOf(it) }.toTypedArray()
    }

    private fun guessMime(url: String): String? {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") || "/hls/" in path || "master.m3u8" in url.lowercase() -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    private fun startExo(s: Stream, id: Int) {
        val headers = s.behaviorHints?.proxyHeaders?.request ?: emptyMap()
        val http = OkHttpDataSource.Factory(Net.client).setDefaultRequestProperties(headers)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        // smaller buffers: big 4K files otherwise eat the heap of low-RAM TV boxes
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 40_000, 1_500, 3_000)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .build()
        val p = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .setLoadControl(load)
            .build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguages(*audioPrefs())
            .build()
        val subs = s.subtitles.map { sub ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(if (sub.url.substringBefore('?').endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(sub.lang?.takeIf { it.isNotBlank() })
                .build()
        }
        val item = MediaItem.Builder().setUri(s.url).setMimeType(guessMime(s.url!!)).setSubtitleConfigurations(subs).build()
        p.setMediaItem(item)
        if (!live && resumeAt > 5_000) p.seekTo(resumeAt)
        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (isPlaying) onStarted(id) }
            override fun onPlayerError(error: PlaybackException) { fail(id, error.errorCodeName) }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && id == attemptId && !live) endOfPlayback()
            }
        })
        exoView.player = p
        exoView.visibility = View.VISIBLE
        vlcLayout.visibility = View.GONE
        exo = p
        p.prepare()
        p.playWhenReady = true
    }

    // ---------------------------------------------------------------- VLC
    private fun startVlc(s: Stream, id: Int) {
        val lib = LibVLC(this, arrayListOf("--network-caching=3000", "--http-reconnect", "--no-drop-late-frames", "--no-skip-frames"))
        vlcLib = lib
        val mp = MediaPlayer(lib)
        vlcPlayer = mp
        vlcLayout.visibility = View.VISIBLE
        exoView.visibility = View.GONE
        mp.attachViews(vlcLayout, null, true, false)
        val media = Media(lib, Uri.parse(s.url))
        val headers = s.behaviorHints?.proxyHeaders?.request ?: emptyMap()
        headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { media.addOption(":http-user-agent=${it.value}") }
        headers.entries.firstOrNull { it.key.equals("Referer", true) || it.key.equals("Referrer", true) }?.let { media.addOption(":http-referrer=${it.value}") }
        if (!live && resumeAt > 5_000) media.addOption(":start-time=${resumeAt / 1000}")
        media.setHWDecoderEnabled(true, false)
        mp.setMedia(media)
        media.release()
        mp.setEventListener { ev ->
            when (ev.type) {
                MediaPlayer.Event.Playing -> handler.post { onStarted(id) }
                MediaPlayer.Event.EncounteredError -> handler.post { fail(id, "VLC error") }
                MediaPlayer.Event.EndReached -> handler.post { if (id == attemptId && !live) endOfPlayback() }
            }
        }
        mp.play()
    }

    /** Prefer the chosen audio language (Telugu by default) among the tracks inside the file. */
    private fun pickVlcAudio() {
        val mp = vlcPlayer ?: return
        val tracks = mp.audioTracks ?: return
        val names = mapOf("te" to "telugu", "hi" to "hindi", "ta" to "tamil", "ml" to "malayalam", "kn" to "kannada", "en" to "english")
        val order = listOf(prefs.audioLang) + names.keys.filter { it != prefs.audioLang }
        for (code in order) {
            val full = names[code] ?: continue
            val t = tracks.firstOrNull { it.name.lowercase().contains(full) || it.name.lowercase().contains("[$code]") }
            if (t != null) { if (mp.getAudioTrack() != t.id) mp.setAudioTrack(t.id); return }
        }
    }

    // ---------------------------------------------------------------- shared helpers
    private fun currentPos(): Long = when {
        exo != null -> exo!!.currentPosition
        vlcPlayer != null -> vlcPlayer!!.time
        else -> 0L
    }

    private fun currentDur(): Long = when {
        exo != null -> exo!!.duration.takeIf { it > 0 } ?: 0L
        vlcPlayer != null -> vlcPlayer!!.length.takeIf { it > 0 } ?: 0L
        else -> 0L
    }

    private fun releasePlayers() {
        try { exoView.player = null } catch (e: Exception) { /* views not created yet */ }
        exo?.let { try { it.release() } catch (e: Exception) { } }
        exo = null
        vlcPlayer?.let {
            try { it.setEventListener(null); it.stop(); it.detachViews(); it.release() } catch (e: Exception) { }
        }
        vlcPlayer = null
        vlcLib?.let { try { it.release() } catch (e: Exception) { } }
        vlcLib = null
    }

    private fun saveProgress() {
        if (live || !started) return
        val k = key ?: return
        Library.get(this).updatePosition(k, currentPos(), currentDur())
    }

    private fun endOfPlayback() {
        if (finishing) return
        finishing = true
        key?.let { Library.get(this).updatePosition(it, currentDur(), currentDur()) } // finished: leaves Continue Watching
        finish()
    }

    private fun launchExternal(s: Stream): Boolean {
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(s.url), "video/*")
            putExtra("title", s.name ?: "Video")
            val h = s.behaviorHints?.proxyHeaders?.request
            if (!h.isNullOrEmpty()) putExtra("headers", h.flatMap { listOf(it.key, it.value) }.toTypedArray())
        }
        return try { startActivity(i); true } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No external player app installed. Using the built-in player.", Toast.LENGTH_LONG).show()
            false
        }
    }

    // ---------------------------------------------------------------- on-screen controls
    private fun trackLabel(f: androidx.media3.common.Format): String {
        val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let { Locale(it).displayLanguage }
        val ch = f.channelCount.takeIf { it > 0 }?.let { "${it}ch" }
        return listOfNotNull(f.label, lang, ch).distinct().joinToString(" · ").ifBlank { "Track" }
    }

    private fun exoOpts(type: Int): List<TrackOpt> {
        val p = exo ?: return emptyList()
        val out = ArrayList<TrackOpt>()
        p.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != type) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                out += TrackOpt("$gi,$ti", trackLabel(g.getTrackFormat(ti)), g.isTrackSelected(ti))
            }
        }
        return out
    }

    private val actions = object : PlayerActions {
        override fun togglePlay() {
            exo?.let { it.playWhenReady = !it.playWhenReady }
            vlcPlayer?.let { if (it.isPlaying) it.pause() else it.play() }
        }

        override fun loadTracks() {
            val p = exo
            val mp = vlcPlayer
            if (p != null) {
                ui.audio = exoOpts(C.TRACK_TYPE_AUDIO)
                val text = exoOpts(C.TRACK_TYPE_TEXT)
                ui.subs = listOf(TrackOpt("off", "Off", text.none { it.selected })) + text
            } else if (mp != null) {
                val a = try { mp.audioTracks } catch (e: Exception) { null }
                val curA = try { mp.getAudioTrack() } catch (e: Exception) { -1 }
                ui.audio = a?.map { TrackOpt(it.id.toString(), it.name, it.id == curA) } ?: emptyList()
                val sp = try { mp.spuTracks } catch (e: Exception) { null }
                val curS = try { mp.getSpuTrack() } catch (e: Exception) { -1 }
                val list = sp?.filter { it.id >= 0 }?.map { TrackOpt(it.id.toString(), it.name, it.id == curS) } ?: emptyList()
                ui.subs = listOf(TrackOpt("-1", "Off", curS < 0)) + list
            }
        }

        override fun pickAudio(id: String) {
            val p = exo
            if (p != null) {
                val (gi, ti) = id.split(",").map { it.toInt() }
                val g = p.currentTracks.groups[gi]
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti)).build()
            } else vlcPlayer?.setAudioTrack(id.toInt())
        }

        override fun pickSub(id: String) {
            val p = exo
            if (p != null) {
                val b = p.trackSelectionParameters.buildUpon()
                if (id == "off") {
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val (gi, ti) = id.split(",").map { it.toInt() }
                    val g = p.currentTracks.groups[gi]
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    b.setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti))
                }
                p.trackSelectionParameters = b.build()
            } else vlcPlayer?.setSpuTrack(id.toInt())
        }

        override fun pickStream(index: Int) {
            if (index !in queue.indices) return
            idx = index
            engineStep = 0
            resumeAt = currentPos().takeIf { it > 5_000 } ?: resumeAt
            attemptId++
            ui.mode = 0
            startAttempt()
        }

        override fun nextLink() { fail(attemptId, "skipped") }
    }

    private fun showControls() {
        ui.mode = 2
        composeView.requestFocus()
    }

    private fun seekBy(deltaMs: Long) {
        val dur = currentDur()
        val target = (currentPos() + deltaMs).coerceIn(0L, if (dur > 0) dur else Long.MAX_VALUE)
        exo?.seekTo(target)
        vlcPlayer?.setTime(target)
        ui.pos = target
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) {
            ui.stamp = SystemClock.uptimeMillis()
            when (e.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> { actions.togglePlay(); return true }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_BUTTON_Y -> { showControls(); return true }
            }
            if (ui.mode != 2) {
                when (e.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (!live) { seekBy(15_000); ui.mode = 1 }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (!live) { seekBy(-15_000); ui.mode = 1 }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showControls()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    companion object {
        /** True while a player screen is open: a late stream lookup must never start a second player on top. */
        @Volatile var active = false

        /** Play a ranked list of candidate links; the player moves on to the next one when a link fails. */
        fun launch(ctx: Context, streams: List<Stream>, live: Boolean = false, key: String? = null, title: String = "") {
            if (active) return
            PlayQueue.streams = streams
            PlayQueue.live = live
            PlayQueue.key = key
            PlayQueue.title = title
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java))
        }

        fun launch(ctx: Context, s: Stream, live: Boolean = false, key: String? = null, title: String = "") =
            launch(ctx, listOf(s), live, key, title)
    }
}
