package com.aurora.tv

import android.content.Context
import java.util.UUID

/** Ajustes guardados en el aparato (servidor, sesión, identificador del dispositivo, IPTV). */
class Prefs(context: Context) {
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

    /** Identificador fijo de ESTE aparato: es el que se autoriza en el servidor para cada usuario. */
    val deviceId: String
        get() {
            var id = p.getString("deviceId", null)
            if (id.isNullOrBlank()) {
                id = "AURORA-" + UUID.randomUUID().toString().replace("-", "").take(16).uppercase()
                p.edit().putString("deviceId", id).apply()
            }
            return id ?: ""
        }

    /** Código corto para leerlo en pantalla y autorizarlo. */
    val deviceCode: String get() = deviceId.takeLast(6).chunked(3).joinToString("-")

    val loggedIn: Boolean get() = server.isNotBlank() && token.isNotBlank() && userId.isNotBlank()

    fun logout() {
        p.edit().remove("token").remove("userId").remove("userName").apply()
    }
}
