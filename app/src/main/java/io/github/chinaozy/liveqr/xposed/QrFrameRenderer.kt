package io.github.chinaozy.liveqr.xposed

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.ImageFormat
import io.github.chinaozy.liveqr.core.NoQrMode
import io.github.chinaozy.liveqr.ipc.IpcContract
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.LinkedHashMap
import kotlin.math.min
import kotlin.math.roundToInt

data class PreviewQrRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/**
 * Pure Kotlin math helpers for NV21 & YUV_420_888 plane synthesis so unit tests
 * can verify stride/chroma/QR geometry on the JVM without Android graphics classes.
 */
object QrFrameMath {
    private const val LUMA_WHITE: Byte = 0xFF.toByte()
    private const val LUMA_BLACK: Byte = 0x00.toByte()
    private const val LUMA_PLACEHOLDER_BG: Byte = 0xEB.toByte()
    private const val LUMA_PLACEHOLDER_BORDER: Byte = 0xA0.toByte()
    private const val CHROMA_NEUTRAL: Byte = 0x80.toByte()
    private const val QUIET_ZONE_MODULES = 2

    fun computePreviewQrRect(
        surfW: Int,
        surfH: Int,
        displayW: Int,
        displayH: Int,
        qrScale: Float,
    ): PreviewQrRect {
        val w = surfW.coerceAtLeast(1).toFloat()
        val h = surfH.coerceAtLeast(1).toFloat()
        val dw = displayW.coerceAtLeast(1).toFloat()
        val dh = displayH.coerceAtLeast(1).toFloat()
        val scale = qrScale.coerceIn(0.35f, 0.90f)

        val isPortraitDisplay = dh > dw
        val isLandscapeBuffer = w > h

        if (isPortraitDisplay && isLandscapeBuffer) {
            val bufRatio = w / h
            val stretch = bufRatio * bufRatio
            val visibleWidthFrac = ((dw / dh) * bufRatio).coerceIn(0.4f, 1.0f)
            val qrW = (w * visibleWidthFrac * scale).coerceAtLeast(16f)
            val qrH = (qrW / stretch).coerceAtMost(h * 0.92f).coerceAtLeast(16f)
            return PreviewQrRect(
                left = (w - qrW) / 2f,
                top = (h - qrH) / 2f,
                width = qrW,
                height = qrH,
            )
        }

        if (!isPortraitDisplay && h > w) {
            val bufRatio = h / w
            val stretch = bufRatio * bufRatio
            val visibleHeightFrac = ((dh / dw) * bufRatio).coerceIn(0.4f, 1.0f)
            val qrH = (h * visibleHeightFrac * scale).coerceAtLeast(16f)
            val qrW = (qrH / stretch).coerceAtMost(w * 0.92f).coerceAtLeast(16f)
            return PreviewQrRect(
                left = (w - qrW) / 2f,
                top = (h - qrH) / 2f,
                width = qrW,
                height = qrH,
            )
        }

        val side = min(w, h) * scale
        return PreviewQrRect(
            left = (w - side) / 2f,
            top = (h - side) / 2f,
            width = side,
            height = side,
        )
    }

    fun sampleLumaAt(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        state: IpcContract.VirtualCamState,
    ): Byte {
        if (!state.hasQr) {
            return if (state.noQrMode == NoQrMode.BLACK.wireValue) {
                LUMA_BLACK
            } else {
                // PLACEHOLDER: light gray square frame on off-white background
                val side = (min(width, height) * 0.56f).roundToInt().coerceAtLeast(16)
                val left = (width - side) / 2
                val top = (height - side) / 2
                val border = (side / 28).coerceAtLeast(2)
                val inOuter = x in left until (left + side) && y in top until (top + side)
                val inInner = x in (left + border) until (left + side - border) &&
                    y in (top + border) until (top + side - border)
                if (inOuter && !inInner) LUMA_PLACEHOLDER_BORDER else LUMA_PLACEHOLDER_BG
            }
        }

        val qrSize = state.qrMatrixSize
        val totalModules = qrSize + QUIET_ZONE_MODULES * 2
        val sidePx = (min(width, height) * state.qrScale.coerceIn(0.35f, 0.90f))
            .roundToInt()
            .coerceAtLeast(totalModules)
        val left = (width - sidePx) / 2
        val top = (height - sidePx) / 2

        if (x < left || x >= left + sidePx || y < top || y >= top + sidePx) {
            return LUMA_WHITE
        }

        val rawCol = ((x - left) * totalModules) / sidePx - QUIET_ZONE_MODULES
        val row = ((y - top) * totalModules) / sidePx - QUIET_ZONE_MODULES
        if (rawCol < 0 || rawCol >= qrSize || row < 0 || row >= qrSize) {
            return LUMA_WHITE
        }

        val col = if (state.mirrorHorizontal) (qrSize - 1 - rawCol) else rawCol
        val isDark = state.qrMatrixBytes[row * qrSize + col].toInt() == 1
        return if (isDark) LUMA_BLACK else LUMA_WHITE
    }

