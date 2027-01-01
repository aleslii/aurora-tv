package com.aurora.tv

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiException(val code: Int, message: String) : IOException(message)

/**
 * Cliente mínimo de la API de Jellyfin.
 * IMPORTANTE: nunca pide transcodificar. Solo reproducción directa (static=true).
 */
class JellyfinApi(private val prefs: Prefs) {

    companion object {
        /** Qué contestó el servidor al último aviso de reproducción (se enseña en «Información»). */
        @Volatile var ultimoInforme = "ninguno todavía"
    }

    private fun apunta(que: String, r: Result<*>) {
        ultimoInforme = r.fold({ "$que: aceptado" }, { "$que: RECHAZADO · ${it.message ?: it.javaClass.simpleName}".take(160) })
    }

    /**
     * Cómo ve el servidor a este aparato ahora mismo: lo mismo que enseña su panel de control en
     * «Dispositivos activos». Sirve para saber si el fallo está en el aviso o en el servidor.
     */
    suspend fun loQueVeElServidor(): String = runCatching {
        val a = JSONArray(call("GET", "/Sessions?deviceId=${enc(prefs.deviceId)}"))
        if (a.length() == 0) return@runCatching "no tiene ninguna sesión de este aparato"
        (0 until a.length()).joinToString(" | ") { i ->
            val s = a.getJSONObject(i)
            val viendo = s.optJSONObject("NowPlayingItem")?.optString("Name")
            val modo = s.optJSONObject("PlayState")?.optString("PlayMethod").orEmpty()
            "${s.optString("Client")} ${s.optString("ApplicationVersion")}: " +
                (if (viendo != null) "viendo «$viendo» $modo" else "sin nada puesto") +
                (if (s.optBoolean("IsActive", true)) "" else " (inactiva)")
        }
    }.getOrElse { "no se pudo preguntar · ${it.message ?: it.javaClass.simpleName}".take(160) }

    private val server get() = prefs.server
    private val token get() = prefs.token
    private val userId get() = prefs.userId

    private fun authHeader(): String {
        val dev = (Build.MANUFACTURER + " " + Build.MODEL).replace("\"", "")
        val base = "MediaBrowser Client=\"AURA\", Device=\"$dev\", DeviceId=\"${prefs.deviceId}\", Version=\"${BuildConfig.VERSION_NAME}\""
        return if (token.isNotBlank()) "$base, Token=\"$token\"" else base
    }

    /**
     * Al encender la VPN (o al cambiar de wifi a datos) la red tarda unos segundos en quedar lista y
     * el primer intento fallaba con «Unable to resolve host». Además Android recuerda ~10 s que ese
     * nombre «no existe», así que reintentar enseguida volvía a fallar aunque la red ya estuviera bien.
     * Ahora: hasta 4 reintentos (1,5 · 3 · 5 · 8 s) y, desde el segundo intento, la conexión se abre
     * por la red activa (la VPN), que resuelve el nombre de nuevo sin ese recuerdo.
     * Los errores que contesta el servidor (401, 403…) no se repiten.
     */
    private suspend fun call(method: String, path: String, body: String? = null): String {
        val esperas = longArrayOf(1500, 3000, 5000, 8000)
        for (i in 0..esperas.size) {
            try {
                return llamada(method, path, body, porRedActiva = i > 0)
            } catch (e: java.io.IOException) {
                if (!esDeRed(e, method) || i == esperas.size) throw traduce(e)
                kotlinx.coroutines.delay(esperas[i])
            }
        }
        error("inalcanzable")
    }

    private fun esDeRed(e: java.io.IOException, method: String) =
        e !is ApiException && (e is java.net.UnknownHostException || e is java.net.ConnectException ||
            e is java.net.NoRouteToHostException || e is javax.net.ssl.SSLException ||
            (e is java.net.SocketTimeoutException && method == "GET"))

    /** El error de red en castellano, en vez del texto de Android en inglés. */
    private fun traduce(e: java.io.IOException): java.io.IOException = when (e) {
        is ApiException -> e
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.NoRouteToHostException ->
            java.io.IOException("No se puede llegar al servidor. Si acabas de encender la VPN, espera unos segundos y pulsa «Reintentar».", e)
        is java.net.SocketTimeoutException -> java.io.IOException("El servidor tarda demasiado en contestar. Pulsa «Reintentar».", e)
        else -> e
    }

    /** Abre la conexión; con [porRedActiva], por la red que Android tiene activa (la VPN si está puesta). */
    private fun abre(url: String, porRedActiva: Boolean): HttpURLConnection {
        if (porRedActiva) {
            runCatching {
                val cm = prefs.appContext.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                cm.activeNetwork?.let { return it.openConnection(URL(url)) as HttpURLConnection }
            }
        }
        return URL(url).openConnection() as HttpURLConnection
    }

