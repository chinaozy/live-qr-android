package io.github.chinaozy.liveqr.ipc

import android.net.Uri
import android.os.Bundle

object IpcContract {
    const val AUTHORITY = "io.github.chinaozy.liveqr.provider"
    val STATE_URI: Uri = Uri.parse("content://$AUTHORITY/state")

    const val METHOD_GET_STATE = "get_state"

    const val ACTION_STATE_UPDATE = "io.github.chinaozy.liveqr.ACTION_STATE_UPDATE"
    const val ACTION_REQUEST_STATE = "io.github.chinaozy.liveqr.ACTION_REQUEST_STATE"

    const val EXTRA_STATE_BUNDLE = "state_bundle"

    private const val KEY_ENABLED = "enabled"
    private const val KEY_NO_QR_MODE = "no_qr_mode"
    private const val KEY_QR_SCALE = "qr_scale"
    private const val KEY_MIRROR_HORIZONTAL = "mirror_horizontal"
    private const val KEY_SEQ = "seq"
    private const val KEY_QR_MATRIX_SIZE = "qr_matrix_size"
    private const val KEY_QR_MATRIX_BYTES = "qr_matrix_bytes"

    data class VirtualCamState(
        val enabled: Boolean = true,
        val noQrMode: Int = 0,
        val qrScale: Float = 0.62f,
        val mirrorHorizontal: Boolean = false,
        val seq: Long = 0L,
        val qrMatrixSize: Int = 0,
        val qrMatrixBytes: ByteArray = ByteArray(0),
    ) {
        val hasQr: Boolean
            get() = seq > 0L && qrMatrixSize > 0 && qrMatrixBytes.size == qrMatrixSize * qrMatrixSize

        fun toBundle(): Bundle = Bundle().apply {
            putBoolean(KEY_ENABLED, enabled)
            putInt(KEY_NO_QR_MODE, noQrMode)
            putFloat(KEY_QR_SCALE, qrScale)
            putBoolean(KEY_MIRROR_HORIZONTAL, mirrorHorizontal)
            putLong(KEY_SEQ, seq)
            putInt(KEY_QR_MATRIX_SIZE, qrMatrixSize)
            putByteArray(KEY_QR_MATRIX_BYTES, qrMatrixBytes)
        }

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is VirtualCamState) return false
            return enabled == other.enabled &&
                noQrMode == other.noQrMode &&
                qrScale == other.qrScale &&
                mirrorHorizontal == other.mirrorHorizontal &&
                seq == other.seq &&
                qrMatrixSize == other.qrMatrixSize &&
                qrMatrixBytes.contentEquals(other.qrMatrixBytes)
        }

        override fun hashCode(): Int {
            var result = enabled.hashCode()
            result = 31 * result + noQrMode
            result = 31 * result + qrScale.hashCode()
            result = 31 * result + mirrorHorizontal.hashCode()
            result = 31 * result + seq.hashCode()
            result = 31 * result + qrMatrixSize
            result = 31 * result + qrMatrixBytes.contentHashCode()
            return result
        }

        companion object {
            fun fromBundle(bundle: Bundle?): VirtualCamState {
                if (bundle == null) return VirtualCamState()
                val size = bundle.getInt(KEY_QR_MATRIX_SIZE, 0)
                val bytes = bundle.getByteArray(KEY_QR_MATRIX_BYTES) ?: ByteArray(0)
                return VirtualCamState(
                    enabled = bundle.getBoolean(KEY_ENABLED, true),
                    noQrMode = bundle.getInt(KEY_NO_QR_MODE, 0),
                    qrScale = bundle.getFloat(KEY_QR_SCALE, 0.62f).coerceIn(0.35f, 0.90f),
                    mirrorHorizontal = bundle.getBoolean(KEY_MIRROR_HORIZONTAL, false),
                    seq = bundle.getLong(KEY_SEQ, 0L),
                    qrMatrixSize = size,
                    qrMatrixBytes = bytes,
                )
            }
        }
    }
}