    fun renderNv21(
        width: Int,
        height: Int,
        state: IpcContract.VirtualCamState,
        dest: ByteArray? = null,
    ): ByteArray {
        val ySize = width * height
        val uvSize = ((width + 1) / 2) * ((height + 1) / 2) * 2
        val totalSize = ySize + uvSize
        val out = if (dest != null && dest.size >= totalSize) dest else ByteArray(totalSize)

        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                out[rowOffset + x] = sampleLumaAt(x, y, width, height, state)
            }
        }
        out.fill(CHROMA_NEUTRAL, ySize, totalSize)
        return out
    }

    fun renderYuv420Plane(
        width: Int,
        height: Int,
        planeIndex: Int,
        rowStride: Int,
        pixelStride: Int,
        capacity: Int,
        state: IpcContract.VirtualCamState,
    ): ByteArray {
        val out = ByteArray(capacity)
        if (planeIndex != 0) {
            // Neutral gray chroma for both U and V planes
            out.fill(CHROMA_NEUTRAL)
            return out
        }

        out.fill(if (!state.hasQr && state.noQrMode == NoQrMode.BLACK.wireValue) LUMA_BLACK else LUMA_WHITE)
        val safeRowStride = rowStride.coerceAtLeast(width * pixelStride.coerceAtLeast(1))
        val safePixelStride = pixelStride.coerceAtLeast(1)

        for (y in 0 until height) {
            val rowBase = y * safeRowStride
            if (rowBase >= capacity) break
            for (x in 0 until width) {
                val idx = rowBase + x * safePixelStride
                if (idx >= capacity) break
                out[idx] = sampleLumaAt(x, y, width, height, state)
            }
        }
        return out
    }
}

object QrFrameRenderer {
    private data class BufferCacheKey(
        val seq: Long,
        val enabled: Boolean,
        val noQrMode: Int,
        val qrScaleBits: Int,
        val mirror: Boolean,
        val width: Int,
        val height: Int,
        val format: Int,
        val planeIndex: Int,
        val rowStride: Int,
        val pixelStride: Int,
        val capacity: Int,
    )

    private data class BitmapCacheKey(
        val seq: Long,
        val noQrMode: Int,
        val qrScaleBits: Int,
        val mirror: Boolean,
        val width: Int,
        val height: Int,
        val displayWidth: Int,
        val displayHeight: Int,
    )

    private const val MAX_CACHE_ENTRIES = 16

