package com.aurora.tv

import android.util.Log
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Un aviso del plugin, tal y como llega del servidor.
 *
 * @param segundos cuánto tiene que estar en pantalla. 0 = hasta que la persona lo cierre
 *                 (es lo que el plugin manda cuando el aviso es de los que hay que leer sí o sí).
 */
data class Aviso(
    val titulo: String,
    val texto: String,
    val segundos: Int,
    val id: Long = System.nanoTime()
) {
    val hayQueCerrarlo: Boolean get() = segundos <= 0
}

/**
 * LOS AVISOS DEL PLUGIN DENTRO DE AURA.
 *
 * El plugin ya manda sus avisos —canal caído, cuenta a punto de caducar, aviso del operador,
 * «ponte la VPN»…— por la conexión de sesión de Jellyfin, como un `MessageCommand`. Todas las
 * apps oficiales la tienen abierta y por eso los ven; AURA no la abría, así que el plugin los
 * mandaba y aquí no salía nada. Esto la abre.
 *
 * Es la misma conexión que usa Jellyfin para todo (`/socket`): se entra con el testigo de la
 * sesión, se le contesta a los latidos que pide y se escuchan los mensajes. Si se cae, se
 * vuelve a entrar sola, esperando cada vez un poco más para no machacar al servidor.
 *
 * No hace falta tocar el plugin: lo que ya manda, ya se ve.
 */
object Avisos {

    private const val TAG = "AuroraAvisos"

    /** Los avisos que están esperando a salir en pantalla. Lo miran MainActivity y el reproductor. */
    val pendientes = mutableStateListOf<Aviso>()

    /** Lo que el servidor pide hacer con la reproducción (pausa mientras sale un aviso). */
    @Volatile
    var mandoDeReproduccion: ((String) -> Unit)? = null

    private var cliente: OkHttpClient? = null
    private var socket: WebSocket? = null
    private var hilo: Thread? = null

    /** Si la conexión con el servidor está viva. Se enseña en Ajustes para poder comprobarlo. */
    val conectado = mutableStateOf(false)

    @Volatile
    private var encendido = false

    @Volatile
    private var fallos = 0

    fun muestra(a: Aviso) {
        synchronized(pendientes) {
            // Un aviso repetido no se apila: el plugin reenvía el mismo varias veces a propósito
            if (pendientes.none { it.texto == a.texto }) pendientes.add(a)
        }
    }

    fun cierra(a: Aviso) {
        synchronized(pendientes) { pendientes.removeAll { it.id == a.id } }
    }

    /** Abre la conexión con el servidor (si no estaba ya abierta). */
    fun arranca(prefs: Prefs) {
        if (encendido) return
        if (prefs.server.isBlank() || prefs.token.isBlank()) return
        encendido = true
        fallos = 0
        cliente = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        conecta(prefs)
    }

    /** Cierra la conexión (al salir de la cuenta). */
    fun para() {
        encendido = false
        conectado.value = false
        runCatching { socket?.close(1000, null) }
        socket = null
        hilo?.interrupt()
        hilo = null
        synchronized(pendientes) { pendientes.clear() }
    }

    private fun conecta(prefs: Prefs) {
        if (!encendido) return
        val base = prefs.server.trimEnd('/')
        val ws = when {
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> "wss://$base"
        }
        val url = "$ws/socket?api_key=${prefs.token}&deviceId=${prefs.deviceId}"
        val peticion = Request.Builder().url(url).build()
        socket = cliente?.newWebSocket(peticion, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                fallos = 0
                conectado.value = true
                // Jellyfin quiere que se le pidan los latidos; así la conexión no se da por muerta
                webSocket.send("""{"MessageType":"KeepAlive"}""")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching { reparte(webSocket, JSONObject(text)) }
                    .onFailure { Log.w(TAG, "mensaje raro del servidor", it) }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                conectado.value = false
                reintenta(prefs)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                conectado.value = false
                reintenta(prefs)
            }
        })
    }

    private fun reintenta(prefs: Prefs) {
        if (!encendido) return
        fallos++
        // 5 s, 10 s, 20 s, 40 s… hasta cinco minutos. Sin machacar al servidor.
        val espera = minOf(5_000L shl minOf(fallos - 1, 6), 300_000L)
        hilo = Thread {
            runCatching { Thread.sleep(max(espera, 5_000L)) }
            if (encendido) conecta(prefs)
        }.also { it.isDaemon = true; it.start() }
    }

    /**
     * Lo que manda el servidor. Interesan dos cosas:
     *
     *  · `ForceKeepAlive`: hay que contestar cada pocos segundos o el servidor cuelga la conexión.
     *  · `GeneralCommand` con nombre `DisplayMessage`: ESO es un aviso del plugin.
     *
     * Y, de propina, las órdenes de pausa que el plugin manda cuando el aviso es de los que
     * paran lo que estás viendo.
     */
    private fun reparte(webSocket: WebSocket, j: JSONObject) {
        when (j.optString("MessageType")) {
            "ForceKeepAlive" -> {
                val cada = j.optInt("Data", 60).coerceIn(10, 300)
                webSocket.send("""{"MessageType":"KeepAlive"}""")
                hilo = Thread {
                    while (encendido) {
                        runCatching { Thread.sleep(cada * 1000L / 2) }
                        if (!encendido) return@Thread
                        runCatching { webSocket.send("""{"MessageType":"KeepAlive"}""") }
                            .onFailure { return@Thread }
                    }
                }.also { it.isDaemon = true; it.start() }
            }

            "GeneralCommand" -> {
                val d = j.optJSONObject("Data") ?: return
                if (!d.optString("Name").equals("DisplayMessage", true)) return
                val args = d.optJSONObject("Arguments") ?: JSONObject()
                val texto = args.optString("Text").ifBlank { args.optString("text") }
                if (texto.isBlank()) return
                val cabecera = args.optString("Header").ifBlank { "Aviso" }
                // Sin duración = ventana con «Aceptar»; con duración, se va solo
                val ms = args.optString("TimeoutMs").toLongOrNull() ?: 0L
                muestra(Aviso(cabecera, texto, (ms / 1000).toInt()))
            }

            "Playstate" -> {
                val d = j.optJSONObject("Data") ?: return
                mandoDeReproduccion?.invoke(d.optString("Command"))
            }
        }
    }
}
