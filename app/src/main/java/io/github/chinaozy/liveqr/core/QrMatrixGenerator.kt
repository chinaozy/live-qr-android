package io.github.chinaozy.liveqr.core

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

data class QrMatrix(
    val size: Int,
    val modules: ByteArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int = 31 * size + modules.contentHashCode()
}

object QrMatrixGenerator {
    fun encode(text: String): QrMatrix {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 0,
        )
        val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val size = bitMatrix.width
        val modules = ByteArray(size * size)
        for (y in 0 until size) {
            val rowOffset = y * size
            for (x in 0 until size) {
                modules[rowOffset + x] = if (bitMatrix.get(x, y)) 1 else 0
            }
        }
        return QrMatrix(size = size, modules = modules)
    }

    fun renderUiBitmap(
        matrix: QrMatrix,
        targetSizePx: Int = 720,
        quietZoneModules: Int = 2,
    ): Bitmap {
        val fullModules = matrix.size + quietZoneModules * 2
        val scale = (targetSizePx / fullModules).coerceAtLeast(1)
        val bmpSize = fullModules * scale
        val pixels = IntArray(bmpSize * bmpSize)
        pixels.fill(Color.WHITE)

        val size = matrix.size
        val modules = matrix.modules
        for (r in 0 until size) {
            val pyStart = (r + quietZoneModules) * scale
            for (c in 0 until size) {
                if (modules[r * size + c].toInt() == 1) {
                    val pxStart = (c + quietZoneModules) * scale
                    for (dy in 0 until scale) {
                        val rowBase = (pyStart + dy) * bmpSize + pxStart
                        for (dx in 0 until scale) {
                            pixels[rowBase + dx] = Color.BLACK
                        }
                    }
                }
            }
        }

        return Bitmap.createBitmap(pixels, bmpSize, bmpSize, Bitmap.Config.ARGB_8888)
    }
}
