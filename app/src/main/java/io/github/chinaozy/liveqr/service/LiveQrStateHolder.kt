package io.github.chinaozy.liveqr.service

import android.content.Context
import android.content.Intent
import io.github.chinaozy.liveqr.core.AppConfig
import io.github.chinaozy.liveqr.core.AppConfigStore
import io.github.chinaozy.liveqr.core.QrMatrix
import io.github.chinaozy.liveqr.ipc.IpcContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionStatus(val label: String) {
    IDLE("未连接"),
    CONNECTING("连接中…"),
    ONLINE("加密在线"),
    RECONNECTING("重连中…"),
    ERROR("连接异常"),
}

data class LiveQrRuntimeState(
    val config: AppConfig = AppConfig(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.IDLE,
    val statusMessage: String = "就绪",
    val seq: Long = 0L,
    val plainText: String = "",
    val qrMatrix: QrMatrix? = null,
    val serviceRunning: Boolean = false,
    val viewers: Int = 0,
    val lastError: String? = null,
) {
    fun toVirtualCamState(): IpcContract.VirtualCamState {
        val matrix = qrMatrix
        return IpcContract.VirtualCamState(
            enabled = config.virtualCamEnabled,
            noQrMode = config.noQrMode.wireValue,
            qrScale = config.qrScale,
            mirrorHorizontal = config.mirrorHorizontal,
            seq = if (matrix != null) seq else 0L,
            qrMatrixSize = matrix?.size ?: 0,
            qrMatrixBytes = matrix?.modules ?: ByteArray(0),
        )
    }
}

object LiveQrStateHolder {
    private val _state = MutableStateFlow(LiveQrRuntimeState())
    val state: StateFlow<LiveQrRuntimeState> = _state.asStateFlow()

    @Volatile
    private var initialized = false

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val cfg = AppConfigStore(context.applicationContext).load()
            _state.update { it.copy(config = cfg) }
            initialized = true
        }
    }

    fun updateConfig(context: Context, config: AppConfig) {
        ensureInitialized(context)
        AppConfigStore(context.applicationContext).save(config)
        _state.update { it.copy(config = config) }
        publishToIpc(context)
    }

    fun updateQr(
        context: Context,
        seq: Long,
        plainText: String,
        matrix: QrMatrix,
        viewers: Int,
    ) {
        ensureInitialized(context)
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.ONLINE,
                statusMessage = "加密在线",
                seq = seq,
                plainText = plainText,
                qrMatrix = matrix,
                viewers = viewers,
                lastError = null,
            )
        }
        publishToIpc(context)
    }

    fun clearQr(
        context: Context,
        seq: Long,
        viewers: Int,
    ) {
        ensureInitialized(context)
        _state.update {
            it.copy(
                seq = seq,
                plainText = "",
                qrMatrix = null,
                viewers = viewers,
                lastError = null,
            )
        }
        publishToIpc(context)
    }

    fun updateConnection(
        status: ConnectionStatus,
        message: String,
        viewers: Int? = null,
        error: String? = null,
    ) {
        _state.update {
            it.copy(
                connectionStatus = status,
                statusMessage = message,
                viewers = viewers ?: it.viewers,
                lastError = error,
            )
        }
    }

    fun setServiceRunning(running: Boolean) {
        _state.update { it.copy(serviceRunning = running) }
    }

    fun getVirtualCamState(context: Context): IpcContract.VirtualCamState {
        ensureInitialized(context)
        return _state.value.toVirtualCamState()
    }

    fun publishToIpc(context: Context) {
        val appContext = context.applicationContext
        val camState = getVirtualCamState(appContext)
        try {
            appContext.contentResolver.notifyChange(IpcContract.STATE_URI, null)
        } catch (_: Throwable) {
        }
        broadcastState(appContext, camState)
    }

    fun broadcastState(
        context: Context,
        camState: IpcContract.VirtualCamState = getVirtualCamState(context),
    ) {
        try {
            val intent = Intent(IpcContract.ACTION_STATE_UPDATE).apply {
                putExtra(IpcContract.EXTRA_STATE_BUNDLE, camState.toBundle())
            }
            context.applicationContext.sendBroadcast(intent)
        } catch (_: Throwable) {
        }
    }
}
