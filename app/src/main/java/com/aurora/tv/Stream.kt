package com.aurora.tv

/**
 * Las dos formas de pedir el mismo canal al panel y en qué orden probarlas.
 *
 * - `.m3u8` (HLS): lista de trozos. Arranca antes, aguanta mejor los bajones de red y es lo que
 *   pide Aurora de primeras.
 * - `.ts`: el flujo continuo tal como sale del canal. Conserva TODAS las pistas de audio (varios
 *   idiomas, 5.1) y los subtítulos del propio canal, que la lista HLS del panel pierde.
 *
 * Si la lista HLS no arranca —o el aparato no puede con lo que trae— se pasa al `.ts` sin preguntar
 * y sin volver a la pantalla anterior. Nunca se le pide al servidor que convierta nada.
 */
object Stream {

    /** Direcciones de canal del panel: …/live/usuario/clave/1234.ts | .m3u8 (la extensión es opcional). */
    private val CANAL = Regex("""^(.*?/\d+)(\.(?:m3u8|ts))?(\?.*)?$""", RegexOption.IGNORE_CASE)

    /** ¿Es la dirección de un canal en directo del panel (y no un fichero de la biblioteca)? */
    fun esCanal(url: String): Boolean {
        val m = CANAL.matchEntire(url.trim()) ?: return false
        val ext = m.groupValues[2].lowercase()
        // Un fichero de película de Jellyfin lleva /Videos/<id>/stream… : no encaja con /<número>[.ts|.m3u8]
        return ext == ".ts" || ext == ".m3u8" || url.contains("/live/", ignoreCase = true)
    }

    /** La misma dirección con otra extensión; null si no se puede cambiar. */
    fun con(url: String, ext: String): String? {
        val m = CANAL.matchEntire(url.trim()) ?: return null
        val base = m.groupValues[1]
        val query = m.groupValues[3]
        return "$base.$ext$query"
    }

    /**
     * El orden en que se va a intentar un canal. Con `hlsPrimero` (lo normal) sale
     * [lista HLS, flujo TS]; para una película o cualquier otra dirección, solo ella.
     */
    fun intentos(url: String, hlsPrimero: Boolean = true, soloTs: Boolean = false): List<String> {
        if (!esCanal(url)) return listOf(url)
        val hls = con(url, "m3u8")
        val ts = con(url, "ts")
        if (hls == null || ts == null) return listOf(url)
        if (soloTs) return listOf(ts)
        return if (hlsPrimero) listOf(hls, ts) else listOf(ts, hls)
    }

    /** Nombre corto para los avisos y el registro. */
    fun formato(url: String): String = when {
        url.contains(".m3u8", true) -> "HLS"
        url.contains(".ts", true) -> "TS"
        else -> "directo"
    }
}