    private suspend fun llamada(method: String, path: String, body: String? = null, porRedActiva: Boolean = false): String = withContext(Dispatchers.IO) {
        val conn = abre(server + path, porRedActiva)
        try {
            conn.requestMethod = method
            conn.connectTimeout = 10000
            conn.readTimeout = 20000
            conn.setRequestProperty("Authorization", authHeader())
            conn.setRequestProperty("X-Emby-Authorization", authHeader())
            conn.setRequestProperty("Accept", "application/json")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ApiException(code, mensajeError(code, text))
            text
        } finally {
            conn.disconnect()
        }
    }

    private fun mensajeError(code: Int, text: String) = when (code) {
        401 -> "Usuario o contraseña incorrectos, o la sesión ha caducado."
        // En el 403 se enseña lo que dice el servidor: es lo que explica por qué rechaza
        403 -> "El servidor no permite esta acción a tu usuario (403)." + razon(text)
        404 -> "No se encuentra en el servidor."
        else -> "Error $code del servidor ${text.take(120)}"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** El texto que manda el servidor con el error, limpio de etiquetas y recortado. */
    private fun razon(text: String): String {
        val limpio = text.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim()
        return if (limpio.isBlank()) "" else "\n\nEl servidor dice: $limpio".take(300)
    }

    // ---------------------------------------------------------------- sesión
    /** Comprueba que la dirección es un servidor Jellyfin. Devuelve su nombre. */
    suspend fun ping(url: String): String {
        val esperas = longArrayOf(1500, 3000, 5000, 8000)
        for (i in 0..esperas.size) {
            try {
                return ping1(url, i > 0)
            } catch (e: java.io.IOException) {
                if (!esDeRed(e, "GET") || i == esperas.size) throw traduce(e)
                kotlinx.coroutines.delay(esperas[i])
            }
        }
        error("inalcanzable")
    }

    private suspend fun ping1(url: String, porRedActiva: Boolean): String = withContext(Dispatchers.IO) {
        val conn = abre(url.trimEnd('/') + "/System/Info/Public", porRedActiva)
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        try {
            if (conn.responseCode != 200) throw ApiException(conn.responseCode, "No responde como servidor Jellyfin")
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optString("ServerName", "Jellyfin")
        } finally {
            conn.disconnect()
        }
    }

    suspend fun login(user: String, pass: String) {
        val body = JSONObject().put("Username", user).put("Pw", pass).toString()
        val j = try {
            JSONObject(call("POST", "/Users/AuthenticateByName", body))
        } catch (e: ApiException) {
            if (e.code == 403) throw ApiException(403, buildString {
                append("Jellyfin ha rechazado la entrada de este usuario (403).")
                e.message?.let { m -> if (m.contains("dice:")) append("\n\n" + m.substringAfter("El servidor no permite esta acción a tu usuario (403).").trim()) }
                append("\n\nSuele ser una de estas tres, en Panel de control → Usuarios → $user:")
                append("\n• Perfil: «Permitir conexiones remotas a este servidor» desactivado.")
                append("\n• Acceso: «Permitir el acceso desde todos los dispositivos» desactivado (este aparato es nuevo).")
                append("\n• El usuario está desactivado o la cuenta ha caducado.")
                append("\n\nIdentificador del aparato (solo para soporte, no sirve para entrar): ${prefs.deviceCode}")
            })
            throw e
        }
        prefs.token = j.getString("AccessToken")
        prefs.userId = j.getJSONObject("User").getString("Id")
        prefs.userName = j.getJSONObject("User").optString("Name", user)
    }

    // ---------------------------------------------------------------- biblioteca
    private fun parseItem(o: JSONObject): Item {
        val tags = o.optJSONObject("ImageTags")
        val backs = o.optJSONArray("BackdropImageTags")
        val ud = o.optJSONObject("UserData")
        val genres = o.optJSONArray("Genres")
        return Item(
            id = o.getString("Id"),
            name = o.optString("Name", ""),
            type = o.optString("Type", ""),
            year = if (o.has("ProductionYear")) o.optInt("ProductionYear") else null,
            overview = o.optString("Overview", ""),
            imageTag = tags?.optString("Primary", null),
            backdropTag = if (backs != null && backs.length() > 0) backs.optString(0) else null,
            seriesName = o.optString("SeriesName", "").ifBlank { null },
            indexNumber = if (o.has("IndexNumber")) o.optInt("IndexNumber") else null,
            parentIndexNumber = if (o.has("ParentIndexNumber")) o.optInt("ParentIndexNumber") else null,
            runTimeTicks = if (o.has("RunTimeTicks")) o.optLong("RunTimeTicks") else null,
            officialRating = o.optString("OfficialRating", "").ifBlank { null },
            communityRating = if (o.has("CommunityRating")) o.optDouble("CommunityRating") else null,
            channelNumber = o.optString("ChannelNumber", "").ifBlank { null },
            container = o.optString("Container", "").ifBlank { null },
            genres = if (genres != null) (0 until genres.length()).map { genres.optString(it) } else emptyList(),
            dateCreated = o.optString("DateCreated", "").ifBlank { null },
            resumeTicks = ud?.optLong("PlaybackPositionTicks", 0L) ?: 0L,
            played = ud?.optBoolean("Played", false) ?: false,
            favorite = ud?.optBoolean("IsFavorite", false) ?: false,
            collectionType = o.optString("CollectionType", "").ifBlank { null },
            isFolder = o.optBoolean("IsFolder", false),
            childCount = if (o.has("ChildCount")) o.optInt("ChildCount") else null,
            imageAspect = if (o.has("PrimaryImageAspectRatio")) o.optDouble("PrimaryImageAspectRatio") else null,
            seriesId = o.optString("SeriesId", "").ifBlank { null },
            seriesImageTag = o.optString("SeriesPrimaryImageTag", "").ifBlank { null },
            sinVer = ud?.let { if (it.has("UnplayedItemCount")) it.optInt("UnplayedItemCount") else null },
            parentId = o.optString("ParentId", "").ifBlank { null }
        )
    }

    private fun parseItems(text: String): List<Item> {
        val t = text.trim()
        val arr: JSONArray = if (t.startsWith("[")) JSONArray(t) else JSONObject(t).optJSONArray("Items") ?: JSONArray()
        return (0 until arr.length()).map { parseItem(arr.getJSONObject(it)) }
    }

    private val fields = "Overview,Genres,ProductionYear,OfficialRating,CommunityRating,RunTimeTicks,Container,PrimaryImageAspectRatio,ChildCount,DateCreated"

    suspend fun items(types: String, sort: String = "SortName", order: String = "Ascending", limit: Int = 300, search: String? = null): List<Item> {
        var q = "/Users/$userId/Items?Recursive=true&IncludeItemTypes=$types&SortBy=$sort&SortOrder=$order&Limit=$limit&Fields=$fields&ImageTypeLimit=1&EnableTotalRecordCount=false"
        if (!search.isNullOrBlank()) q += "&SearchTerm=" + enc(search)
        return parseItems(call("GET", q))
    }

    suspend fun latest(types: String): List<Item> = items(types, "DateCreated", "Descending", 30)

    /** Bibliotecas del usuario (las mismas que ve en Jellyfin, en su orden). */
    suspend fun views(): List<Item> = parseItems(call("GET", "/Users/$userId/Views?Fields=$fields"))

    /**
     * Contenido directo de una carpeta o biblioteca. El orden lo decide el SERVIDOR, con los
     * mismos nombres que usa Jellyfin (SortName, DateCreated, PremiereDate…), para que AURA
     * coloque exactamente igual que la web y las apps oficiales.
     */
    /** Un solo elemento (para completar lo que el reproductor no recibió: nombre, categoría…). */
    suspend fun item(id: String): Item? = runCatching {
        parseItem(JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=$fields")))
    }.getOrNull()

    suspend fun children(parentId: String, limit: Int = 2000, sortBy: String = "SortName", desc: Boolean = false): List<Item> =
        parseItems(call("GET", "/Users/$userId/Items?ParentId=$parentId&SortBy=$sortBy&SortOrder=${orden(desc)}&Limit=$limit&Fields=$fields&ImageTypeLimit=1&EnableTotalRecordCount=false"))
            .sortedWith(compareByDescending<Item> { it.isBrowsable })

    /** Todo lo que hay dentro (sin carpetas), opcionalmente de unos tipos concretos. */
    suspend fun descendants(parentId: String, types: String? = null, limit: Int = 3000, sortBy: String = "SortName", desc: Boolean = false): List<Item> {
        var q = "/Users/$userId/Items?ParentId=$parentId&Recursive=true&IsFolder=false&SortBy=$sortBy&SortOrder=${orden(desc)}&Limit=$limit&Fields=$fields&ImageTypeLimit=1&EnableTotalRecordCount=false"
        if (types != null) q = q.replace("&IsFolder=false", "") + "&IncludeItemTypes=$types"
        return parseItems(call("GET", q))
    }

    private fun orden(desc: Boolean) = if (desc) "Descending" else "Ascending"

    /** Recién añadido en una biblioteca (igual que la pantalla de inicio de Jellyfin). */
    /**
     * Lo último que ha entrado en una biblioteca. `GroupItems=true` es lo que hace la web de
     * Jellyfin: en series no enseña episodios sueltos (que muchas veces no tienen carátula),
     * sino la SERIE con su póster, que es lo que se espera ver.
     */
    suspend fun latestIn(parentId: String, limit: Int = 24): List<Item> =
        parseItems(call("GET", "/Users/$userId/Items/Latest?ParentId=$parentId&Limit=$limit&GroupItems=true&Fields=$fields&ImageTypeLimit=1"))
            .distinctBy { it.id }

    /**
     * Siguiente episodio DE LAS SERIES QUE SE ESTÁN VIENDO. Con `DisableFirstEpisode=true` no
     * se cuelan series que no se han empezado nunca, que era lo que no cuadraba.
     */
    suspend fun nextUp(): List<Item> =
        parseItems(call("GET", "/Shows/NextUp?userId=$userId&Limit=20&DisableFirstEpisode=true&EnableRewatching=false&EnableTotalRecordCount=false&Fields=$fields"))

    suspend fun resume(): List<Item> =
        parseItems(call("GET", "/Users/$userId/Items/Resume?Limit=20&MediaTypes=Video&Fields=$fields"))

    suspend fun seasons(seriesId: String): List<Item> =
        parseItems(call("GET", "/Shows/$seriesId/Seasons?userId=$userId&Fields=$fields"))

    suspend fun episodes(seriesId: String, seasonId: String): List<Item> =
        parseItems(call("GET", "/Shows/$seriesId/Episodes?userId=$userId&seasonId=$seasonId&Fields=$fields"))

    /** El episodio dado y el que le sigue, aunque esté en la temporada siguiente. */
    suspend fun episodiosDesde(seriesId: String, id: String): List<Item> =
        parseItems(call("GET", "/Shows/$seriesId/Episodes?userId=$userId&StartItemId=$id&Limit=2&Fields=$fields"))

    /** Intro, créditos, resumen… si el servidor los tiene marcados; si no, lista vacía. */
    suspend fun tramos(id: String): List<Tramo> = runCatching {
        val a = JSONObject(call("GET", "/MediaSegments/$id")).optJSONArray("Items") ?: return@runCatching emptyList()
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val ini = o.optLong("StartTicks", -1) / 10_000
            val fin = o.optLong("EndTicks", -1) / 10_000
            if (ini < 0 || fin <= ini) null else Tramo(o.optString("Type"), ini, fin)
        }
    }.getOrDefault(emptyList())

    /** Las miniaturas de avance del vídeo, si el servidor las ha generado (se coge el ancho más cercano a 320). */
    suspend fun trickplay(id: String): Trick? = runCatching {
        val t = JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=Trickplay")).optJSONObject("Trickplay") ?: return@runCatching null
        val porFuente = t.keys().asSequence().mapNotNull { t.optJSONObject(it) }.firstOrNull() ?: return@runCatching null
        val o = porFuente.keys().asSequence().mapNotNull { porFuente.optJSONObject(it) }
            .minByOrNull { kotlin.math.abs(it.optInt("Width", 0) - 320) } ?: return@runCatching null
        val tr = Trick(
            o.optInt("Width"), o.optInt("Height"), o.optInt("TileWidth"), o.optInt("TileHeight"),
            o.optInt("ThumbnailCount"), o.optLong("Interval")
        )
        if (tr.ancho <= 0 || tr.alto <= 0 || tr.columnas <= 0 || tr.filas <= 0 || tr.total <= 0 || tr.intervaloMs <= 0) null else tr
    }.getOrNull()

    /** Dirección de una hoja de miniaturas, con «%d» donde va el número de hoja. */
    fun trickplayBase(id: String, ancho: Int): String = "$server/Videos/$id/Trickplay/$ancho/%d.jpg?api_key=$token"

    suspend fun liveChannels(): List<Item> =
        parseItems(call("GET", "/LiveTv/Channels?userId=$userId&EnableImages=true&SortBy=SortName&Limit=1000"))

    suspend fun search(text: String): List<Item> = items("Movie,Series,Episode,Book,TvChannel,Video,BoxSet", search = text, limit = 100)

    fun imageUrl(id: String, tag: String?, type: String = "Primary", height: Int = 450): String? =
        if (tag == null) null else "$server/Items/$id/Images/$type?tag=$tag&maxHeight=$height&quality=90"

    fun backdropUrl(item: Item): String? = imageUrl(item.id, item.backdropTag, "Backdrop", 1080)

    /**
     * Las direcciones por las que se puede traer el fichero original de un libro, en orden.
     *
     * La primera, `/Items/{id}/File`, es la que usa Moonfin (es `getFile` del SDK de Jellyfin):
     * se trata como una lectura normal de la biblioteca. La segunda, `/Items/{id}/Download`,
     * SOLO funciona si el usuario tiene activado en Jellyfin el permiso de descargar contenido,
     * y es la que daba 403. Se prueban las dos y se deja la que conteste.
     */
    fun fileUrls(id: String): List<String> = listOf(
        "$server/Items/$id/File?api_key=$token",
        "$server/Items/$id/Download?api_key=$token"
    )

    /** Descarga directa del fichero (libros). */
    fun downloadUrl(id: String): String = fileUrls(id).first()

    /** La cabecera de autorización, para quien tenga que descargar por su cuenta (el lector). */
    fun cabeceraAuth(): String = "MediaBrowser Token=\"$token\""

    // ---------------------------------------------------------------- reproducción (solo directa)
    /**
     * Pide al servidor la información de la fuente con un perfil que SOLO admite reproducción directa:
     * sin perfiles de transcodificación y con la transcodificación y la copia de flujos desactivadas.
     */
    suspend fun playbackInfo(itemId: String): MediaSource {
        val profile = JSONObject()
            .put("Name", "AURA - solo directo")
            .put("MaxStreamingBitrate", 1_000_000_000)
            .put("MaxStaticBitrate", 1_000_000_000)
            .put("DirectPlayProfiles", JSONArray().put(JSONObject().put("Type", "Video")).put(JSONObject().put("Type", "Audio")))
            .put("TranscodingProfiles", JSONArray())
            .put("SubtitleProfiles", JSONArray()
                .put(JSONObject().put("Format", "srt").put("Method", "External"))
                .put(JSONObject().put("Format", "ass").put("Method", "Embed"))
                .put(JSONObject().put("Format", "pgssub").put("Method", "Embed"))
                .put(JSONObject().put("Format", "subrip").put("Method", "Embed")))
        val body = JSONObject()
            .put("UserId", userId)
            .put("DeviceProfile", profile)
            .put("EnableDirectPlay", true)
            .put("EnableDirectStream", false)
            .put("EnableTranscoding", false)
            .put("AllowVideoStreamCopy", false)
            .put("AllowAudioStreamCopy", false)
            .put("AutoOpenLiveStream", true)
            .put("MaxStreamingBitrate", 1_000_000_000)
        val j = JSONObject(call("POST", "/Items/$itemId/PlaybackInfo?userId=$userId", body.toString()))
        val sources = j.optJSONArray("MediaSources") ?: throw ApiException(0, "El servidor no ha devuelto ninguna fuente")
        if (sources.length() == 0) throw ApiException(0, "El servidor no ha devuelto ninguna fuente")
        val s = sources.getJSONObject(0)
        val streams = s.optJSONArray("MediaStreams") ?: JSONArray()
        var video: JSONObject? = null
        var audio: JSONObject? = null
        val defAudio = if (s.has("DefaultAudioStreamIndex")) s.optInt("DefaultAudioStreamIndex") else -1
        for (i in 0 until streams.length()) {
            val st = streams.getJSONObject(i)
            when (st.optString("Type")) {
                "Video" -> if (video == null) video = st
                "Audio" -> if (audio == null || st.optInt("Index") == defAudio) audio = st
            }
        }
        return MediaSource(
            id = s.optString("Id", itemId),
            container = s.optString("Container", "").ifBlank { null },
            path = s.optString("Path", "").ifBlank { null },
            protocol = s.optString("Protocol", "").ifBlank { null },
            supportsDirectPlay = s.optBoolean("SupportsDirectPlay", false),
            liveStreamId = s.optString("LiveStreamId", "").ifBlank { null },
            bitrate = if (s.has("Bitrate")) s.optLong("Bitrate") else null,
            videoCodec = video?.optString("Codec", "")?.ifBlank { null },
            width = video?.let { if (it.has("Width")) it.optInt("Width") else null },
            height = video?.let { if (it.has("Height")) it.optInt("Height") else null },
            frameRate = video?.let { v -> if (v.has("RealFrameRate")) v.optDouble("RealFrameRate") else if (v.has("AverageFrameRate")) v.optDouble("AverageFrameRate") else null },
            videoRangeType = video?.optString("VideoRangeType", "")?.ifBlank { null },
            bitDepth = video?.let { if (it.has("BitDepth")) it.optInt("BitDepth") else null },
            audioCodec = audio?.optString("Codec", "")?.ifBlank { null },
            audioChannels = audio?.let { if (it.has("Channels")) it.optInt("Channels") else null },
            audioProfile = audio?.optString("Profile", "")?.ifBlank { null },
            playSessionId = j.optString("PlaySessionId", "").ifBlank { null },
            audioIndex = audio?.let { if (it.has("Index")) it.optInt("Index") else null },
            size = j.optLong("Size", 0L).takeIf { it > 0 },
            name = j.optString("Name", "").ifBlank { null }
        )
    }

    /** URL de reproducción directa del fichero original (static=true: el servidor no toca el vídeo). */
    fun directStreamUrl(itemId: String, ms: MediaSource): String {
        var u = "$server/Videos/$itemId/stream?static=true&mediaSourceId=${enc(ms.id)}&deviceId=${enc(prefs.deviceId)}&api_key=$token"
        if (ms.liveStreamId != null) u += "&liveStreamId=" + enc(ms.liveStreamId)
        if (ms.playSessionId != null) u += "&playSessionId=" + enc(ms.playSessionId)
        return u
    }

    // ---------------------------------------------------------------- informe de reproducción (para «seguir viendo»)
    /**
     * El informe completo, como lo mandan las apps oficiales: con él el servidor enseña en su panel
     * («Dispositivos activos») qué se está viendo en AURA, por dónde va y que es reproducción directa.
     */
    private fun informe(itemId: String, ms: MediaSource, positionMs: Long, paused: Boolean): JSONObject {
        val b = JSONObject()
            .put("ItemId", itemId).put("MediaSourceId", ms.id)
            .put("PlayMethod", "DirectPlay").put("CanSeek", true)
            .put("PositionTicks", positionMs * 10_000).put("IsPaused", paused).put("IsMuted", false)
            .put("VolumeLevel", 100).put("RepeatMode", "RepeatNone").put("PlaybackOrder", "Default")
        if (ms.playSessionId != null) b.put("PlaySessionId", ms.playSessionId)
        if (ms.liveStreamId != null) b.put("LiveStreamId", ms.liveStreamId)
        if (ms.audioIndex != null) b.put("AudioStreamIndex", ms.audioIndex)
        return b
    }

    /** Cierra la sesión EN EL SERVIDOR (si no, sigue contando como una pantalla abierta). */
    suspend fun cierraSesion() = runCatching { call("POST", "/Sessions/Logout", "") }

    /** Le dice al servidor qué sabe hacer este aparato (así sale bien en su lista de dispositivos). */
    suspend fun anunciaElAparato() = runCatching {
        call("POST", "/Sessions/Capabilities/Full", JSONObject()
            .put("PlayableMediaTypes", JSONArray().put("Video").put("Audio"))
            .put("SupportedCommands", JSONArray().put("DisplayMessage"))
            .put("SupportsMediaControl", false)
            .put("SupportsPersistentIdentifier", true).toString())
    }

    suspend fun reportStart(itemId: String, ms: MediaSource, positionMs: Long = 0) = runCatching {
        call("POST", "/Sessions/Playing", informe(itemId, ms, positionMs, false).toString())
    }.also { apunta("inicio", it) }

    suspend fun reportProgress(itemId: String, ms: MediaSource, positionMs: Long, paused: Boolean) = runCatching {
        call("POST", "/Sessions/Playing/Progress", informe(itemId, ms, positionMs, paused).put("EventName", "TimeUpdate").toString())
    }.also { apunta("avance", it) }

    /** Se ha salido de un canal antes de que diera imagen: el servidor no debe mandar luego el
     *  rótulo de «no se pudo abrir» por un canal que ya no se está mirando. */
    suspend fun dejoElCanal() = runCatching { call("POST", "/AuroraTv/Left", "{}") }

    suspend fun reportStop(itemId: String, ms: MediaSource, positionMs: Long) = runCatching {
        val b = JSONObject().put("ItemId", itemId).put("MediaSourceId", ms.id).put("PositionTicks", positionMs * 10_000)
        if (ms.liveStreamId != null) b.put("LiveStreamId", ms.liveStreamId)
        if (ms.playSessionId != null) b.put("PlaySessionId", ms.playSessionId)
        call("POST", "/Sessions/Playing/Stopped", b.toString())
    }

    // ---------------------------------------------------------------- lo que el usuario tiene puesto
    /**
     * Ajustes del propio usuario en Jellyfin: en qué orden quiere sus bibliotecas y cuáles no
     * quiere ver en Inicio ni en «Recién añadido». Es lo que hace que AURA se vea como él lo
     * tiene puesto y no como a la app le parezca.
     */
    data class AjustesUsuario(
        val ordenBibliotecas: List<String> = emptyList(),
        val ocultasEnInicio: Set<String> = emptySet(),
        val fueraDeRecien: Set<String> = emptySet()
    )

    suspend fun ajustesUsuario(): AjustesUsuario = runCatching {
        val c = JSONObject(call("GET", "/Users/$userId")).optJSONObject("Configuration") ?: return@runCatching AjustesUsuario()
        fun lista(k: String): List<String> {
            val a = c.optJSONArray(k) ?: return emptyList()
            return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
        }
        AjustesUsuario(lista("OrderedViews"), lista("MyMediaExcludes").toSet(), lista("LatestItemsExcludes").toSet())
    }.getOrDefault(AjustesUsuario())

    // ---------------------------------------------------------------- listas de reproducción
    /** Las listas del usuario (la biblioteca «Listas de reproducción» de Jellyfin). */
    suspend fun listas(): List<Item> = runCatching {
        val vista = views().firstOrNull { it.collectionType == "playlists" } ?: return@runCatching emptyList()
        children(vista.id)
    }.getOrDefault(emptyList())

    /** Crea una lista con un primer elemento dentro y devuelve su identificador. */
    suspend fun crearLista(nombre: String, primerElemento: String? = null): String {
        val body = JSONObject()
            .put("Name", nombre)
            .put("UserId", userId)
            .put("MediaType", "Video")
            .apply { if (primerElemento != null) put("Ids", JSONArray().put(primerElemento)) }
            .toString()
        return JSONObject(call("POST", "/Playlists", body)).optString("Id", "")
    }

    suspend fun aniadirALista(listaId: String, itemId: String) {
        call("POST", "/Playlists/$listaId/Items?Ids=$itemId&userId=$userId")
    }

    /**
     * Lo que hay dentro de una lista. Cada elemento trae además su «entrada» en la lista
     * (PlaylistItemId), que es lo que hay que mandar para quitarlo: el mismo título puede
     * estar varias veces, y se quita el que se eligió.
     */
    suspend fun itemsDeLista(listaId: String): List<Item> {
        val j = JSONObject(call("GET", "/Playlists/$listaId/Items?UserId=$userId&Fields=$fields"))
        val arr = j.optJSONArray("Items") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            parseItem(o).copy(entradaEnLista = o.optString("PlaylistItemId", "").ifBlank { null })
        }
    }