    private val bufferCache = object : LinkedHashMap<BufferCacheKey, ByteBuffer>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BufferCacheKey, ByteBuffer>?): Boolean =
            size > MAX_CACHE_ENTRIES
    }

    private val nv21Cache = object : LinkedHashMap<BitmapCacheKey, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BitmapCacheKey, ByteArray>?): Boolean =
            size > 8
    }

    private var lastBitmapKey: BitmapCacheKey? = null
    private var lastBitmap: Bitmap? = null

    @Synchronized
    fun getPreviewBitmap(
        state: IpcContract.VirtualCamState,
        width: Int,
        height: Int,
        displayWidth: Int = width,
        displayHeight: Int = height,
    ): Bitmap {
        val safeW = width.coerceAtLeast(64)
        val safeH = height.coerceAtLeast(64)
        val safeDispW = displayWidth.coerceAtLeast(1)
        val safeDispH = displayHeight.coerceAtLeast(1)
        val key = BitmapCacheKey(
            seq = if (state.hasQr) state.seq else 0L,
            noQrMode = state.noQrMode,
            qrScaleBits = state.qrScale.toBits(),
            mirror = state.mirrorHorizontal,
            width = safeW,
            height = safeH,
            displayWidth = safeDispW,
            displayHeight = safeDispH,
        )
        val cached = lastBitmap
        if (lastBitmapKey == key && cached != null && !cached.isRecycled) {
            return cached
        }

        val bitmap = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        if (!state.hasQr) {
            if (state.noQrMode == NoQrMode.BLACK.wireValue) {
                bitmap.eraseColor(Color.BLACK)
            } else {
                bitmap.eraseColor(Color.rgb(245, 246, 250))
                val canvas = Canvas(bitmap)
                val rect = QrFrameMath.computePreviewQrRect(
                    surfW = safeW,
                    surfH = safeH,
                    displayW = safeDispW,
                    displayH = safeDispH,
                    qrScale = 0.56f,
                )
                val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(190, 196, 208)
                    style = Paint.Style.STROKE
                    strokeWidth = (min(rect.width, rect.height) / 24f).coerceAtLeast(3f)
                }
                canvas.drawRect(rect.left, rect.top, rect.left + rect.width, rect.top + rect.height, framePaint)
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(107, 114, 128)
                    textAlign = Paint.Align.CENTER
                    textSize = (rect.height / 9f).coerceAtLeast(18f)
                }
                canvas.save()
                if (rect.height > 0f && rect.width != rect.height) {
                    canvas.scale(rect.width / rect.height, 1f, safeW / 2f, safeH / 2f)
                }
                canvas.drawText("等待接收二维码…", safeW / 2f, safeH / 2f + textPaint.textSize / 3f, textPaint)
                canvas.restore()
            }
        } else {
            bitmap.eraseColor(Color.WHITE)
            val qrSize = state.qrMatrixSize
            val quiet = 2
            val totalModules = qrSize + quiet * 2
            val rect = QrFrameMath.computePreviewQrRect(
                surfW = safeW,
                surfH = safeH,
                displayW = safeDispW,
                displayH = safeDispH,
                qrScale = state.qrScale,
            )

            val canvas = Canvas(bitmap)
            val blackPaint = Paint().apply {
                color = Color.BLACK
                style = Paint.Style.FILL
                isAntiAlias = false
            }
            val modules = state.qrMatrixBytes
            val moduleW = rect.width / totalModules.toFloat()
            val moduleH = rect.height / totalModules.toFloat()
            for (r in 0 until qrSize) {
                val pyTop = rect.top + (r + quiet) * moduleH
                val pyBottom = rect.top + (r + quiet + 1) * moduleH
                for (c in 0 until qrSize) {
                    val srcCol = if (state.mirrorHorizontal) (qrSize - 1 - c) else c
                    if (modules[r * qrSize + srcCol].toInt() == 1) {
                        val pxLeft = rect.left + (c + quiet) * moduleW
                        val pxRight = rect.left + (c + quiet + 1) * moduleW
                        canvas.drawRect(pxLeft, pyTop, pxRight, pyBottom, blackPaint)
                    }
                }
            }
        }

        lastBitmapKey = key
        lastBitmap = bitmap
        return bitmap
    }

    @Synchronized
    fun copyNv21Into(
        state: IpcContract.VirtualCamState,
        width: Int,
        height: Int,
        dest: ByteArray,
    ) {
        if (width <= 0 || height <= 0) return
        val key = BitmapCacheKey(
            seq = if (state.hasQr) state.seq else 0L,
            noQrMode = state.noQrMode,
            qrScaleBits = state.qrScale.toBits(),
            mirror = state.mirrorHorizontal,
            width = width,
            height = height,
            displayWidth = width,
            displayHeight = height,
        )
        val cached = nv21Cache[key] ?: QrFrameMath.renderNv21(width, height, state).also {
            nv21Cache[key] = it
        }
        val copyLen = min(dest.size, cached.size)
        System.arraycopy(cached, 0, dest, 0, copyLen)
    }

    @Synchronized
    fun getYuv420PlaneBuffer(
        state: IpcContract.VirtualCamState,
        width: Int,
        height: Int,
        planeIndex: Int,
        rowStride: Int,
        pixelStride: Int,
        capacity: Int,
    ): ByteBuffer {
        val key = BufferCacheKey(
            seq = if (state.hasQr) state.seq else 0L,
            enabled = state.enabled,
            noQrMode = state.noQrMode,
            qrScaleBits = state.qrScale.toBits(),
            mirror = state.mirrorHorizontal,
            width = width,
            height = height,
            format = ImageFormat.YUV_420_888,
            planeIndex = planeIndex,
            rowStride = rowStride,
            pixelStride = pixelStride,
            capacity = capacity,
        )
        val existing = bufferCache[key]
        if (existing != null) {
            return existing.duplicate().apply { clear() }
        }

        val bytes = QrFrameMath.renderYuv420Plane(
            width = width,
            height = height,
            planeIndex = planeIndex,
            rowStride = rowStride,
            pixelStride = pixelStride,
            capacity = capacity,
            state = state,
        )
        val direct = ByteBuffer.allocateDirect(bytes.size)
        direct.put(bytes)
        direct.flip()
        bufferCache[key] = direct
        return direct.duplicate().apply { clear() }
    }

    @Synchronized
    fun getJpegBuffer(
        state: IpcContract.VirtualCamState,
        width: Int,
        height: Int,
    ): ByteBuffer {
        val key = BufferCacheKey(
            seq = if (state.hasQr) state.seq else 0L,
            enabled = state.enabled,
            noQrMode = state.noQrMode,
            qrScaleBits = state.qrScale.toBits(),
            mirror = state.mirrorHorizontal,
            width = width,
            height = height,
            format = ImageFormat.JPEG,
            planeIndex = 0,
            rowStride = 0,
            pixelStride = 0,
            capacity = 0,
        )
        val existing = bufferCache[key]
        if (existing != null) {
            return existing.duplicate().apply { clear() }
        }

        val bmp = getPreviewBitmap(state, width, height)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 95, baos)
        val jpegBytes = baos.toByteArray()
        val direct = ByteBuffer.allocateDirect(jpegBytes.size)
        direct.put(jpegBytes)
        direct.flip()
        bufferCache[key] = direct
        return direct.duplicate().apply { clear() }
    }
}
