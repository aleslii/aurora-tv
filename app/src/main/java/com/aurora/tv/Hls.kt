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
                connectTimeout = 4000
                readTimeout = 4000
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
     * ¿Merece la pena seguir en HLS? Se decide SOLO con la lista que acaba de llegar, nunca
     * con la ficha de códecs del panel: esa ficha es del último análisis del plugin y envejece
     * (un canal que ponía AAC puede estar emitiendo en MP2 hoy mismo). Devuelve el motivo del
     * cambio a TS, o null para quedarse en HLS.
     */
    fun motivoParaIrseATs(r: Revision): String? {
        // Solo se abandona el HLS si la lista es INVÁLIDA de verdad. Que el panel tarde, que
        // responda raro a la prueba o que los trozos sean largos NO es motivo: el reproductor
        // lo lleva bien y cambiar de formato por eso era lo que mandaba casi todo al TS.
        if (!r.vale && (r.motivo.contains("no es una lista válida") || r.motivo.contains("llega vacío"))) {
            return r.motivo
        }
        return null
    }

    // ------------------------------------------------------------------------------------
    // ANALIZADOR CORTO DE CÓDECS (como el de los reproductores IPTV)
    //
    // Mientras el canal ya arranca en HLS, en paralelo se lee la lista y los primeros bytes
    // de su último trozo y se miran las tablas PAT/PMT del transporte MPEG-TS: ahí el propio
    // flujo dice qué vídeo y qué audio lleva (es lo que hace ffprobe). Solo cuenta ESTO: ni
    // la ficha del panel, ni lo que diga el reproductor después. Si lleva un códec que el HLS
    // no sabe llevar, se corta el HLS y se pasa a TS en el acto. Si todo está bien, o el
    // análisis no llega a tiempo, el HLS sigue su camino sin más comprobaciones.
    // ------------------------------------------------------------------------------------

    private const val PRESUPUESTO_MS = 900L

    /** Motivo para dejar el HLS por los códecs del flujo, o null si va bien / no se pudo saber. */
    suspend fun motivoPorCodecs(url: String): String? =
        kotlinx.coroutines.withTimeoutOrNull(PRESUPUESTO_MS) {
            try { withContext(Dispatchers.IO) { analizaFlujo(url) } } catch (e: Exception) { null }
        }

    private fun descarga(url: String, rango: String?): ByteArray? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 600
            readTimeout = 600
            setRequestProperty("User-Agent", "AURA/${BuildConfig.VERSION_NAME}")
            if (rango != null) setRequestProperty("Range", rango)
            instanceFollowRedirects = true
        }
        return try {
            if (conn.responseCode !in 200..299) null
            else {
                val tope = if (rango != null) 96 * 1024 else 16 * 1024
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                conn.inputStream.use { ins ->
                    while (out.size() < tope) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                }
                out.toByteArray()
            }
        } finally { conn.disconnect() }
    }

    private fun resuelve(base: String, ref: String): String =
        try { URL(URL(base), ref).toString() } catch (e: Exception) { ref }

    private fun analizaFlujo(urlHls: String): String? {
        var lista = descarga(urlHls, null)?.toString(Charsets.UTF_8) ?: return null
        var actual = urlHls
        // Lista maestra: si anuncia CODECS se decide ya; si no, se baja a la primera variante
        if (lista.contains("#EXT-X-STREAM-INF") && !lista.contains("#EXTINF")) {
            val lineas = lista.lines().map { it.trim() }
            val cod = lineas.firstNotNullOfOrNull { l ->
                if (!l.startsWith("#EXT-X-STREAM-INF")) null
                else Regex("""CODECS="([^"]*)"""").find(l)?.groupValues?.get(1)
            }
            val malo = cod?.let { codecsMalos(it.split(',').map { c -> c.trim().lowercase() }) }
            if (malo != null) return malo
            val k = lineas.indexOfFirst { it.startsWith("#EXT-X-STREAM-INF") }
            val sub = lineas.drop(k + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
            actual = resuelve(urlHls, sub)
            lista = descarga(actual, null)?.toString(Charsets.UTF_8) ?: return null
        }
        if (lista.contains("#EXT-X-MAP")) return null // fMP4: no hay tablas TS que leer
        val trozo = lista.lines().map { it.trim() }.lastOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return null
        val datos = descarga(resuelve(actual, trozo), "bytes=0-${96 * 1024}") ?: return null
        return analizaTs(datos)
    }

    private fun codecsMalos(c: List<String>): String? {
        if (c.any { it.startsWith("vc-1") }) return "el canal lleva vídeo VC-1"
        if (c.any { it.startsWith("mp4a.6b") || it.startsWith("mp4a.69") || it == "mp2a" }) return "el canal lleva audio MPEG (MP2)"
        if (c.any { it.startsWith("dts") }) return "el canal lleva audio DTS"
        if (c.any { it.startsWith("mlpa") }) return "el canal lleva audio TrueHD"
        return null
    }

    /** Lee PAT y PMT de unos bytes de MPEG-TS. null = no se pudo saber, o todo va bien. */
    fun analizaTs(b: ByteArray): String? {
        var ini = 0
        while (ini + 188 < b.size && b[ini].toInt() != 0x47) ini++
        var pmtPid = -1
        var pos = ini
        while (pos + 188 <= b.size) {
            if (b[pos].toInt() != 0x47) { pos++; continue }
            val pid = ((b[pos + 1].toInt() and 0x1F) shl 8) or (b[pos + 2].toInt() and 0xFF)
            val pusi = (b[pos + 1].toInt() and 0x40) != 0
            val adap = (b[pos + 3].toInt() shr 4) and 3
            var p = pos + 4
            if (adap and 2 != 0) p += 1 + (b[p].toInt() and 0xFF)
            val fin = pos + 188
            if (adap and 1 != 0 && pusi && p < fin) {
                val s = p + 1 + (b[p].toInt() and 0xFF) // salto del pointer_field
                if (pid == 0 && s + 12 <= fin) {
                    val largo = ((b[s + 1].toInt() and 0x0F) shl 8) or (b[s + 2].toInt() and 0xFF)
                    var e = s + 8
                    val tope = minOf(s + 3 + largo - 4, fin - 4)
                    while (e + 4 <= tope) {
                        val prog = ((b[e].toInt() and 0xFF) shl 8) or (b[e + 1].toInt() and 0xFF)
                        if (prog != 0) {
                            pmtPid = ((b[e + 2].toInt() and 0x1F) shl 8) or (b[e + 3].toInt() and 0xFF)
                            break
                        }
                        e += 4
                    }
                } else if (pmtPid >= 0 && pid == pmtPid && s + 13 <= fin && (b[s].toInt() and 0xFF) == 2) {
                    val largo = ((b[s + 1].toInt() and 0x0F) shl 8) or (b[s + 2].toInt() and 0xFF)
                    val pil = ((b[s + 10].toInt() and 0x0F) shl 8) or (b[s + 11].toInt() and 0xFF)
                    var e = s + 12 + pil
                    val tope = s + 3 + largo - 4
                    if (tope > fin) return null // tabla partida en varios paquetes: no se arriesga
                    while (e + 5 <= tope) {
                        val tipo = b[e].toInt() and 0xFF
                        val il = ((b[e + 3].toInt() and 0x0F) shl 8) or (b[e + 4].toInt() and 0xFF)
                        var d = e + 5
                        val dfin = minOf(d + il, tope)
                        var dts = false
                        var truehd = false
                        while (d + 2 <= dfin) {
                            val tag = b[d].toInt() and 0xFF
                            if (tag == 0x7B) dts = true
                            if (tag == 0x05 && d + 6 <= dfin &&
                                String(b, d + 2, 4, Charsets.ISO_8859_1) == "mlpa") truehd = true
                            d += 2 + (b[d + 1].toInt() and 0xFF)
                        }
                        when {
                            tipo == 0x03 || tipo == 0x04 -> return "el canal lleva audio MPEG (MP2)"
                            tipo == 0x82 || tipo == 0x85 || tipo == 0x86 || dts -> return "el canal lleva audio DTS"
                            tipo == 0x83 || truehd -> return "el canal lleva audio TrueHD"
                            tipo == 0xEA -> return "el canal lleva vídeo VC-1"
                        }
                        e += 5 + il
                    }
                    return null // PMT leída y todo en orden
                }
            }
            pos += 188
        }
        return null
    }
}
