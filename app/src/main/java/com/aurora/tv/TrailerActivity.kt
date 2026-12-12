package com.aurora.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast

/**
 * El tráiler de YouTube, DENTRO de AURA y a pantalla completa, con el reproductor oficial
 * incrustado de YouTube. Antes se mandaba a la página de YouTube del navegador: salía en
 * pequeño y «Atrás» no volvía a la ficha. Aquí «Atrás» cierra y se vuelve a donde se estaba.
 *
 * Con el mando: OK pausa o sigue, izquierda y derecha saltan 10 s, Atrás sale.
 * Si el vídeo no deja incrustarse (lo decide quien lo subió), se abre en la app de YouTube.
 */
class TrailerActivity : Activity() {

    private var web: WebView? = null
    private var video = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        video = intent.getStringExtra(VIDEO) ?: ""
        if (video.isBlank()) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)

        val w = try { WebView(this) } catch (e: Throwable) { fuera(); return }
        web = w
        w.setBackgroundColor(Color.BLACK)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.webChromeClient = WebChromeClient()
        w.webViewClient = object : WebViewClient() {
            // Nada de salir a otras páginas desde el tráiler (logo de YouTube, enlaces…)
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = true
        }
        w.addJavascriptInterface(Puente(), "Aura")
        val raiz = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        raiz.addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(raiz)

        val pagina = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
            <style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;inset:0;width:100%;height:100%}</style>
            </head><body><div id="p"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
              var pl;
              function onYouTubeIframeAPIReady(){
                pl = new YT.Player('p',{videoId:'$video',width:'100%',height:'100%',
                  playerVars:{autoplay:1,controls:1,rel:0,playsinline:1,modestbranding:1,fs:0,hl:'es'},
                  events:{
                    onReady:function(e){e.target.playVideo();},
                    onError:function(e){Aura.fallo(e.data);},
                    onStateChange:function(e){ if(e.data===0) Aura.fin(); }
                  }});
              }
              function alterna(){ if(!pl||!pl.getPlayerState) return; if(pl.getPlayerState()===1) pl.pauseVideo(); else pl.playVideo(); }
              function salta(s){ if(!pl||!pl.getCurrentTime) return; pl.seekTo(Math.max(0,pl.getCurrentTime()+s),true); }
            </script></body></html>
        """.trimIndent()
        // YouTube exige que la página que incrusta el vídeo tenga una dirección propia
        w.loadDataWithBaseURL("https://${packageName}.app/", pagina, "text/html", "utf-8", null)
    }

    private inner class Puente {
        /** El vídeo no se puede incrustar (o ya no existe): se prueba en la app de YouTube. */
        @JavascriptInterface fun fallo(codigo: Int) { runOnUiThread { fuera() } }
        @JavascriptInterface fun fin() { runOnUiThread { finish() } }
    }

    /** Abrir el tráiler fuera (app de YouTube si la hay). «Atrás» sigue volviendo a AURA. */
    private fun fuera() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$video")))
        } catch (e: Exception) {
            Toast.makeText(this, "No se puede abrir este tráiler.", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> { web?.evaluateJavascript("alterna()", null); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> { web?.evaluateJavascript("salta(-10)", null); return true }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { web?.evaluateJavascript("salta(10)", null); return true }
            KeyEvent.KEYCODE_BACK -> { finish(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onPause() { super.onPause(); web?.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onDestroy() {
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        super.onDestroy()
    }

    companion object {
        private const val VIDEO = "video"

        /** El identificador del vídeo de una dirección de YouTube, o null si no es de YouTube. */
        fun idDeYouTube(url: String): String? {
            val u = runCatching { Uri.parse(url) }.getOrNull() ?: return null
            val host = (u.host ?: "").lowercase()
            val id = when {
                host.endsWith("youtu.be") -> u.pathSegments.firstOrNull()
                host.contains("youtube") -> u.getQueryParameter("v")
                    ?: u.pathSegments.takeIf { it.size >= 2 && it[0] in setOf("embed", "shorts", "v") }?.get(1)
                else -> null
            }
            return id?.takeIf { Regex("^[A-Za-z0-9_-]{6,20}$").matches(it) }
        }

        /** Abre un tráiler: si es de YouTube, dentro de AURA; si no, con la app que toque. */
        fun abre(ctx: Context, url: String) {
            val id = idDeYouTube(url)
            val i = if (id != null) Intent(ctx, TrailerActivity::class.java).putExtra(VIDEO, id)
            else Intent(Intent.ACTION_VIEW, Uri.parse(url))
            if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { ctx.startActivity(i) } catch (e: Exception) {
                Toast.makeText(ctx, "No hay ninguna app para abrir el tráiler.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
