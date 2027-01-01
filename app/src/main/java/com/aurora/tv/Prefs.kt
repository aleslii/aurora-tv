package com.aurora.tv

import android.content.Context
import java.util.UUID

/** Ajustes guardados en el aparato (servidor, sesión, identificador del dispositivo, IPTV). */
class Prefs(context: Context) {
    /** Para abrir las conexiones por la red activa (VPN recién encendida). */
    val appContext: Context = context.applicationContext
    private val p = context.getSharedPreferences("aurora", Context.MODE_PRIVATE)

    var server: String
        get() = p.getString("server", BuildConfig.DEFAULT_SERVER) ?: ""
        set(v) = p.edit().putString("server", v.trim().trimEnd('/')).apply()
    var token: String
        get() = p.getString("token", "") ?: ""
        set(v) = p.edit().putString("token", v).apply()
    var userId: String
        get() = p.getString("userId", "") ?: ""
        set(v) = p.edit().putString("userId", v).apply()
    var userName: String
        get() = p.getString("userName", "") ?: ""
        set(v) = p.edit().putString("userName", v).apply()
    var m3uUrl: String
        get() = p.getString("m3u", "") ?: ""
        set(v) = p.edit().putString("m3u", v.trim()).apply()
    /** Biblioteca que se muestra en «TV en directo» (vacío = detectarla sola, "ASK" = preguntar). */
    var tvLibraryId: String
        get() = p.getString("tvLibraryId", "") ?: ""
        set(v) = p.edit().putString("tvLibraryId", v).apply()
    var avisarSinVpn: Boolean
        get() = p.getBoolean("avisarSinVpn", true)
        set(v) = p.edit().putBoolean("avisarSinVpn", v).apply()

    /** Por qué capítulo iba cada libro, para seguir donde se dejó. */
    /** Tamaño de letra del lector de libros, en puntos. */
    var tamanoLetra: Int
        get() = p.getInt("tamanoLetra", 18)
        set(v) = p.edit().putInt("tamanoLetra", v).apply()

    fun porDondeIba(libro: String): Int = p.getInt("libro_$libro", 0)
    fun guardaPorDonde(libro: String, capitulo: Int) = p.edit().putInt("libro_$libro", capitulo).apply()

    /** Idioma que se elige solo para el audio y los subtítulos (código ISO: spa, eng…). */
    var audioIdioma: String
        get() = p.getString("audioIdioma", "spa") ?: "spa"
        set(v) = p.edit().putString("audioIdioma", v).apply()
    var subsIdioma: String
        get() = p.getString("subsIdioma", "spa") ?: "spa"
        set(v) = p.edit().putString("subsIdioma", v).apply()
    /** Refuerzo de volumen del sonido 5.1: 0 apagado, 1 suave, 2 medio, 3 fuerte. */
    var refuerzoDeSonido: Int
        get() = p.getInt("refuerzoDeSonido", 0)
        set(v) = p.edit().putInt("refuerzoDeSonido", v).apply()

    /** El refuerzo de sonido también para el estéreo (teles con el volumen muy bajo, p. ej. Xiaomi). */
    var refuerzoEnEstereo: Boolean
        get() = p.getBoolean("refuerzoEnEstereo", false)
        set(v) = p.edit().putBoolean("refuerzoEnEstereo", v).apply()

    /** Poner subtítulos sin que haya que pedirlos. */
    var subsSiempre: Boolean
        get() = p.getBoolean("subsSiempre", false)
        set(v) = p.edit().putBoolean("subsSiempre", v).apply()

    /**
     * Lo último que dijo el plugin sobre la entrada por código. Se guarda para que la pantalla de
     * entrada ya salga bien montada antes de que conteste el servidor.
     */
    var entradaPorCodigo: Boolean
        get() = p.getBoolean("entradaPorCodigo", false)
        set(v) = p.edit().putBoolean("entradaPorCodigo", v).apply()
    var usuarioYClave: Boolean
        get() = p.getBoolean("usuarioYClave", true)
        set(v) = p.edit().putBoolean("usuarioYClave", v).apply()

    /** Identificador fijo de ESTE aparato: es el que se autoriza en el servidor para cada usuario. */
    val deviceId: String
        get() {
            var id = p.getString("deviceId", null)
            if (id.isNullOrBlank()) {
                id = "AURA-" + UUID.randomUUID().toString().replace("-", "").take(16).uppercase()
                p.edit().putString("deviceId", id).apply()
            }
            return id ?: ""
        }

    /**
     * Código de este aparato para leerlo en pantalla y autorizarlo: nueve caracteres en tres
     * grupos, al estilo 34E-234-43Z. Nueve dan de sobra para que no se repitan y siguen
     * siendo fáciles de dictar por teléfono.
     *
     * Se saca del identificador del aparato, así que es SIEMPRE el mismo mientras no se
     * desinstale la app. En cuanto el plugin active la entrada por código, este deja de
     * enseñarse: a partir de ahí los códigos los da el plugin y solo él.
     */
    val deviceCode: String
        get() {
            val letras = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ" // sin I ni O, que se confunden
            val limpio = deviceId.filter { it.isLetterOrDigit() }
            // Nueve caracteres estables, repartiendo el identificador entero
            val nueve = (0 until 9).map { i ->
                var h = 7
                for (j in limpio.indices) if (j % 9 == i) h = h * 31 + limpio[j].code
                letras[((h % letras.length) + letras.length) % letras.length]
            }.joinToString("")
            return nueve.chunked(3).joinToString("-")
        }

    val loggedIn: Boolean get() = server.isNotBlank() && token.isNotBlank() && userId.isNotBlank()

    fun logout() {
        p.edit().remove("token").remove("userId").remove("userName").apply()
    }
}
