package com.aurora.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.focusable
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi

/** Una pista elegible (audio o subtítulos) o una velocidad, tal y como sale en su panel. */
data class Opcion(val id: String, val texto: String, val insignia: String = "", val elegida: Boolean = false)

/** Lo que hay que saber para pintar los mandos. */
data class EstadoDirecto(
    val titulo: String,
    val canales: List<Item> = emptyList(),
    val actual: Int = -1,
    val categoria: String = "",
    val tecleado: String = "",
    val visible: Boolean = false,
    val listaVisible: Boolean = false,
    val audio: String = "—",
    val subtitulos: String = "No",
    val formato: String = "",
    /** La chapita de calidad del canal: «4K UHD», «FHD HDR»… */
    val calidad: String = "",
    val hora: String = "",
    val aviso: String = "",
    val favorito: Boolean = false,
    /** Solo en directo se pintan la marca de DIRECTO, la lista y la ficha del canal. */
    val esDirecto: Boolean = false,

    // ---- lo que hace falta para la barra de las películas
    val subtitulo: String = "",
    val posicionMs: Long = 0,
    val duracionMs: Long = 0,
    val reproduciendo: Boolean = true,
    val velocidad: Float = 1f,

    // ---- el panel flotante que esté abierto: "", "audio", "subs", "velocidad" o "datos"
    val panel: String = "",
    val opciones: List<Opcion> = emptyList(),
    val datos: List<Pair<String, String>> = emptyList(),
    /** Volumen del aparato, de 0 a 1, para el deslizador de la barra. */
    val volumen: Float = 0.6f,

    // ---- cine: miniaturas de avance y botón de saltar intro / créditos
    val trick: com.aurora.tv.Trick? = null,
    val trickBase: String = "",
    /** Punto al que se va a saltar con el mando (para enseñar su miniatura); -1 = ninguno. */
    val previaMs: Long = -1,
    /** Texto del botón de saltar («Saltar intro», «Siguiente episodio»…); vacío = no se enseña. */
    val saltar: String = "",
    /** Sube cada vez que el mando a distancia entra en los botones: hay que darles el foco. */
    val pideFoco: Int = 0
)

/** Punto por el que va el dedo al arrastrar la barra de avance; -1 = no se está arrastrando. */
val previaDeArrastre = mutableStateOf(-1L)

/** Lo que se puede hacer desde los mandos. */
class AccionesDirecto(
    val canal: (Int) -> Unit,
    val play: () -> Unit = {},
    val buscar: (Long) -> Unit = {},
    val elige: (String) -> Unit = {},
    val pantalla: () -> Unit = {},
    val volumen: (Float) -> Unit = {},
    val atras: () -> Unit = {},
    val adelante: () -> Unit = {},
    val ventanita: () -> Unit = {},
    val audio: () -> Unit,
    val subtitulos: () -> Unit,
    val formato: () -> Unit,
    val imagen: () -> Unit,
    val favorito: () -> Unit,
    val datos: () -> Unit,
    val lista: () -> Unit,
    val saltar: () -> Unit = {}
)

/**
 * LOS MANDOS DE LA TELE EN DIRECTO.
 *
 * Todo va encima del vídeo y nada se queda fijo: aparece al zapear o al tocar, y se va solo.
 * Mientras no está, la imagen se ve limpia, sin un solo rótulo.
 *
 * Tiene tres zonas, cada una donde la busca el ojo:
 *
 *  · arriba, la marca de DIRECTO y la hora;
 *  · a la derecha, la lista de la categoría para saltar de canal sin perder la imagen;
 *  · abajo, EN GRANDE, qué estás viendo, y debajo los mandos en pastillas que dicen no solo
 *    qué hacen sino cómo está cada cosa ahora («Audio · Español 5.1»), que es lo que hace
 *    falta de un vistazo desde el sofá.
 */
