package com.aurora.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Lector de listas IPTV M3U / M3U8 (también vale la URL get.php de Xtream con type=m3u_plus). */
object M3u {
    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    suspend fun load(url: String): List<M3uChannel> = withContext(Dispatchers.IO) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 60000
        conn.setRequestProperty("User-Agent", "AuroraTV")
        try {
            parse(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    fun parse(text: String): List<M3uChannel> {
        val out = ArrayList<M3uChannel>()
        var name = ""
        var group = "Sin grupo"
        var logo: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                val attrs = attr.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }
                group = attrs["group-title"]?.ifBlank { null } ?: "Sin grupo"
                logo = attrs["tvg-logo"]?.ifBlank { null }
                name = line.substringAfterLast(",", "").trim().ifBlank { attrs["tvg-name"] ?: "Canal" }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                if (name.isNotBlank()) out.add(M3uChannel(name, line, group, logo))
                name = ""
                logo = null
            }
        }
        return out
    }
}
