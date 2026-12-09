package com.aurora.tv

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Todo lo que tiene que ver con el fichero de un libro: traerlo del servidor, abrirlo y
 * mirar dentro. Lo usan la ficha (para la sinopsis) y el lector (para leerlo), y los dos
 * comparten la misma copia guardada, así que el libro se baja UNA vez.
 */
object Libro {

    /** La copia local del libro, bajándola del servidor si todavía no está. */
    suspend fun fichero(ctx: Context, prefs: Prefs, id: String, extension: String): File =
        withContext(Dispatchers.IO) {
            val ext = extension.lowercase().ifBlank { "bin" }
            val destino = File(ctx.cacheDir, "libros/$id.$ext")
            destino.parentFile?.mkdirs()
            if (destino.exists() && destino.length() > 0) return@withContext destino

            val api = JellyfinApi(prefs)
            var ultimoCodigo = 0
            var ultimoTexto = ""
            // Primero la vía de biblioteca (la que usa Moonfin) y después la de descarga, que
            // exige en Jellyfin el permiso de descargar contenido y por eso contestaba 403.
            for (url in api.fileUrls(id)) {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "AURA/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Authorization", api.cabeceraAuth())
                    setRequestProperty("X-Emby-Authorization", api.cabeceraAuth())
                }
                val codigo = runCatching { conn.responseCode }.getOrDefault(0)
                if (codigo in 200..299) {
                    conn.inputStream.use { e -> FileOutputStream(destino).use { s -> e.copyTo(s) } }
                    conn.disconnect()
                    if (destino.length() == 0L) throw IllegalStateException("El fichero del libro ha llegado vacío.")
                    return@withContext destino
                }
                ultimoCodigo = codigo
                ultimoTexto = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                conn.disconnect()
            }
            destino.delete()
            throw IllegalStateException(explicacion(ultimoCodigo, ultimoTexto))
        }

    /** El error en cristiano, diciendo qué hay que tocar en el servidor cuando toca. */
    fun explicacion(codigo: Int, texto: String): String = when (codigo) {
        403 -> "El servidor no deja traer este libro (403).\n\n" +
            "En Jellyfin, Panel de control → Usuarios → tu usuario → Perfil, hay que marcar " +
            "«Permitir la descarga de contenido multimedia».\n\n" +
            "AURA lo intenta primero por la vía de biblioteca, que no pide ese permiso; si aun " +
            "así contesta 403, es que el usuario tampoco tiene acceso a la biblioteca de libros."
        401 -> "La sesión ha caducado. Sal y vuelve a entrar en AURA."
        404 -> "El servidor no encuentra el fichero de este libro.\n\n" +
            "Suele pasar cuando el fichero se movió o se borró y la biblioteca no se ha vuelto a escanear."
        0 -> "No se ha podido conectar con el servidor."
        else -> "No se ha podido traer el libro. El servidor contestó $codigo. " + texto.take(160)
    }

    /** Descomprime el EPUB en una carpeta propia (y la reaprovecha si ya estaba). */
    fun descomprimir(ctx: Context, epub: File, id: String): File? = runCatching {
        val destino = File(ctx.cacheDir, "libros/${id}_abierto")
        if (destino.exists() && (destino.listFiles()?.isNotEmpty() == true)) return@runCatching destino
        destino.mkdirs()
        ZipInputStream(epub.inputStream().buffered()).use { zip ->
            while (true) {
                val entrada = zip.nextEntry ?: break
                if (entrada.isDirectory) continue
                // Nada de salirse de la carpeta (los zip pueden traer rutas con ..)
                val salida = File(destino, entrada.name).canonicalFile
                if (!salida.path.startsWith(destino.canonicalFile.path)) continue
                salida.parentFile?.mkdirs()
                FileOutputStream(salida).use { f -> zip.copyTo(f) }
            }
        }
        destino
    }.getOrNull()

    /**
     * La sinopsis que trae el propio EPUB en su ficha interna (`dc:description`).
     *
     * Muchos libros no tienen sinopsis en Jellyfin porque el servidor no la rellena al
     * escanear, pero el EPUB sí la lleva dentro. Se usa solo cuando el servidor no da ninguna.
     */
    suspend fun sinopsisDelFichero(ctx: Context, prefs: Prefs, id: String, extension: String): String =
        withContext(Dispatchers.IO) {
            if (!extension.equals("epub", true)) return@withContext ""
            val f = runCatching { fichero(ctx, prefs, id, extension) }.getOrNull() ?: return@withContext ""
            val carpeta = descomprimir(ctx, f, id) ?: return@withContext ""
            val opf = carpeta.walkTopDown().filter { it.isFile }.firstOrNull { it.name.endsWith(".opf", true) }
                ?: return@withContext ""
            val texto = runCatching { opf.readText() }.getOrDefault("")
            val bruto = Regex("""<dc:description[^>]*>([\s\S]*?)</dc:description>""", RegexOption.IGNORE_CASE)
                .find(texto)?.groupValues?.get(1)
                ?: Regex("""<description[^>]*>([\s\S]*?)</description>""", RegexOption.IGNORE_CASE)
                    .find(texto)?.groupValues?.get(1)
                ?: return@withContext ""
            limpiar(bruto)
        }

    /** Quita las etiquetas y los escapes que traen las sinopsis dentro del EPUB. */
    private fun limpiar(s: String): String = s
        .replace("<![CDATA[", "").replace("]]>", "")
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n\n")
        .replace(Regex("<[^>]*>"), " ")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}