    /** Quita de la lista las entradas indicadas (no borra nada de la biblioteca). */
    suspend fun quitarDeLista(listaId: String, entradas: List<String>) {
        if (entradas.isEmpty()) return
        call("DELETE", "/Playlists/$listaId/Items?EntryIds=" + entradas.joinToString(","))
    }

    /** Cambia el nombre de una lista. */
    suspend fun renombrarLista(listaId: String, nombre: String) {
        call("POST", "/Playlists/$listaId", JSONObject().put("Name", nombre).toString())
    }

    /** Borra la lista entera (los títulos siguen en la biblioteca). */
    suspend fun borrarLista(listaId: String) {
        call("DELETE", "/Items/$listaId")
    }

    /** Crea una lista vacía, para poder llenarla después. */
    suspend fun crearListaVacia(nombre: String): String = crearLista(nombre, null)

    /** Marca o desmarca un título como favorito del usuario. */
    suspend fun marcarFavorito(itemId: String, si: Boolean) {
        call(if (si) "POST" else "DELETE", "/Users/$userId/FavoriteItems/$itemId")
    }

    // ---------------------------------------------------------------- devolverle al plugin lo medido
    /**
     * Le cuenta al plugin lo que el canal está emitiendo DE VERDAD, medido aquí mientras se ve.
     *
     * El plugin analiza los canales con ffprobe cada tanto (hasta 30 días), así que su ficha
     * envejece: un canal que él tiene como «H.264 / AAC» puede llevar meses emitiendo en MP2.
     * AURA, en cambio, lo mide en el momento. Con esto el plugin puede refrescar su ficha sin
     * tener que volver a analizar el canal, y los avisos y los perfiles que manda a los demás
     * aparatos dejan de salir equivocados.
     *
     * Va «a la buena de Dios»: si el plugin todavía no tiene el endpoint, se calla y ya está.
     * Nunca estorba a la reproducción.
     */
    suspend fun reportaCodecs(cuerpo: JSONObject) {
        runCatching { call("POST", "/AuroraTv/Codecs", cuerpo.toString()) }
    }

