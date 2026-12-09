package com.aurora.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Revisión rápida de la lista HLS del canal. NO se espera a que falle nada: el canal arranca
 * inmediatamente en HLS y, a la vez, se leen los primeros bytes de su .m3u8 (unos 200 ms). Si
 * esa lista no cumple el estándar o se ve que recorta el audio del canal, se salta al TS en el
 * acto, antes incluso de que haya imagen.
 *
 * Lo que se mira:
 *  - que empiece por #EXTM3U y tenga trozos o variantes (si no, no es una lista válida);
 *  - cuántos audios ofrece (#EXT-X-MEDIA TYPE=AUDIO): el panel suele dar uno solo;
 *  - qué códecs anuncia (CODECS="…"): si dice mp4a y el canal es Dolby o 5.1, está recortando;
 *  - la duración de los trozos: trozos larguísimos en directo = arranque lento y cortes.
 */
object Hls {

    data class Revision(
        val vale: Boolean,
        val audios: Int,
        val codecs: String,
        val trozos: Int,
        val duracionTrozo: Double,
        val motivo: String
    )

    private const val LIMITE = 16 * 1024

    suspend fun revisa(url: String): Revision = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1500
                readTimeout = 1500
                setRequestProperty("User-Agent", "AURA/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Range", "bytes=0-$LIMITE")
                instanceFollowRedirects = true
            }
            try {
                val codigo = conn.responseCode
                if (codigo !in 200..299) {
                    return@withContext Revision(false, 0, "", 0, 0.0, "el panel responde $codigo al HLS")
                }
                val texto = conn.inputStream.bufferedReader().use { r ->
                    val sb = StringBuilder()
                    var leido = 0
                    while (true) {
                        val linea = r.readLine() ?: break
                        sb.appendLine(linea)
                        leido += linea.length
                        if (leido > LIMITE) break
                    }
                    sb.toString()
                }
                analiza(texto)
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Revision(false, 0, "", 0, 0.0, "el HLS no contesta")
        }
    }

    fun analiza(texto: String): Revision {
        val lineas = texto.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lineas.firstOrNull() != "#EXTM3U") {
            return Revision(false, 0, "", 0, 0.0, "el HLS no es una lista válida")
        }
        val audios = lineas.count { it.startsWith("#EXT-X-MEDIA") && it.contains("TYPE=AUDIO") }
        val codecs = lineas.firstNotNullOfOrNull { l ->
            if (!l.startsWith("#EXT-X-STREAM-INF")) null
            else Regex("""CODECS="([^"]*)"""").find(l)?.groupValues?.get(1)
        } ?: ""
        val trozos = lineas.count { it.startsWith("#EXTINF") }
        val variantes = lineas.count { it.startsWith("#EXT-X-STREAM-INF") }
        val duracion = lineas.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION") }
            ?.substringAfter(':')?.trim()?.toDoubleOrNull() ?: 0.0

        if (trozos == 0 && variantes == 0) {
            return Revision(false, audios, codecs, 0, duracion, "el HLS llega vacío")
        }
        return Revision(true, audios, codecs, trozos, duracion, "")
    }

    /**
     * ¿Merece la pena seguir en HLS? Se compara la lista con lo que el panel dice que trae el
     * canal (lo que analizó el plugin). Devuelve el motivo del cambio, o null para quedarse.
     */
    fun motivoParaIrseATs(r: Revision, ms: MediaSource?): String? {
        if (!r.vale) return r.motivo
        val codecPanel = ms?.audioCodec?.lowercase()
        val canalesPanel = ms?.audioChannels ?: 0
        val soloAac = r.codecs.contains("mp4a", true) || r.codecs.isBlank()

        if (r.audios <= 1 && canalesPanel > 2) return "el HLS solo lleva estéreo"
        if (r.audios <= 1 && codecPanel != null && codecPanel !in setOf("aac", "mp3", "mp4a", "he-aac")) {
            return "el HLS no lleva el audio ${codecPanel.uppercase()}"
        }
        if (soloAac && codecPanel != null && codecPanel.startsWith("eac3")) return "el HLS pierde el Dolby Digital Plus"
        if (soloAac && codecPanel == "ac3") return "el HLS pierde el Dolby Digital"
        if (r.duracionTrozo >= 10) return "los trozos del HLS son de ${r.duracionTrozo.toInt()} s"
        return null
    }
}
