package com.aurora.tv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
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
 *  - EPUB: se descomprime, se lee su índice (el OPF) y se van enseñando sus capítulos,
 *    con barra de arriba (capítulo, índice y tamaño de letra) y barra de abajo (por dónde
 *    va, flechas y barra de avance), como el lector de Moonfin.
 *  - PDF: se dibuja con el lector de páginas de Android, una página debajo de otra.
 *  - Cualquier otra cosa (CBZ, MOBI…): se dice claramente que AURA no lo lee todavía.
 *
 * Por dónde iba cada libro y con qué letra se guarda en el propio aparato.
 */
class LectorActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ID = "id"
        private const val EXTRA_EXT = "ext"

        fun abrir(ctx: Context, titulo: String, id: String, extension: String) {
            ctx.startActivity(
                Intent(ctx, LectorActivity::class.java)
                    .putExtra(EXTRA_TITLE, titulo)
                    .putExtra(EXTRA_ID, id).putExtra(EXTRA_EXT, extension.lowercase())
            )
        }
    }

    private lateinit var prefs: Prefs
    private var id = ""
    private var titulo = ""
    private var capitulos: List<File> = emptyList()
    private var titulosCapitulos: List<String> = emptyList()
    private var actual = 0
    private lateinit var web: WebView
    private lateinit var estado: TextView
    private lateinit var tituloArriba: TextView
    private lateinit var subtituloArriba: TextView
    private lateinit var cuenta: TextView
    private lateinit var porcentaje: TextView
    private lateinit var avance: SeekBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        id = intent.getStringExtra(EXTRA_ID) ?: ""
        titulo = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val ext = intent.getStringExtra(EXTRA_EXT) ?: ""

        estado = TextView(this).apply {
            text = "Abriendo «$titulo»…"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        setContentView(estado)

        lifecycleScope.launch {
            val intento = runCatching { descargar(ext) }
            val fichero = intento.getOrNull()
            if (fichero == null) {
                estado.text = intento.exceptionOrNull()?.message ?: "No se ha podido abrir el libro."
                return@launch
            }
            when {
                ext == "pdf" -> mostrarPdf(fichero)
                ext == "epub" -> mostrarEpub(fichero)
                else -> {
                    estado.text = "Este libro está en formato ${ext.uppercase()} y AURA todavía no lo lee.\n\n" +
                        "AURA lee EPUB y PDF."
                    Toast.makeText(this@LectorActivity, "Formato ${ext.uppercase()} no admitido", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // ------------------------------------------------------------------ descarga
    /**
     * Trae el fichero del libro. Se prueban por orden las direcciones de [JellyfinApi.fileUrls]:
     * primero la de biblioteca (la que usa Moonfin) y, si esa no está, la de descarga. Solo si
     * fallan las dos se da el error, y con la explicación de qué hay que tocar en el servidor.
     */
    private suspend fun descargar(ext: String): File = withContext(Dispatchers.IO) {
        val destino = File(cacheDir, "libros/${id}.${ext.ifBlank { "bin" }}")
        destino.parentFile?.mkdirs()
        if (destino.exists() && destino.length() > 0) return@withContext destino

        val api = JellyfinApi(prefs)
        var ultimoCodigo = 0
        var ultimoTexto = ""
        for (url in api.fileUrls(id)) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "AURA/${BuildConfig.VERSION_NAME}")
                // El testigo va también en la cabecera: hay servidores que no admiten api_key en la URL
                setRequestProperty("Authorization", api.cabeceraAuth())
                setRequestProperty("X-Emby-Authorization", api.cabeceraAuth())
            }
            val codigo = runCatching { conn.responseCode }.getOrDefault(0)
            if (codigo in 200..299) {
                conn.inputStream.use { entrada -> FileOutputStream(destino).use { salida -> entrada.copyTo(salida) } }
                conn.disconnect()
                if (destino.length() == 0L) throw IllegalStateException("El fichero del libro ha llegado vacío.")
                return@withContext destino
            }
            ultimoCodigo = codigo
            ultimoTexto = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            conn.disconnect()
        }
        throw IllegalStateException(explicacion(ultimoCodigo, ultimoTexto))
    }

    /** El error en cristiano, diciendo qué hay que tocar en el servidor cuando toca. */
    private fun explicacion(codigo: Int, texto: String): String = when (codigo) {
        403 -> "El servidor no deja traer este libro (403).\n\n" +
            "En Jellyfin, Panel de control → Usuarios → tu usuario → Perfil, hay que marcar " +
            "«Permitir la descarga de contenido multimedia».\n\n" +
            "AURA ya lo intenta primero por la vía de biblioteca, que no pide ese permiso; si " +
            "aun así contesta 403, es que el usuario tampoco tiene acceso a la biblioteca de libros."
        401 -> "La sesión ha caducado. Sal y vuelve a entrar en AURA."
        404 -> "El servidor no encuentra el fichero de este libro.\n\n" +
            "Suele pasar cuando el fichero se movió o se borró y la biblioteca no se ha vuelto a escanear."
        0 -> "No se ha podido conectar con el servidor."
        else -> "No se ha podido traer el libro. El servidor contestó $codigo. " + texto.take(160)
    }

    // ------------------------------------------------------------------ EPUB
    private suspend fun mostrarEpub(fichero: File) {
        val carpeta = withContext(Dispatchers.IO) { descomprimir(fichero) } ?: run {
            estado.text = "El EPUB está dañado o no se ha podido abrir."
            return
        }
        capitulos = withContext(Dispatchers.IO) { capitulosDe(carpeta) }
        if (capitulos.isEmpty()) {
            estado.text = "No se ha encontrado el texto dentro del EPUB."
            return
        }
        titulosCapitulos = withContext(Dispatchers.IO) { nombresDe(carpeta, capitulos) }
        actual = prefs.porDondeIba(id).coerceIn(0, capitulos.size - 1)

        web = WebView(this).apply {
            settings.javaScriptEnabled = false
            settings.allowFileAccess = true
            setBackgroundColor(0xFF101010.toInt())
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xFF101010.toInt())
            addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = dp(56); bottomMargin = dp(92)
            })
            addView(barraArriba(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.TOP))
            addView(barraAbajo(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(92), Gravity.BOTTOM))
        })
        title = titulo
        ir(actual)
    }

    /** Barra de arriba: volver, título y capítulo, índice y tamaño de letra. */
    private fun barraArriba(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(0xFF1A1A1A.toInt())
        setPadding(dp(8), 0, dp(8), 0)
        addView(iconoTexto("‹") { finish() })
        tituloArriba = TextView(this@LectorActivity).apply {
            text = titulo
            setTextColor(Color.WHITE)
            textSize = 16f
            maxLines = 1
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        subtituloArriba = TextView(this@LectorActivity).apply {
            setTextColor(0xFFAAAAAA.toInt())
            textSize = 12f
            maxLines = 1
        }
        addView(LinearLayout(this@LectorActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(8), 0, dp(8), 0)
            addView(tituloArriba)
            addView(subtituloArriba)
        })
        addView(iconoTexto("☰") { dialogoIndice() })
        addView(iconoTexto("Aa") { cambiarLetra() })
    }

    /** Barra de abajo: por dónde va, flechas y barra de avance del libro. */
    private fun barraAbajo(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(0xFF1A1A1A.toInt())
        setPadding(dp(14), dp(6), dp(14), dp(6))
        cuenta = TextView(this@LectorActivity).apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 13f
        }
        porcentaje = TextView(this@LectorActivity).apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 13f
            gravity = Gravity.END
        }
        addView(LinearLayout(this@LectorActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cuenta, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(porcentaje, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        })
        avance = SeekBar(this@LectorActivity).apply {
            max = (capitulos.size - 1).coerceAtLeast(1)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, valor: Int, delUsuario: Boolean) {
                    if (delUsuario) ir(valor)
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        addView(LinearLayout(this@LectorActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconoTexto("‹") { ir(actual - 1) })
            addView(avance, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(iconoTexto("›") { ir(actual + 1) })
        })
    }

    private fun iconoTexto(texto: String, onClick: () -> Unit) = TextView(this).apply {
        text = texto
        setTextColor(Color.WHITE)
        textSize = 20f
        gravity = Gravity.CENTER
        isFocusable = true
        isClickable = true
        setPadding(dp(14), dp(6), dp(14), dp(6))
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xFF2A2A2A.toInt())
        }
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { marginStart = dp(4); marginEnd = dp(4) }
    }

    private fun dialogoIndice() {
        val nombres = titulosCapitulos.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Índice")
            .setSingleChoiceItems(nombres, actual) { d, cual -> d.dismiss(); ir(cual) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun cambiarLetra() {
        val tamanos = listOf(16, 18, 20, 24, 28)
        val ahora = tamanos.indexOf(prefs.tamanoLetra)
        val siguiente = tamanos[(if (ahora < 0) 1 else ahora + 1) % tamanos.size]
        prefs.tamanoLetra = siguiente
        Toast.makeText(this, "Letra de $siguiente puntos", Toast.LENGTH_SHORT).show()
        ir(actual)
    }

    private fun ir(indice: Int) {
        if (indice !in capitulos.indices) return
        actual = indice
        prefs.guardaPorDonde(id, actual)
        val html = runCatching { capitulos[actual].readText() }.getOrDefault("")
        val letra = prefs.tamanoLetra
        // Se le mete un estilo oscuro, con buena letra y texto justificado, que los EPUB vienen en blanco
        val estilo = """
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html,body{background:#101010;color:#E8E8E8;font-size:${letra}px;line-height:1.7;
                        padding:20px 18px 24px;margin:0;font-family:Georgia,serif;
                        text-align:justify;hyphens:auto;-webkit-hyphens:auto;}
              p{margin:0 0 1em}
              img{max-width:100%;height:auto}
              a{color:#00A4DC}
              h1,h2,h3{font-family:sans-serif;color:#fff;text-align:left}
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
        web.scrollTo(0, 0)
        subtituloArriba.text = titulosCapitulos.getOrElse(actual) { "Capítulo ${actual + 1}" }
        cuenta.text = "${actual + 1} / ${capitulos.size}"
        porcentaje.text = "${(actual * 100 / capitulos.size.coerceAtLeast(1))} %"
        if (avance.progress != actual) avance.progress = actual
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

    /**
     * El nombre de cada capítulo, sacado del índice del EPUB (el NCX o el nav). Si el libro no
     * trae índice se numeran, que es mejor que enseñar nombres de fichero.
     */
    private fun nombresDe(carpeta: File, lista: List<File>): List<String> {
        val indice = carpeta.walkTopDown().filter { it.isFile }
            .firstOrNull { it.name.endsWith(".ncx", true) || it.name.equals("nav.xhtml", true) }
        val porFichero = HashMap<String, String>()
        if (indice != null) {
            val texto = runCatching { indice.readText() }.getOrDefault("")
            // NCX: <navPoint> … <text>Nombre</text> … <content src="fichero"/>
            Regex("""<navPoint[\s\S]*?<text>([\s\S]*?)</text>[\s\S]*?src="([^"#]+)""", RegexOption.IGNORE_CASE)
                .findAll(texto).forEach { m ->
                    porFichero[m.groupValues[2].substringAfterLast('/')] = limpiar(m.groupValues[1])
                }
            // nav.xhtml: <a href="fichero">Nombre</a>
            Regex("""<a[^>]+href="([^"#]+)"[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
                .findAll(texto).forEach { m ->
                    val f = m.groupValues[1].substringAfterLast('/')
                    if (!porFichero.containsKey(f)) porFichero[f] = limpiar(m.groupValues[2])
                }
        }
        return lista.mapIndexed { n, f -> porFichero[f.name]?.ifBlank { null } ?: "Capítulo ${n + 1}" }
    }

    private fun limpiar(s: String) = s.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim().take(60)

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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onBackPressed() {
        if (::web.isInitialized && web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