    // ---------------------------------------------------------------- pantalla de inicio del usuario
    /**
     * Las secciones de Inicio tal y como las tiene puestas el usuario en Jellyfin (Ajustes →
     * Inicio). Devuelve sus nombres en su orden: resume, nextup, latestmedia, smalllibrarytiles…
     * Si el usuario no ha tocado nada, devuelve la lista vacía y se usa el orden de siempre.
     */
    suspend fun homeSections(): List<String> = runCatching {
        val j = JSONObject(call("GET", "/DisplayPreferences/usersettings?userId=$userId&client=emby"))
        val c = j.optJSONObject("CustomPrefs") ?: return@runCatching emptyList()
        (0..6).mapNotNull { n -> c.optString("homeSection$n", "").ifBlank { null } }
            .filter { it != "none" }
    }.getOrDefault(emptyList())

    // ---------------------------------------------------------------- ficha completa
    /** Datos de la ficha que no vienen en los listados: lema, reparto, estudios y tráilers. */
    data class Ficha(
        /** La sinopsis completa, por si el listado no la traía (pasa con los libros). */
        val sinopsis: String = "",
        val tagline: String = "",
        val reparto: List<Pair<String, String>> = emptyList(),
        val direccion: List<String> = emptyList(),
        val estudios: List<String> = emptyList(),
        val trailers: List<Pair<String, String>> = emptyList()
    )

