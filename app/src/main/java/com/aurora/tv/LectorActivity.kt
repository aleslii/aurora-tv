package com.aurora.tv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Lector de libros de AURA. El libro se abre DENTRO de la app, sin mandar a nadie fuera:
 *
 *  - EPUB: se descomprime, se lee su índice (el OPF) y se van enseñando sus capítulos.
 *    Letra grande, fondo oscuro y botones de capítulo anterior y siguiente.
 *  - PDF: se dibuja con el lector de páginas de Android, una página debajo de otra.
 *  - Cualquier otra cosa (CBZ, MOBI…): se ofrece abrirlo con otra app, que es lo único
 *    honesto que se puede hacer con esos formatos.
 *
 * Por dónde iba cada libro se guarda en el propio aparato, así que al volver sigue donde
 * lo dejó.
 */
class LectorActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ID = "id"
        private const val EXTRA_EXT = "ext"

        fun abrir(ctx: Context, url: String, titulo: String, id: String, extension: String) {
            ctx.startActivity(
                Intent(ctx, LectorActivity::class.java)
                    .putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, titulo)
                    .putExtra(EXTRA_ID, id).putExtra(EXTRA_EXT, extension.lowercase())
            )
        }
    }

    private lateinit var prefs: Prefs
    private var id = ""
    private var capitulos: List<File> = emptyList()
    private var actual = 0
    private lateinit var web: WebView
    private lateinit var estado: TextView
    private lateinit var barra: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        id = intent.getStringExtra(EXTRA_ID) ?: ""
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        val titulo = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val ext = intent.getStringExtra(EXTRA_EXT) ?: ""

        estado = TextView(this).apply {
            text = "Abriendo «$titulo»…"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(40, 40, 40, 40)
        }
        setContentView(estado)

        lifecycleScope.launch {
            val intento = runCatching { descargar(url, ext) }
            val fichero = intento.getOrNull()
            if (fichero == null) {
                estado.text = "No se ha podido descargar el libro.\n\n" + (intento.exceptionOrNull()?.message ?: "")
                return@launch
            }
            when {
                ext == "pdf" -> mostrarPdf(fichero)
                ext == "epub" -> mostrarEpub(fichero, titulo)
                else -> {
                    estado.text = "Este libro está en formato ${ext.uppercase()} y AURA todavía no lo lee.\n\nSe puede abrir con otra aplicación."
                    Toast.makeText(this@LectorActivity, "Formato ${ext.uppercase()} no admitido en AURA", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ------------------------------------------------------------------ descarga
    private suspend fun descargar(url: String, ext: String): File = withContext(Dispatchers.IO) {
        val destino = File(cacheDir, "libros/${id}.${ext.ifBlank { "bin" }}")
        destino.parentFile?.mkdirs()
        if (destino.exists() && destino.length() > 0) return@withContext destino
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AURA/${BuildConfig.VERSION_NAME}")
            // El testigo va también en la cabecera: algunos servidores no admiten api_key en la URL
            setRequestProperty("Authorization", JellyfinApi(prefs).cabeceraAuth())
        }
        val codigo = conn.responseCode
        if (codigo !in 200..299) {
            val detalle = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            conn.disconnect()
            throw IllegalStateException("El servidor contestó $codigo. " + detalle.take(160))
        }
        conn.inputStream.use { entrada -> FileOutputStream(destino).use { salida -> entrada.copyTo(salida) } }
        conn.disconnect()
        if (destino.length() == 0L) throw IllegalStateException("El fichero ha llegado vacío.")
        destino
    }

    // ------------------------------------------------------------------ EPUB
    private suspend fun mostrarEpub(fichero: File, titulo: String) {
        val carpeta = withContext(Dispatchers.IO) { descomprimir(fichero) } ?: run {
            estado.text = "El EPUB está dañado o no se ha podido abrir."
            return
        }
        capitulos = withContext(Dispatchers.IO) { capitulosDe(carpeta) }
        if (capitulos.isEmpty()) {
            estado.text = "No se ha encontrado el texto dentro del EPUB."
            return
        }
        actual = prefs.porDondeIba(id).coerceIn(0, capitulos.size - 1)
        web = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = true
            settings.defaultFontSize = 18
            setBackgroundColor(0xFF101010.toInt())
        }
        barra = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xE6101010.toInt())
            addView(boton("‹ Anterior") { ir(actual - 1) })
            addView(boton("Siguiente ›") { ir(actual + 1) })
        }
        setContentView(FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(barra, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
            ))
        })
        title = titulo
        ir(actual)
    }

    private fun ir(indice: Int) {
        if (indice !in capitulos.indices) return
        actual = indice
        prefs.guardaPorDonde(id, actual)
        val html = runCatching { capitulos[actual].readText() }.getOrDefault("")
        // Se le mete un estilo oscuro y con buena letra, que los EPUB vienen en blanco
        val estilo = """
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html,body{background:#101010;color:#EEEEEE;font-size:18px;line-height:1.65;
                        padding:22px 18px 90px;margin:0;font-family:serif;}
              img{max-width:100%;height:auto}
              a{color:#00A4DC}
              h1,h2,h3{font-family:sans-serif;color:#fff}
            </style>
        """.trimIndent()
        // El estilo se cuela justo después de <head>; si el capítulo no lo trae, se envuelve entero
        val cabecera = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
        val conEstilo = if (cabecera != null) {
            html.substring(0, cabecera.range.last + 1) + estilo + html.substring(cabecera.range.last + 1)
        } else {
            "<html><head>$estilo</head><body>$html</body></html>"
        }
        web.loadDataWithBaseURL(capitulos[actual].parentFile?.toURI()?.toString(), conEstilo, "text/html", "utf-8", null)
    }

    private fun descomprimir(epub: File): File? = runCatching {
        val destino = File(cacheDir, "libros/${id}_abierto")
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

    /** Los capítulos, en el orden que manda el índice del EPUB (el OPF y su «spine»). */
    private fun capitulosDe(carpeta: File): List<File> {
        val todos = carpeta.walkTopDown().filter { it.isFile }.toList()
        val opf = todos.firstOrNull { it.name.endsWith(".opf", true) }
        if (opf != null) {
            val texto = runCatching { opf.readText() }.getOrDefault("")
            val manifiesto = Regex("""<item\s+[^>]*?id="([^"]+)"[^>]*?href="([^"]+)"[^>]*?>""", RegexOption.IGNORE_CASE)
                .findAll(texto).associate { it.groupValues[1] to it.groupValues[2] }
            val orden = Regex("""<itemref\s+[^>]*?idref="([^"]+)"""", RegexOption.IGNORE_CASE)
                .findAll(texto).map { it.groupValues[1] }.toList()
            val base = opf.parentFile ?: carpeta
            val lista = orden.mapNotNull { idref ->
                manifiesto[idref]?.let { href -> File(base, href.substringBefore('#')).takeIf { it.exists() } }
            }
            if (lista.isNotEmpty()) return lista
        }
        // Sin índice: los documentos por orden de nombre
        return todos.filter { it.name.endsWith(".xhtml", true) || it.name.endsWith(".html", true) || it.name.endsWith(".htm", true) }
            .sortedBy { it.name }
    }

    // ------------------------------------------------------------------ PDF
    private suspend fun mostrarPdf(fichero: File) {
        val paginas = withContext(Dispatchers.IO) { dibujaPdf(fichero) }
        if (paginas.isEmpty()) {
            estado.text = "No se ha podido abrir el PDF."
            return
        }
        val columna = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF101010.toInt())
            paginas.forEach { bmp ->
                addView(ImageView(this@LectorActivity).apply {
                    setImageBitmap(bmp)
                    adjustViewBounds = true
                    setPadding(0, 0, 0, 18)
                })
            }
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xFF101010.toInt())
            addView(columna)
        })
    }

    private fun dibujaPdf(fichero: File): List<Bitmap> = runCatching {
        val fd = ParcelFileDescriptor.open(fichero, ParcelFileDescriptor.MODE_READ_ONLY)
        PdfRenderer(fd).use { pdf ->
            val ancho = resources.displayMetrics.widthPixels
            (0 until pdf.pageCount).map { n ->
                pdf.openPage(n).use { pagina ->
                    val alto = (ancho.toFloat() / pagina.width * pagina.height).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    pagina.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun boton(texto: String, onClick: () -> Unit) = Button(this).apply {
        text = texto
        isAllCaps = false
        setTextColor(Color.WHITE)
        setBackgroundColor(0x00000000)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
