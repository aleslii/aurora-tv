package com.aurora.tv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * LA AURORA DE LA PANTALLA DE ENTRADA.
 *
 * Es lo primero que ve quien abre la app, así que merece estar bien hecho. No es una imagen
 * metida en la app: está dibujada por la propia app, con los colores de Jellyfin (el morado
 * #AA5CC3 y el azul #00A4DC). Por eso no pesa nada, se ve nítida en cualquier pantalla —de un
 * móvil a una tele 4K— y se mueve despacio, sin dar la nota.
 *
 * Son tres cintas de luz que ondulan a distinta velocidad sobre un cielo oscuro con estrellas.
 * El brillo está hecho dibujando cada cinta varias veces, cada vez más ancha y más tenue:
 * así hay halo de verdad sin necesitar efectos que los aparatos antiguos no admiten.
 */
@Composable
fun CieloAurora(modifier: Modifier = Modifier) {
    val reloj = rememberInfiniteTransition(label = "aurora")
    val fase by reloj.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "fase"
    )

    // Las estrellas se sortean una sola vez y se quedan quietas
    val estrellas = remember0()

    Box(
        modifier.background(
            Brush.verticalGradient(listOf(Color(0xFF0B0B14), Color(0xFF10101A), Color(0xFF0A0A10)))
        )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            // Resplandor de fondo, como el que deja la aurora sobre el horizonte
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(JfPurple.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.3f, size.height * 0.45f),
                    radius = size.minDimension * 0.9f
                ),
                radius = size.minDimension * 0.9f,
                center = Offset(size.width * 0.3f, size.height * 0.45f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(JfBlue.copy(alpha = 0.18f), Color.Transparent),
                    center = Offset(size.width * 0.75f, size.height * 0.6f),
                    radius = size.minDimension * 0.8f
                ),
                radius = size.minDimension * 0.8f,
                center = Offset(size.width * 0.75f, size.height * 0.6f)
            )

            estrellas.forEach { (px, py, a) ->
                drawCircle(
                    Color.White.copy(alpha = a * (0.55f + 0.45f * sin(fase * 1.7f + px * 12f))),
                    radius = if (a > 0.6f) 1.8f else 1.1f,
                    center = Offset(size.width * px, size.height * py)
                )
            }

            // Las tres cintas: cada una con su altura, su onda y su velocidad
            cinta(fase, 0.42f, 0.085f, 1.0f, 26f, listOf(JfPurple, JfBlue))
            cinta(fase * 1.35f + 1.2f, 0.52f, 0.065f, 1.6f, 18f, listOf(JfBlue, Tecnico))
            cinta(fase * 0.8f + 2.6f, 0.62f, 0.05f, 0.8f, 12f, listOf(JfPurple, JfPurple, JfBlue))
        }
    }
}

/**
 * Una cinta de luz. Se dibuja cuatro veces: la más ancha y tenue hace de halo y la más fina y
 * viva, de filamento. Es la manera de tener brillo de verdad sin efectos modernos.
 */
private fun DrawScope.cinta(
    fase: Float,
    alturaRelativa: Float,
    amplitudRelativa: Float,
    ondas: Float,
    grosor: Float,
    colores: List<Color>
) {
    val base = size.height * alturaRelativa
    val amplitud = size.height * amplitudRelativa
    val camino = Path()
    val pasos = 48
    for (i in 0..pasos) {
        val t = i / pasos.toFloat()
        val x = -size.width * 0.05f + size.width * 1.1f * t
        val y = base + sin(t * ondas * 2f * PI.toFloat() + fase) * amplitud +
            sin(t * 5.3f + fase * 0.6f) * amplitud * 0.22f
        if (i == 0) camino.moveTo(x, y) else camino.lineTo(x, y)
    }
    val pincel = Brush.horizontalGradient(colores)
    // Del halo al filamento
    listOf(4.2f to 0.10f, 2.6f to 0.16f, 1.5f to 0.26f, 1f to 0.85f).forEach { (ancho, alfa) ->
        drawPath(
            camino,
            brush = pincel,
            alpha = alfa,
            style = Stroke(width = grosor * ancho, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        )
    }
}

/** Las estrellas, sorteadas una vez: posición x, posición y y cuánto brillan. */
@Composable
private fun remember0(): List<Triple<Float, Float, Float>> =
    androidx.compose.runtime.remember {
        val r = Random(20261210)
        List(46) { Triple(r.nextFloat(), r.nextFloat(), 0.25f + r.nextFloat() * 0.6f) }
    }

/** Alto cómodo para el cielo cuando va arriba del todo, en móvil. */
val ALTO_CIELO = 300.dp