    /** Los tráileres que el servidor tiene guardados junto a la película (se ven dentro de AURA). */
    suspend fun trailersLocales(id: String): List<Item> = runCatching {
        parseItems(call("GET", "/Users/$userId/Items/$id/LocalTrailers?Fields=$fields"))
    }.getOrDefault(emptyList())

    suspend fun ficha(id: String): Ficha = runCatching {
        val j = JSONObject(call("GET", "/Users/$userId/Items/$id?Fields=Overview,Genres,People,Studios,RemoteTrailers,Taglines,ProviderIds"))
        val tag = j.optJSONArray("Taglines")?.optString(0, "") ?: ""
        val gente = j.optJSONArray("People") ?: JSONArray()
        val reparto = ArrayList<Pair<String, String>>()
        val direccion = ArrayList<String>()
        for (i in 0 until gente.length()) {
            val p = gente.getJSONObject(i)
            val nombre = p.optString("Name", "")
            when (p.optString("Type", "")) {
                "Actor" -> if (reparto.size < 12) reparto.add(nombre to p.optString("Role", ""))
                "Director" -> direccion.add(nombre)
            }
        }
        val est = j.optJSONArray("Studios") ?: JSONArray()
        val estudios = (0 until est.length()).map { est.getJSONObject(it).optString("Name", "") }.filter { it.isNotBlank() }
        val tr = j.optJSONArray("RemoteTrailers") ?: JSONArray()
        val trailers = (0 until tr.length()).map {
            val t = tr.getJSONObject(it)
            (t.optString("Name", "Tráiler").ifBlank { "Tráiler" }) to t.optString("Url", "")
        }.filter { it.second.startsWith("http") }
        Ficha(j.optString("Overview", ""), tag, reparto, direccion, estudios, trailers)
    }.getOrDefault(Ficha())

