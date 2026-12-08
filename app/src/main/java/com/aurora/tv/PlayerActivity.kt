package com.aurora.tv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Reproductor: ExoPlayer (Media3) en reproducción directa, máxima calidad.
 * - Sin transcodificación: la URL es el fichero original (static=true) o el canal IPTV tal cual.
 * - Si el aparato no puede reproducirlo, avisa y se para (no hay plan B en el servidor).
 */
@UnstableApi
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_LIVE = "live"
        private const val EXTRA_START = "start"

        /** Fuente activa de Jellyfin (para informar del progreso). */
        var currentSource: MediaSource? = null

        fun start(ctx: Context, url: String, title: String, itemId: String?, live: Boolean, startMs: Long = 0L) {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ITEM, itemId).putExtra(EXTRA_LIVE, live).putExtra(EXTRA_START, startMs))
        }
    }

    private var player: ExoPlayer? = null
    private var progressJob: Job? = null
    private lateinit var api: JellyfinApi
    private var itemId: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        api = JellyfinApi(Prefs(this))
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val live = intent.getBooleanExtra(EXTRA_LIVE, false)
        val startMs = intent.getLongExtra(EXTRA_START, 0L)
        itemId = intent.getStringExtra(EXTRA_ITEM)

        val selector = DefaultTrackSelector(this).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguages("spa", "es", "eng")
                    .setPreferredTextLanguages("spa", "es")
                    .setForceHighestSupportedBitrate(true)
                    // Nunca bajar a una pista que el aparato «no admite»: si no puede, error y aviso
                    .setExceedVideoConstraintsIfNecessary(false)
                    .setExceedRendererCapabilitiesIfNecessary(false)
                    .setTunnelingEnabled(false)
                    .build()
            )
        }
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
            .setEnableDecoderFallback(true)
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("AuroraTV/${BuildConfig.VERSION_NAME}")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000)

        val p = ExoPlayer.Builder(this, renderers)
            .setTrackSelector(selector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
        player = p

        val view = PlayerView(this).apply {
            this.player = p
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowSubtitleButton(true)
            keepScreenOn = true
            controllerShowTimeoutMs = 4000
        }
        setContentView(view)
        title.let { view.contentDescription = it }

        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val msg = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
                        "Este aparato no puede reproducir este vídeo directamente (formato no admitido). No se pide al servidor que lo convierta."
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "El servidor ha rechazado la reproducción (¿dispositivo no autorizado?)."
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Sin conexión con el servidor o el canal."
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "El formato del fichero no está admitido."
                    else -> "No se puede reproducir: ${error.errorCodeName}"
                }
                p.stop()
                AlertDialog.Builder(this@PlayerActivity)
                    .setTitle("Reproducción detenida")
                    .setMessage(msg)
                    .setPositiveButton("Aceptar") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show()
            }
        })

        p.setMediaItem(MediaItem.fromUri(url))
        p.prepare()
        if (!live && startMs > 0) p.seekTo(startMs)
        p.playWhenReady = true

        val ms = currentSource
        val id = itemId
        if (id != null && ms != null) {
            lifecycleScope.launch { api.reportStart(id, ms) }
            progressJob = lifecycleScope.launch {
                while (true) {
                    delay(10_000)
                    val pl = player ?: break
                    api.reportProgress(id, ms, pl.currentPosition, !pl.isPlaying)
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val p = player ?: return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p.playWhenReady = !p.playWhenReady; return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekTo(p.currentPosition + 30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        progressJob?.cancel()
        val p = player
        val ms = currentSource
        val id = itemId
        if (p != null && id != null && ms != null) {
            val pos = p.currentPosition
            // informe final en segundo plano (no bloquea al cerrar)
            Thread { kotlinx.coroutines.runBlocking { api.reportStop(id, ms, pos) } }.start()
        }
        p?.release()
        player = null
        super.onDestroy()
    }
}
