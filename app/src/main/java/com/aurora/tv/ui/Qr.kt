package com.aurora.tv.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Código QR dibujado en el propio aparato (sin internet). Sirve para que el proveedor autorice
 * el aparato con la cámara, y para la entrada por código cuando se active en el plugin.
 */
@Composable
fun CodigoQr(texto: String, tamano: Dp, modifier: Modifier = Modifier) {
    val bmp = remember(texto) { qr(texto, 420) }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Código QR: $texto",
            modifier = modifier.size(tamano).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp)
        )
    }
}

private fun qr(texto: String, px: Int): Bitmap? = runCatching {
    val matriz = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, px, px, mapOf(EncodeHintType.MARGIN to 1))
    val pixeles = IntArray(px * px)
    for (y in 0 until px) {
        val fila = y * px
        for (x in 0 until px) {
            pixeles[fila + x] = if (matriz.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    Bitmap.createBitmap(pixeles, px, px, Bitmap.Config.ARGB_8888)
}.getOrNull()
