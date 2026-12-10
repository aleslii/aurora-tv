package com.aurora.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Actualizaciones directas a la app: mira la última versión publicada en GitHub (Releases),
 * la descarga y abre el instalador. La APK nueva va firmada con la misma clave, así que se instala encima.
 */
object Updater {
    data class Update(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

    /** owner/repo de GitHub donde se publican las versiones (lo rellena el workflow al compilar). */
    private val repo get() = BuildConfig.UPDATE_REPO

    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        if (repo.isBlank()) return@withContext null
        runCatching {
            val conn = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val j = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            conn.disconnect()
            val code = j.optString("tag_name").removePrefix("v").toIntOrNull() ?: return@runCatching null
            if (code <= BuildConfig.VERSION_CODE) return@runCatching null
            val assets = j.optJSONArray("assets") ?: return@runCatching null
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk")) apk = a.optString("browser_download_url")
            }
            // Desde la v76 hay además una versión por procesador (más ligera), publicada
            // aparte como «abi-vNN». Si existe la de este aparato se baja esa; si no, la
            // universal de siempre.
            runCatching {
                val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }
                if (abi != null) {
                    val c2 = URL("https://api.github.com/repos/$repo/releases/tags/abi-v$code").openConnection() as HttpURLConnection
                    c2.setRequestProperty("Accept", "application/vnd.github+json")
                    c2.connectTimeout = 6000
                    c2.readTimeout = 6000
                    if (c2.responseCode == 200) {
                        val l = JSONObject(c2.inputStream.bufferedReader().use { it.readText() }).optJSONArray("assets")
                        if (l != null) for (i in 0 until l.length()) {
                            val a = l.getJSONObject(i)
                            if (a.optString("name").endsWith("$abi.apk")) apk = a.optString("browser_download_url")
                        }
                    }
                    c2.disconnect()
                }
            }
            apk?.let { Update(code, j.optString("name", "v$code"), j.optString("body", ""), it) }
        }.getOrNull()
    }

    /** Descarga la APK con progreso (0..100). */
    suspend fun download(context: Context, u: Update, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "aura-${u.versionCode}.apk")
        var url = URL(u.apkUrl)
        var conn = url.openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = true
        // GitHub redirige a otro dominio: seguir a mano por si acaso
        var hops = 0
        while (conn.responseCode in 300..399 && hops++ < 5) {
            url = URL(conn.getHeaderField("Location"))
            conn.disconnect()
            conn = url.openConnection() as HttpURLConnection
        }
        val total = conn.contentLength.toLong()
        conn.inputStream.use { input ->
            out.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    read += n
                    if (total > 0) progress(((read * 100) / total).toInt())
                }
            }
        }
        conn.disconnect()
        out
    }

    /** ¿Puede esta app instalar APKs? (Android 8+ pide permiso una vez) */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(i)
    }
}
