package io.github.chinaozy.liveqr.xposed

import io.github.chinaozy.liveqr.core.NoQrMode
import io.github.chinaozy.liveqr.core.QrMatrixGenerator
import io.github.chinaozy.liveqr.ipc.IpcContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrFrameRendererTest {

    private fun sampleQrState(mirror: Boolean = false): IpcContract.VirtualCamState {
        val matrix = QrMatrixGenerator.encode("https://example.com/qr-test")
        return IpcContract.VirtualCamState(
            enabled = true,
            noQrMode = NoQrMode.PASSTHROUGH.wireValue,
            qrScale = 0.6f,
            mirrorHorizontal = mirror,
            seq = 1L,
            qrMatrixSize = matrix.size,
            qrMatrixBytes = matrix.modules,
        )
    }

    @Test
    fun renderNv21HasSharpQrAndNeutralChroma() {
        val width = 160
        val height = 120
        val state = sampleQrState()
        val nv21 = QrFrameMath.renderNv21(width, height, state)

        val expectedLen = width * height + (width / 2) * (height / 2) * 2
        assertEquals(expectedLen, nv21.size)

        // Top-left corner outside QR region must be pure white (255)
        assertEquals(0xFF.toByte(), nv21[0])

        // Neutral chroma U/V = 128
        for (i in (width * height) until nv21.size) {
            assertEquals(0x80.toByte(), nv21[i])
        }

        // Center region must contain both black (0) and white (255) modules
        var blackCount = 0
        var whiteCount = 0
        for (y in 30 until 90) {
            for (x in 50 until 110) {
                when (nv21[y * width + x]) {
                    0x00.toByte() -> blackCount++
                    0xFF.toByte() -> whiteCount++
                }
            }
        }
        assertTrue("Expected black modules in center, got $blackCount", blackCount > 50)
        assertTrue("Expected white modules in center, got $whiteCount", whiteCount > 50)
    }

    @Test
    fun renderYuv420PlaneRespectsPaddedAndInterleavedStrides() {
        val width = 120
        val height = 80
        val state = sampleQrState()

        // Tight Y plane
        val yPlane = QrFrameMath.renderYuv420Plane(
            width = width,
            height = height,
            planeIndex = 0,
            rowStride = width,
            pixelStride = 1,
            capacity = width * height,
            state = state,
        )
        assertEquals(0xFF.toByte(), yPlane[0])

        // Padded Y plane (rowStride = width + 32)
        val paddedRowStride = width + 32
        val paddedY = QrFrameMath.renderYuv420Plane(
            width = width,
            height = height,
            planeIndex = 0,
            rowStride = paddedRowStride,
            pixelStride = 1,
            capacity = paddedRowStride * height,
            state = state,
        )
        var paddedBlack = 0
        for (y in 10 until 70) {
            for (x in 30 until 90) {
                if (paddedY[y * paddedRowStride + x] == 0x00.toByte()) {
                    paddedBlack++
                }
            }
        }
        assertTrue("Expected black modules in padded Y plane, got $paddedBlack", paddedBlack > 40)

        // Interleaved UV plane (pixelStride = 2)
        val uvCapacity = (width + 16) * (height / 2)
        val uvPlane = QrFrameMath.renderYuv420Plane(
            width = width / 2,
            height = height / 2,
            planeIndex = 1,
            rowStride = width + 16,
            pixelStride = 2,
            capacity = uvCapacity,
            state = state,
        )
        assertTrue(uvPlane.all { it == 0x80.toByte() })
    }

    @Test
    fun blackModeOutputsAllZeroLuma() {
        val state = IpcContract.VirtualCamState(
            enabled = true,
            noQrMode = NoQrMode.BLACK.wireValue,
            seq = 0L,
        )
        val nv21 = QrFrameMath.renderNv21(64, 64, state)
        for (i in 0 until 64 * 64) {
            assertEquals(0x00.toByte(), nv21[i])
        }
        for (i in 64 * 64 until nv21.size) {
            assertEquals(0x80.toByte(), nv21[i])
        }
    }

    @Test
    fun computePreviewQrRectCompensatesLandscapeBufferOnPortraitDisplay() {
        // 1920x1080 landscape camera buffer shown on 1080x2340 portrait screen
        val rTall = QrFrameMath.computePreviewQrRect(
            surfW = 1920,
            surfH = 1080,
            displayW = 1080,
            displayH = 2340,
            qrScale = 0.62f,
        )
        val bufRatio = 1920f / 1080f
        val expectedStretch = bufRatio * bufRatio
        assertEquals(expectedStretch, rTall.width / rTall.height, 0.02f)
        // Must fit within visible width (~1920 * (1080/2340) * (1920/1080) = 1575px)
        assertTrue("Expected qrW <= 1575, got ${rTall.width}", rTall.width <= 1575f)

        // 1280x720 buffer on 1080x1920 (exact 16:9 portrait screen)
        val r169 = QrFrameMath.computePreviewQrRect(
            surfW = 1280,
            surfH = 720,
            displayW = 1080,
            displayH = 1920,
            qrScale = 0.62f,
        )
        assertEquals(expectedStretch, r169.width / r169.height, 0.02f)

        // Same orientation (portrait buffer on portrait display) -> exact 1:1 square
        val rSamePortrait = QrFrameMath.computePreviewQrRect(
            surfW = 1080,
            surfH = 2340,
            displayW = 1080,
            displayH = 2340,
            qrScale = 0.62f,
        )
        assertEquals(rSamePortrait.width, rSamePortrait.height, 0.01f)

        // Same orientation (landscape buffer on landscape display) -> exact 1:1 square
        val rSameLandscape = QrFrameMath.computePreviewQrRect(
            surfW = 1920,
            surfH = 1080,
            displayW = 2340,
            displayH = 1080,
            qrScale = 0.62f,
        )
        assertEquals(rSameLandscape.width, rSameLandscape.height, 0.01f)
    }
}