    // ---------------------------------------------------------------- plugin
    /**
     * Configuración que da el plugin en el servidor (si está instalado). De aquí sale si está
     * activada la entrada por código: `{"codigo": true, "usuarioYClave": false}`.
     */
    suspend fun pluginConfig(): JSONObject? =
        runCatching { JSONObject(call("GET", "/AuroraTv/Config")) }.getOrNull()
            ?: runCatching { JSONObject(call("GET", "/SolusTv/AppConfig")) }.getOrNull()

    /** Entrada por código: el plugin devuelve el usuario y el testigo del aparato autorizado. */
    suspend fun loginConCodigo(codigo: String) {
        val limpio = codigo.filter { it.isLetterOrDigit() }.uppercase()
        val body = JSONObject()
            .put("Code", limpio)
            .put("DeviceId", prefs.deviceId)
            .put("DeviceName", Build.MANUFACTURER + " " + Build.MODEL)
            .toString()
        val respuesta = try {
            call("POST", "/AuroraTv/Login", body)
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            // Mientras el plugin no tenga montada la entrada por código, contesta 404
            if (m.contains("404") || m.contains("405")) {
                throw IllegalStateException(
                    "Tu proveedor todavía no ha activado la entrada por código. " +
                        "De momento entra con tu usuario y contraseña."
                )
            }
            if (m.contains("429")) {
                throw IllegalStateException("Demasiados códigos que no valen. Espera diez minutos y vuelve a probar.")
            }
            if (m.contains("403")) {
                throw IllegalStateException("Tu cuenta está desactivada o ha caducado. Habla con tu proveedor.")
            }
            if (m.contains("401")) {
                throw IllegalStateException("Ese código no vale. Revisa las nueve cifras.")
            }
            throw e
        }
        val j = JSONObject(respuesta)
        prefs.token = j.getString("AccessToken")
        prefs.userId = j.getString("UserId")
        prefs.userName = j.optString("UserName", "")
    }
}