@Composable
fun MandosDeDirecto(api: JellyfinApi, e: EstadoDirecto, a: AccionesDirecto) {
    Box(Modifier.fillMaxSize()) {

        // El número que se va tecleando manda sobre todo lo demás
        if (e.tecleado.isNotBlank()) {
            Box(
                Modifier.align(Alignment.Center)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xF0000000))
                    .padding(horizontal = 40.dp, vertical = 24.dp)
            ) {
                Text(
                    e.tecleado,
                    color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp
                )
            }
        }

        // El marco de la imagen, con sus cuatro escuadras, mientras los mandos están a la vista
        if (e.visible) MarcoDeImagen()

        // 1. ARRIBA: la insignia de DIRECTO, cómo va el canal y la hora
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xE606080D), Color.Transparent)))
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    Text(
                        "DIRECTO",
                        color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 0.9.sp,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(JfGradient)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                    if (e.formato.isNotBlank()) {
                        Text(
                            e.formato, color = Color(0xFF9AA3B2), fontSize = 11.5.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (e.hora.isNotBlank()) {
                    Text(e.hora, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 2. A LA DERECHA: el zapeo de la categoría
        AnimatedVisibility(
            visible = e.listaVisible && e.canales.isNotEmpty(),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            ListaDeZapeo(api, e, a.canal)
        }

        // 3. ABAJO: el cartel del canal con lo que dan y los botones
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            CartelDeDirecto(api, e, a)
        }

        // Los avisos, por encima del cartel
        if (e.aviso.isNotBlank()) {
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = if (e.visible) 130.dp else 28.dp, start = 22.dp, end = 22.dp)
                    .clip(RoundedCornerShape(14.dp)).background(JfSurface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(e.aviso, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

/** El marco cian con las escuadras en las esquinas, como en el diseño. */
@Composable
private fun MarcoDeImagen() {
    Canvas(Modifier.fillMaxSize().padding(9.dp)) {
        val radio = 18.dp.toPx()
        drawRoundRect(
            color = JfBlue.copy(alpha = 0.20f),
            cornerRadius = CornerRadius(radio, radio),
            style = Stroke(width = 1.dp.toPx())
        )
        val o = 15.dp.toPx()
        val l = 26.dp.toPx()
        val c = JfBlue.copy(alpha = 0.85f)
        val grueso = 2.dp.toPx()
        val an = size.width
        val al = size.height
        listOf(
            Offset(o, o) to Offset(o + l, o), Offset(o, o) to Offset(o, o + l),
            Offset(an - o, o) to Offset(an - o - l, o), Offset(an - o, o) to Offset(an - o, o + l),
            Offset(o, al - o) to Offset(o + l, al - o), Offset(o, al - o) to Offset(o, al - o - l),
            Offset(an - o, al - o) to Offset(an - o - l, al - o), Offset(an - o, al - o) to Offset(an - o, al - o - l)
        ).forEach { (de, a) ->
            drawLine(c, de, a, strokeWidth = grueso, cap = StrokeCap.Round)
        }
    }
}

/**
 * EL CARTEL DE ABAJO DE LA TELE, el del último diseño.
 *
 * Arriba, quién eres: el número en degradado, la chapita del logo, el nombre con su etiqueta de
 * calidad y lo que están dando. Debajo, la línea del degradado y los botones repartidos en DOS
 * filas, en pastillas con su icono; las que abren un panel llevan su puntita hacia arriba y el
 * corazón es un redondo que se enciende en degradado cuando el canal es de los tuyos.
 */
@Composable
private fun CartelDeDirecto(api: JellyfinApi, e: EstadoDirecto, a: AccionesDirecto) {
    val canal = e.canales.getOrNull(e.actual)
    // Sin la lista de canales todavía, se saca todo del título con el que se abrió
    val nombre = canal?.let { nombreDeCanal(it.name) } ?: nombreDeCanal(e.titulo)
    val numero = canal?.let { numeroDeCanal(it.name) } ?: numeroDeCanal(e.titulo)
    val programa = canal?.let { programaDeCanal(it.name) } ?: programaDeCanal(e.titulo)

    Column(
        Modifier.fillMaxWidth()
            .background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0xE606080D), Color(0xFA06080D)))
            )
            .padding(start = 20.dp, end = 20.dp, top = 30.dp, bottom = 13.dp)
    ) {
        // Quién eres
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (numero.isNotBlank()) {
                Text(numero, style = TextStyle(brush = JfGradient, fontSize = 26.sp, fontWeight = FontWeight.Black))
                Spacer(Modifier.width(11.dp))
            }
            if (canal != null) {
                ChipDeLogo(api, canal, 50.dp, 28.dp)
                Spacer(Modifier.width(11.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        nombre.ifBlank { "Directo" },
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (e.calidad.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            e.calidad,
                            color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Black,
                            letterSpacing = 0.4.sp,
                            modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(JfGradient)
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (!programa.isNullOrBlank()) {
                    Text(
                        programa, color = Color(0xFF9AA3B2), fontSize = 11.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // La línea del degradado
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(Color(0x24FFFFFF))) {
            Box(Modifier.fillMaxWidth(0.55f).fillMaxHeight().clip(CircleShape).background(JfGradient))
        }

        Spacer(Modifier.height(11.dp))

        // Primera fila de botones
        Row(
            Modifier.fillMaxWidth().filaQueDesliza(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChipDeTv(Icons.Rounded.VolumeUp, "Audio", abierta = e.panel == "audio", despliega = true, onClick = a.audio)
            ChipDeTv(Icons.Rounded.Subtitles, "Subtítulos", abierta = e.panel == "subs", despliega = true, onClick = a.subtitulos)
            ChipDeTv(Icons.Rounded.FormatListBulleted, "Guía", abierta = e.listaVisible, onClick = a.lista)
            BotonDeEstrella(e.favorito, a.favorito)
        }

        Spacer(Modifier.height(8.dp))

        // Segunda fila
        Row(
            Modifier.fillMaxWidth().filaQueDesliza(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChipDeTv(
                if (e.reproduciendo) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (e.reproduciendo) "Pausa" else "Seguir", onClick = a.play
            )
            ChipDeTv(Icons.Rounded.Replay10, "10 s", onClick = a.atras)
            ChipDeTv(Icons.Rounded.Forward10, "10 s", onClick = a.adelante)
            ChipDeTv(Icons.Rounded.SwapHoriz, "Formato", onClick = a.formato)
            ChipDeTv(Icons.Rounded.Info, "Info", abierta = e.panel == "datos", despliega = true, onClick = a.datos)
            ChipDeTv(Icons.Rounded.Fullscreen, "Pantalla", onClick = a.imagen)
        }
    }
}

/** Una pastilla del cartel: su icono, su palabra y, si abre un panel, la puntita hacia arriba. */
@Composable
private fun ChipDeTv(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    texto: String,
    abierta: Boolean = false,
    despliega: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.height(34.dp).clip(RoundedCornerShape(50))
            .background(if (abierta) JfBlue.copy(alpha = 0.2f) else Color(0x14FFFFFF))
            .border(
                1.dp,
                if (abierta) JfBlue.copy(alpha = 0.65f) else JfBlue.copy(alpha = 0.3f),
                RoundedCornerShape(50)
            )
            .focoTv().clickable(onClick = onClick)
            .padding(start = 10.dp, end = if (despliega) 7.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icono, texto, tint = if (abierta) JfBlue else Color.White, modifier = Modifier.size(15.dp))
        Text(
            texto,
            color = if (abierta) JfBlue else Color(0xFFEAEFF6),
            fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
        )
        if (despliega) {
            Icon(
                if (abierta) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                null, tint = if (abierta) JfBlue else Color(0x99FFFFFF), modifier = Modifier.size(15.dp)
            )
        }
    }
}

/** El corazón del canal, redondo y en degradado cuando ya es de los tuyos. */
@Composable
private fun BotonDeEstrella(marcado: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape)
            .then(if (marcado) Modifier.background(JfGradient) else Modifier.background(Color(0x14FFFFFF)))
            .border(1.dp, if (marcado) Color.Transparent else JfBlue.copy(alpha = 0.3f), CircleShape)
            .focoTv(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (marcado) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            "Favorito",
            tint = if (marcado) Color(0xFFFFD54F) else Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * LA TARJETA DE MANDOS, la de la maqueta que mandaste.
 *
 * Una pieza flotante con el borde en el degradado de la marca y, dentro:
 *  · la línea de tiempo, con lo visto en degradado y la bolita blanca encendida;
 *  · la fila de redondos: −10 s, reproducir en grande y en degradado, +10 s, el volumen con
 *    su deslizador, el tiempo y, a la derecha, la pastilla «● En vivo»;
 *  · la fila de pastillas: el corazón, Audio, Subtítulos, la velocidad (o, en la tele, los
 *    canales y el formato del sonido), Información, la ventanita y la pantalla completa.
 *
 * Lo de arriba del todo lo pone cada pantalla: la ficha del canal en la tele, nada en el cine.
 */
@Composable
private fun TarjetaDeMandos(
    e: EstadoDirecto,
    a: AccionesDirecto,
    arriba: @Composable ColumnScope.() -> Unit
) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
            .shadow(22.dp, RoundedCornerShape(18.dp), ambientColor = JfPurple, spotColor = JfBlue)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xF2121420), Color(0xF5090A10)))
            )
            .border(1.dp, JfGradient, RoundedCornerShape(18.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        arriba()

        // La línea de tiempo: en el cine se mueve, en directo marca que vas en vivo
        BarraDeAvance(e, a.buscar)

        Spacer(Modifier.height(6.dp))

        // Fila de redondos
        Row(
            Modifier.fillMaxWidth().filaQueDesliza(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Atrás y adelante también en la tele: en los canales con margen de directo
            // retroceden y avanzan dentro de lo que ya está en el aparato.
            Redondo(Icons.Rounded.Replay10, "Atrás 10 s", onClick = a.atras)
            Redondo(
                if (e.reproduciendo) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (e.reproduciendo) "Pausa" else "Reproducir",
                grande = true, onClick = a.play
            )
            Redondo(Icons.Rounded.Forward10, "Adelante 10 s", onClick = a.adelante)
            Redondo(Icons.Rounded.VolumeUp, "Volumen", onClick = {})
            Slider(
                value = e.volumen,
                onValueChange = a.volumen,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF8FD8FF),
                    activeTrackColor = Color(0xFFBFE6FF),
                    inactiveTrackColor = Color(0x33FFFFFF)
                ),
                modifier = Modifier.width(74.dp).height(18.dp)
            )
            Text(
                if (e.esDirecto) e.hora else "${reloj(e.posicionMs)} / ${reloj(e.duracionMs)}",
                color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium,
                letterSpacing = 0.4.sp
            )
            Spacer(Modifier.width(1.dp))
            // Lo que antes iba abajo y cabe aquí: el corazón y la información
            Redondo(
                if (e.favorito) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                "Favorito", encendido = e.favorito, onClick = a.favorito
            )
            IconoSuelto(Icons.Rounded.PictureInPictureAlt, "Ventanita", a.ventanita)
            IconoSuelto(Icons.Rounded.Fullscreen, "Pantalla completa", a.imagen)
        }

        Spacer(Modifier.height(7.dp))

        // Fila de pastillas
        Row(
            Modifier.fillMaxWidth().filaQueDesliza(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Pastilla(Icons.Rounded.MusicNote, "Audio", e.panel == "audio", a.audio)
            Pastilla(Icons.Rounded.Subtitles, "Subtítulos", e.panel == "subs", a.subtitulos)
            if (e.esDirecto) {
                Pastilla(Icons.Rounded.FormatListBulleted, "Canales", e.listaVisible, a.lista)
                Pastilla(Icons.Rounded.SwapHoriz, "Formato", false, a.formato)
            } else {
                Pastilla(Icons.Rounded.Speed, velocidadComoTexto(e.velocidad), e.panel == "velocidad", a.formato)
            }
            // Información: aquí abajo, con Audio y Subtítulos, para que esté siempre a la vista
            Pastilla(Icons.Rounded.Info, "Info", e.panel == "datos", a.datos, destacada = true)
        }
    }
}

/** Un botón redondo. El de reproducir va más grande y con el degradado de la marca. */
@Composable
private fun Redondo(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    descripcion: String,
    grande: Boolean = false,
    encendido: Boolean = false,
    onClick: () -> Unit
) {
    // El de reproducir lleva además su halo, que es lo que le da el aire de la maqueta
    Box(
        Modifier.size(if (grande) 40.dp else 31.dp),
        contentAlignment = Alignment.Center
    ) {
        if (grande) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(JfBlue.copy(alpha = 0.22f)))
        }
        Box(
            Modifier.size(if (grande) 35.dp else 31.dp).clip(CircleShape)
                .then(
                    when {
                        grande -> Modifier.background(JfGradient)
                        encendido -> Modifier.background(JfBlue.copy(alpha = 0.22f))
                        else -> Modifier.background(Color(0x14FFFFFF))
                    }
                )
                .then(
                    if (grande) Modifier
                    else Modifier.border(
                        1.dp,
                        if (encendido) JfBlue.copy(alpha = 0.55f) else Color(0x1AFFFFFF),
                        CircleShape
                    )
                )
                .focoTv().clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icono, descripcion,
                tint = if (encendido && !grande) JfBlue else Color.White,
                modifier = Modifier.size(if (grande) 19.dp else 16.dp)
            )
        }
    }
}

/** Una pastilla: su icono y su palabra, con el borde fino y, si tiene el panel abierto, encendida. */
@Composable
private fun Pastilla(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    texto: String,
    abierta: Boolean,
    onClick: () -> Unit,
    destacada: Boolean = false
) {
    Row(
        Modifier.height(31.dp).clip(RoundedCornerShape(50))
            .background(
                when {
                    abierta -> JfBlue.copy(alpha = 0.2f)
                    destacada -> JfBlue.copy(alpha = 0.12f)
                    else -> Color(0x14FFFFFF)
                }
            )
            .border(
                1.dp,
                when {
                    abierta -> JfBlue.copy(alpha = 0.55f)
                    destacada -> JfBlue.copy(alpha = 0.45f)
                    else -> Color(0x1AFFFFFF)
                },
                RoundedCornerShape(50)
            )
            .focoTv().clickable(onClick = onClick)
            .padding(start = 9.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            icono, texto,
            tint = if (abierta || destacada) JfBlue else Color.White,
            modifier = Modifier.size(14.dp)
        )
        Text(
            texto,
            color = if (abierta || destacada) JfBlue else Color.White,
            fontSize = 11.5.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Un icono a secas, sin nada detrás: la ventanita y la pantalla completa. */
@Composable
private fun IconoSuelto(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    descripcion: String,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(31.dp).clip(RoundedCornerShape(10.dp)).focoTv(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icono, descripcion, tint = Color(0xE6FFFFFF), modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ListaDeZapeo(api: JellyfinApi, e: EstadoDirecto, onCanal: (Int) -> Unit) {
    val estado = rememberLazyListState()
    LaunchedEffect(e.actual) {
        if (e.actual in e.canales.indices) estado.animateScrollToItem((e.actual - 2).coerceAtLeast(0))
    }
    Column(
        Modifier.padding(end = 18.dp, top = 54.dp, bottom = 186.dp)
            .width(306.dp).fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xEB0E1017))
            .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(14.dp))
            .padding(13.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                e.categoria.ifBlank { "Canales" },
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text("${e.canales.size} canales", color = Color(0xFF8B95A5), fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text("▲▼ zapear", color = JfBlue, fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            state = estado,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(e.canales, key = { _, c -> c.id }) { n, c ->
                FilaDeCanal(api, c, n == e.actual) { onCanal(n) }
            }
        }
    }
}

/** Un canal del zapeo: número, chapita del logo, nombre y lo que dan ahora. */
@Composable
private fun FilaDeCanal(api: JellyfinApi, c: Item, puesto: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (puesto) Brush.horizontalGradient(listOf(Color(0x45AA5CC3), Color(0x3D00A4DC)))
                else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(
                1.dp,
                if (puesto) Color(0x8000A4DC) else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .focoTv().clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            numeroDeCanal(c.name),
            color = if (puesto) JfBlue else Color(0xFF8B95A5),
            fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.width(24.dp)
        )
        ChipDeLogo(api, c, 44.dp, 26.dp)
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 12.sp,
                fontWeight = if (puesto) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(
                    it,
                    color = if (puesto) Color(0xFFD0D7E2) else Color(0xFF7D8796),
                    fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** El logo del canal en su chapita, y si no hay logo, sus iniciales. */
@Composable
fun ChipDeLogo(api: JellyfinApi, c: Item, ancho: androidx.compose.ui.unit.Dp, alto: androidx.compose.ui.unit.Dp) {
    val logo = api.imageUrl(c.id, c.imageTag, height = 96)
    Box(
        Modifier.size(ancho, alto).clip(RoundedCornerShape(6.dp)).background(Color(0x1FFFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        if (logo != null) {
            AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
        } else {
            Text(
                iniciales(nombreDeCanal(c.name)),
                color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                maxLines = 1
            )
        }
    }
}

/** Lo que se está viendo: número enorme, logo, nombre y programa. */
@Composable
private fun FichaDeCanal(api: JellyfinApi, c: Item) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val num = numeroDeCanal(c.name)
        if (num.isNotBlank()) {
            Text(num, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(11.dp))
        }
        ChipDeLogo(api, c, 54.dp, 30.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(it, color = Color(0xB3FFFFFF), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// --------------------------------------------------------------- despiezar el nombre del canal
/*
 * Los canales vienen con el nombre montado por el plugin: «06 · MOVISTAR ACCIÓN HD ▶ Qué echan».
 * De ahí salen el número, el nombre del canal y el programa.
 */

fun numeroDeCanal(nombre: String): String =
    Regex("""^\s*(\d{1,4})\s*[·.\-]""").find(nombre)?.groupValues?.get(1)?.trimStart('0')?.ifBlank { "0" } ?: ""

fun nombreDeCanal(nombre: String): String = nombre
    .substringBefore("▶")
    .replace(Regex("""^\s*\d{1,4}\s*[·.\-]\s*"""), "")
    .trim()
    .ifBlank { nombre.trim() }

fun programaDeCanal(nombre: String): String? =
    nombre.substringAfter("▶", "").trim().ifBlank { null }

private fun iniciales(nombre: String): String =
    nombre.split(' ', '-', '·').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.take(if (it.length > 3) 3 else it.length) }.uppercase().take(7)

// ===================================================================== la barra de las películas
/**
 * LOS MANDOS DE UNA PELÍCULA O UN EPISODIO.
 *
 * Aquí no hay canales ni zapeo: hay una barra de avance y los botones justos. Arriba, el
 * título con su degradado; abajo, la barra con el degradado de Jellyfin y, en la misma fila,
 * reproducir, el tiempo y los botones que abren su panel flotante.
 */
@Composable
fun MandosDeCine(e: EstadoDirecto, a: AccionesDirecto) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent)))
                    .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 38.dp)
            ) {
                Text(
                    e.titulo, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (e.subtitulo.isNotBlank()) {
                    Text(e.subtitulo, color = JfMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            TarjetaDeMandos(e, a) {}
        }
        // La miniatura del punto al que se va (arrastrando con el dedo o con la cruceta)
        val previa = if (previaDeArrastre.value >= 0) previaDeArrastre.value else e.previaMs
        if (previa >= 0 && e.trick != null && e.trickBase.isNotBlank()) {
            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (e.visible) 190.dp else 96.dp)) {
                Miniatura(e, previa)
            }
        }
        // Saltar intro / créditos: siempre a la vista mientras dure el tramo, aunque los mandos
        // estén escondidos (con el mando, OK lo pulsa)
        if (e.saltar.isNotBlank()) {
            Box(
                Modifier.align(Alignment.BottomEnd)
                    .padding(end = 22.dp, bottom = if (e.visible) 190.dp else 36.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xF2FFFFFF))
                    .border(2.dp, JfGradient, RoundedCornerShape(50))
                    .clickable(onClick = a.saltar)
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) { Text(e.saltar, color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Black) }
        }
        if (e.aviso.isNotBlank()) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 130.dp, start = 22.dp, end = 22.dp)
                    .clip(RoundedCornerShape(14.dp)).background(JfSurface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(e.aviso, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

/** Una miniatura de avance: el recorte que toca de la hoja de miniaturas del servidor. */
@Composable
private fun Miniatura(e: EstadoDirecto, ms: Long) {
    val t = e.trick ?: return
    val n = (ms / t.intervaloMs).toInt().coerceIn(0, t.total - 1)
    val porHoja = t.columnas * t.filas
    val hoja = n / porHoja
    val col = (n % porHoja) % t.columnas
    val fila = (n % porHoja) / t.columnas
    val w = 184.dp
    val h = w * t.alto / t.ancho
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(w, h).clip(RoundedCornerShape(10.dp)).background(Color.Black)
                .border(2.dp, Color.White, RoundedCornerShape(10.dp))
        ) {
            AsyncImage(
                model = e.trickBase.replace("%d", hoja.toString()), contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .offset(x = -(w * col), y = -(h * fila))
                    .requiredSize(w * t.columnas, h * t.filas)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(reloj(ms), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

/**
 * La línea de tiempo: la vía en blanco translúcido, lo visto con el degradado de Jellyfin y
 * la bolita blanca al final. Se puede tocar en cualquier punto o arrastrarla.
 */
@Composable
private fun BarraDeAvance(e: EstadoDirecto, onBuscar: (Long) -> Unit) {
    val total = e.duracionMs.coerceAtLeast(1L)
    val buscar by androidx.compose.runtime.rememberUpdatedState(onBuscar)
    var ancho by remember { mutableStateOf(1) }
    // Mientras se arrastra, la bolita sigue al dedo y se enseña la hora a la que se va a
    // saltar; el salto se hace UNA vez, al soltar (antes saltaba a cada milímetro y era
    // imposible atinar). La zona que se puede tocar es bastante más alta que la línea.
    var arrastre by remember { mutableStateOf<Float?>(null) }
    // En directo no hay nada que buscar: la línea va entera, que es lo que significa ir en vivo.
    val fraccion = when {
        e.esDirecto -> 1f
        else -> arrastre ?: (e.posicionMs.toFloat() / total).coerceIn(0f, 1f)
    }
    Column(Modifier.fillMaxWidth()) {
        // La hora a la que se va a saltar, solo mientras se arrastra (el hueco se reserva
        // siempre para que la tarjeta no dé un brinco al aparecer)
        if (!e.esDirecto) Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
            arrastre?.let {
                Text(
                    reloj((total * it).toLong()) + " / " + reloj(e.duracionMs),
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().height(if (e.esDirecto) 18.dp else 34.dp)
                .onSizeChanged { ancho = it.width.coerceAtLeast(1) }
                .pointerInput(total, e.esDirecto) {
                    if (e.esDirecto) return@pointerInput
                    detectTapGestures { p -> buscar((total * (p.x / ancho).coerceIn(0f, 1f)).toLong()) }
                }
                .pointerInput(total, e.esDirecto) {
                    if (e.esDirecto) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { p ->
                            arrastre = (p.x / ancho).coerceIn(0f, 1f)
                            previaDeArrastre.value = (total * (arrastre ?: 0f)).toLong()
                        },
                        onDragEnd = {
                            arrastre?.let { buscar((total * it).toLong()) }
                            arrastre = null; previaDeArrastre.value = -1L
                        },
                        onDragCancel = { arrastre = null; previaDeArrastre.value = -1L }
                    ) { cambio, _ ->
                        arrastre = (cambio.position.x / ancho).coerceIn(0f, 1f)
                        previaDeArrastre.value = (total * (arrastre ?: 0f)).toLong()
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val gordo = arrastre != null
            Box(Modifier.fillMaxWidth().height(if (gordo) 6.dp else 4.dp).clip(CircleShape).background(Color(0x2EFFFFFF)))
            Box(Modifier.fillMaxWidth(fraccion).height(if (gordo) 6.dp else 4.dp).clip(CircleShape).background(JfGradient))
            Box(Modifier.fillMaxWidth(fraccion), contentAlignment = Alignment.CenterEnd) {
                // La bolita, con su halo azul alrededor; crece mientras se arrastra
                val t = if (gordo) 24.dp else 16.dp
                Box(Modifier.size(t), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(t).clip(CircleShape).background(JfBlue.copy(alpha = 0.28f)))
                    Box(Modifier.size(if (gordo) 16.dp else 11.dp).clip(CircleShape).background(Color.White))
                }
            }
        }
    }
}

private fun reloj(ms: Long): String {
    if (ms <= 0) return "00:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun velocidadComoTexto(v: Float): String =
    if (v == v.toInt().toFloat()) "${v.toInt()}x" else "${v}x".replace(".0x", "x")

// ===================================================================== el panel flotante
/**
 * El panel que sale sobre los mandos al pulsar Audio, Subtítulos, Velocidad o Datos.
 *
 * Es el mismo para la tele y para el cine, y es mucho mejor que el cuadro gris del sistema:
 * se queda encima de la imagen, enseña la insignia de cada pista (el códec, el formato del
 * subtítulo) y marca la elegida con el degradado de Jellyfin.
 */
@Composable
fun PanelFlotante(
    e: EstadoDirecto,
    onElige: (String) -> Unit,
    onCerrar: () -> Unit,
    aLaIzquierda: Boolean = false
) {
    if (e.panel.isBlank()) return
    val titulo = when (e.panel) {
        "audio" -> "PISTA DE AUDIO"
        "subs" -> "SUBTÍTULOS"
        "velocidad" -> "VELOCIDAD"
        else -> "INFORMACIÓN TÉCNICA"
    }
    // El fondo cierra el panel al tocarlo, pero no coge el foco del mando: se lo quedan las opciones
    Box(Modifier.fillMaxSize().focusProperties { canFocus = false }.clickable(onClick = onCerrar)) {
        Column(
            // En la tele sale a la izquierda, porque la derecha la ocupa el zapeo
            Modifier.align(if (aLaIzquierda) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(start = if (aLaIzquierda) 22.dp else 0.dp, end = if (aLaIzquierda) 0.dp else 18.dp, bottom = 118.dp)
                .width(280.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xEB101218))
                .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    titulo,
                    color = JfMuted, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp,
                    modifier = Modifier.weight(1f)
                )
                if (e.panel == "datos" && e.formato.isNotBlank()) {
                    Text(
                        e.formato,
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(JfGradient)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
            Spacer(Modifier.height(6.dp))

            if (e.panel == "datos") {
                // Con el mando: la lista coge el foco y arriba/abajo la van pasando
                val paso = rememberScrollState()
                val ambito = androidx.compose.runtime.rememberCoroutineScope()
                Column(
                    Modifier.heightIn(max = 320.dp)
                        .onKeyEvent { k ->
                            if (k.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onKeyEvent false
                            when (k.key) {
                                androidx.compose.ui.input.key.Key.DirectionDown -> {
                                    if (paso.value >= paso.maxValue) false
                                    else { ambito.launch { paso.animateScrollTo((paso.value + 160).coerceAtMost(paso.maxValue)) }; true }
                                }
                                androidx.compose.ui.input.key.Key.DirectionUp -> {
                                    if (paso.value <= 0) false
                                    else { ambito.launch { paso.animateScrollTo((paso.value - 160).coerceAtLeast(0)) }; true }
                                }
                                else -> false
                            }
                        }
                        .focusable()
                        .verticalScroll(paso)
                ) {
                    e.datos.forEach { (que, valor) ->
                        if (que.startsWith("§")) {
                            // Título de apartado
                            Text(
                                que.drop(1).uppercase(), color = JfBlue, fontSize = 11.sp,
                                fontWeight = FontWeight.Black, letterSpacing = 1.2.sp,
                                modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 3.dp)
                            )
                            return@forEach
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            // El nombre del dato no se parte nunca: manda él y el valor se
                            // acomoda en lo que queda, aunque tenga que bajar de línea.
                            Text(
                                que, color = JfMuted, fontSize = 12.5.sp,
                                maxLines = 1, softWrap = false
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                valor, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End, modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            } else {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (e.opciones.isEmpty()) {
                        Text("No hay nada que elegir aquí.", color = JfMuted, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                    }
                    e.opciones.forEach { o -> FilaDeOpcion(o) { onElige(o.id) } }
                }
            }
        }
    }
}

@Composable
private fun FilaDeOpcion(o: Opcion, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (o.elegida) Modifier.background(
                    Brush.horizontalGradient(listOf(JfPurple.copy(alpha = 0.35f), JfBlue.copy(alpha = 0.35f)))
                ) else Modifier
            )
            .focoTv().clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            o.texto,
            color = Color.White, fontSize = 13.5.sp,
            fontWeight = if (o.elegida) FontWeight.Bold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (o.insignia.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                o.insignia,
                color = if (o.elegida) Color(0xFF05080C) else JfMuted,
                fontSize = 10.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.clip(RoundedCornerShape(5.dp))
                    .background(if (o.elegida) JfBlue else Color(0x1FFFFFFF))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}


/**
 * Aviso propio de AURA dentro del reproductor (sustituye al cuadro gris del sistema, que en
 * Fire TV rompía el tema oscuro y no dejaba ver qué botón estaba enfocado). Un solo botón,
 * siempre resaltado: con el mando se acepta con OK o con Atrás.
 */
@Composable
fun CuadroDeAura(titulo: String, texto: String, onAceptar: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.padding(24.dp).widthIn(max = 460.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF16181F))
                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(18.dp))
                .padding(22.dp)
        ) {
            if (titulo.isNotBlank()) {
                Text(titulo, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(10.dp))
            }
            Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                Text(texto, color = Color(0xFFD5D9E2), fontSize = 14.sp, lineHeight = 20.sp)
            }
            Spacer(Modifier.height(18.dp))
            Box(
                Modifier.align(Alignment.End)
                    .clip(RoundedCornerShape(50))
                    .background(JfGradient)
                    .border(2.dp, Color.White, RoundedCornerShape(50))
                    .clickable(onClick = onAceptar)
                    .padding(horizontal = 26.dp, vertical = 10.dp)
            ) { Text("Aceptar", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        }
    }
}


/**
 * Fila de botones que se desliza con el dedo. Cuando quedan botones escondidos a la derecha
 * (o a la izquierda) se difumina ese borde y se pinta una flechita: así se ve que hay más.
 */
fun Modifier.filaQueDesliza(): Modifier = this.composed {
    val estado = rememberScrollState()
    Modifier.drawWithContent {
        drawContent()
        val ancho = 34.dp.toPx()
        val fondo = Color(0xF2101218)
        fun flecha(x: Float, haciaDerecha: Boolean) {
            val m = size.height / 2
            val t = 5.dp.toPx()
            val d = if (haciaDerecha) 1f else -1f
            val trazo = androidx.compose.ui.graphics.Path().apply {
                moveTo(x - d * t / 2, m - t); lineTo(x + d * t / 2, m); lineTo(x - d * t / 2, m + t)
            }
            drawPath(trazo, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        if (estado.canScrollForward) {
            drawRect(
                Brush.horizontalGradient(listOf(Color.Transparent, fondo), startX = size.width - ancho, endX = size.width),
                topLeft = androidx.compose.ui.geometry.Offset(size.width - ancho, 0f),
                size = androidx.compose.ui.geometry.Size(ancho, size.height)
            )
            flecha(size.width - 8.dp.toPx(), true)
        }
        if (estado.canScrollBackward) {
            drawRect(
                Brush.horizontalGradient(listOf(fondo, Color.Transparent), startX = 0f, endX = ancho),
                size = androidx.compose.ui.geometry.Size(ancho, size.height)
            )
            flecha(8.dp.toPx(), false)
        }
    }.horizontalScroll(estado)
}
