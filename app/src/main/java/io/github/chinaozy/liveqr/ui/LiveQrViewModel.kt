package io.github.chinaozy.liveqr.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.chinaozy.liveqr.core.AppConfig
import io.github.chinaozy.liveqr.core.ClearResult
import io.github.chinaozy.liveqr.core.HealthResult
import io.github.chinaozy.liveqr.core.LiveQrClient
import io.github.chinaozy.liveqr.core.LiveQrCrypto
import io.github.chinaozy.liveqr.core.ModuleActivationState
import io.github.chinaozy.liveqr.core.ModuleStatus
import io.github.chinaozy.liveqr.core.NoQrMode
import io.github.chinaozy.liveqr.core.PollResult
import io.github.chinaozy.liveqr.core.PushDeduplicator
import io.github.chinaozy.liveqr.core.PushResult
import io.github.chinaozy.liveqr.service.LiveQrForegroundService
import io.github.chinaozy.liveqr.service.LiveQrRuntimeState
import io.github.chinaozy.liveqr.service.LiveQrStateHolder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed class UiEvent {
    data class Toast(val message: String) : UiEvent()
    data class OpenWeChatTarget(val text: String) : UiEvent()
    data object OpenWeChatScanner : UiEvent()
}

class LiveQrViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val client = LiveQrClient()
    private val pushDeduplicator = PushDeduplicator()

    val runtimeState: StateFlow<LiveQrRuntimeState> = LiveQrStateHolder.state
    val activationState: StateFlow<ModuleActivationState> = ModuleStatus.activationState

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private val _lastSentText = MutableStateFlow("")
    val lastSentText: StateFlow<String> = _lastSentText.asStateFlow()

    private val _lastSentSeq = MutableStateFlow(0L)
    val lastSentSeq: StateFlow<Long> = _lastSentSeq.asStateFlow()

    private val _testingConnection = MutableStateFlow(false)
    val testingConnection: StateFlow<Boolean> = _testingConnection.asStateFlow()

    private var lastAutoOpenedSeq = 0L
    private var retryJob: Job? = null

    init {
        LiveQrStateHolder.ensureInitialized(appContext)
        val cfg = runtimeState.value.config
        if (cfg.isConfigured && !runtimeState.value.serviceRunning) {
            LiveQrForegroundService.start(appContext)
        }

        viewModelScope.launch {
            runtimeState.collect { st ->
                if (st.config.autoOpenWeChat && st.seq > lastAutoOpenedSeq && st.plainText.isNotBlank()) {
                    val shouldSkipInitial = lastAutoOpenedSeq == 0L && st.seq > 0L
                    lastAutoOpenedSeq = st.seq
                    if (!shouldSkipInitial) {
                        if (st.config.virtualCamEnabled) {
                            _events.tryEmit(UiEvent.OpenWeChatScanner)
                        } else {
                            _events.tryEmit(UiEvent.OpenWeChatTarget(st.plainText))
                        }
                    }
                } else if (st.seq > lastAutoOpenedSeq) {
                    lastAutoOpenedSeq = st.seq
                }
            }
        }
    }

    fun startServiceIfConfigured() {
        val cfg = runtimeState.value.config
        if (!cfg.isConfigured) {
            emitToast("请先配置服务器地址与共享密钥")
            return
        }
        LiveQrForegroundService.start(appContext)
    }

    fun stopService() {
        LiveQrForegroundService.stop(appContext)
    }

    fun saveAndConnect(rawServerUrl: String, rawSecret: String) {
        val parsed = LiveQrCrypto.parseConnectionInput(rawServerUrl)
        val normalizedUrl = LiveQrCrypto.normalizeServerUrl(parsed.serverUrl ?: rawServerUrl)
        val resolvedSecret = (parsed.secret ?: rawSecret).trim()

        if (normalizedUrl.isEmpty()) {
            emitToast("请输入有效的服务器地址（如 https://example.workers.dev）")
            return
        }
        if (resolvedSecret.isEmpty()) {
            emitToast("请输入共享密钥")
            return
        }

        viewModelScope.launch {
            _testingConnection.value = true
            try {
                val health = client.healthz(normalizedUrl)
                if (health is HealthResult.Error) {
                    emitToast("连接服务器失败：${health.message}")
                    return@launch
                }
                if (health is HealthResult.Ok && !health.configured) {
                    emitToast("服务端尚未配置 SECRET，请先在服务端设置")
                    return@launch
                }

                val authToken = LiveQrCrypto.deriveAuthToken(resolvedSecret)
                when (val poll = client.poll(normalizedUrl, authToken, since = -1L, timeoutMs = 1000)) {
                    is PollResult.Unauthorized -> {
                        emitToast("共享密钥校验失败 (403)")
                        return@launch
                    }
                    is PollResult.NotConfigured -> {
                        emitToast(poll.message)
                        return@launch
                    }
                    is PollResult.Error -> {
                        emitToast("验证连接失败：${poll.message}")
                        return@launch
                    }
                    else -> Unit
                }

                val next = runtimeState.value.config.copy(
                    serverUrl = normalizedUrl,
                    secret = resolvedSecret,
                )
                LiveQrStateHolder.updateConfig(appContext, next)
                LiveQrForegroundService.refreshConfig(appContext)
                emitToast("已连接并保存配置")
            } finally {
                _testingConnection.value = false
            }
        }
    }

    fun updateVirtualCamEnabled(enabled: Boolean) {
        updateConfig { it.copy(virtualCamEnabled = enabled) }
    }

    fun updateNoQrMode(mode: NoQrMode) {
        updateConfig { it.copy(noQrMode = mode) }
    }

    fun updateQrScale(scale: Float) {
        updateConfig { it.copy(qrScale = scale.coerceIn(0.35f, 0.90f)) }
    }

    fun updateMirrorHorizontal(mirror: Boolean) {
        updateConfig { it.copy(mirrorHorizontal = mirror) }
    }

    fun updateAutoOpenWeChat(autoOpen: Boolean) {
        updateConfig { it.copy(autoOpenWeChat = autoOpen) }
    }

    fun updateKeepScreenOn(keepOn: Boolean) {
        updateConfig { it.copy(keepScreenOn = keepOn) }
    }

    private fun updateConfig(transform: (AppConfig) -> AppConfig) {
        val next = transform(runtimeState.value.config)
        LiveQrStateHolder.updateConfig(appContext, next)
    }

    fun clearRemoteQr(silent: Boolean = false) {
        val cfg = runtimeState.value.config
        if (!cfg.isConfigured) {
            if (!silent) emitToast("尚未配置服务器")
            return
        }
        viewModelScope.launch {
            val authToken = LiveQrCrypto.deriveAuthToken(cfg.secret)
            when (val res = client.clear(cfg.serverUrl, authToken)) {
                is ClearResult.Success -> {
                    pushDeduplicator.reset()
                    _lastSentText.value = ""
                    _lastSentSeq.value = 0L
                    LiveQrStateHolder.clearQr(appContext, res.seq, res.viewers)
                    if (!silent) emitToast("已清除远端二维码")
                }
                is ClearResult.Unauthorized -> {
                    if (!silent) emitToast("密钥校验失败 (403)")
                }
                is ClearResult.RateLimited -> {
                    if (!silent) emitToast("操作过于频繁，请稍候")
                }
                is ClearResult.Error -> {
                    if (!silent) emitToast("清除失败：${res.message}")
                }
            }
        }
    }

    fun pushText(rawText: String, force: Boolean = false, silent: Boolean = false) {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return
        if (trimmed.length > 2000) {
            if (!silent) emitToast("内容过长（最多 2000 字符）")
            return
        }

        val cfg = runtimeState.value.config
        if (!cfg.isConfigured) {
            if (!silent) emitToast("请先配置服务器与密钥")
            return
        }

        val text = pushDeduplicator.beginPush(trimmed, force = force) ?: return

        viewModelScope.launch {
            try {
                val authToken = LiveQrCrypto.deriveAuthToken(cfg.secret)
                val encrypted = LiveQrCrypto.encryptPayload(cfg.secret, text)
                when (val res = client.push(cfg.serverUrl, authToken, encrypted)) {
                    is PushResult.Success -> {
                        pushDeduplicator.markSucceeded(text)
                        _lastSentText.value = text
                        _lastSentSeq.value = res.seq
                        if (!silent) emitToast("已加密同步 (#${res.seq})")
                    }
                    is PushResult.RateLimited -> {
                        pushDeduplicator.markRateLimited(text)
                        retryJob?.cancel()
                        retryJob = viewModelScope.launch {
                            delay(350)
                            val retryText = pushDeduplicator.consumeRateLimitRetry()
                            if (retryText != null) {
                                pushText(retryText, force = true, silent = silent)
                            }
                        }
                    }
                    is PushResult.Unauthorized -> {
                        if (!silent) emitToast("密钥校验失败 (403)")
                    }
                    is PushResult.Error -> {
                        if (!silent) emitToast("发送失败：${res.message}")
                    }
                }
            } catch (e: Exception) {
                if (!silent) emitToast("加密发送失败：${e.message}")
            } finally {
                val next = pushDeduplicator.finishAndPollNext(retryJob?.isActive == true)
                if (next != null) {
                    pushText(next, force = false, silent = silent)
                }
            }
        }
    }

    fun buildUploadUrl(config: AppConfig = runtimeState.value.config): String {
        if (!config.isConfigured) return ""
        val encoded = URLEncoder.encode(config.secret, StandardCharsets.UTF_8.name())
            .replace("+", "%20")
        return "${config.serverUrl.trimEnd('/')}/u#k=$encoded"
    }

    fun copyToClipboard(label: String, text: String) {
        if (text.isBlank()) return
        val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        emitToast("已复制$label")
    }

    fun emitToast(message: String) {
        _events.tryEmit(UiEvent.Toast(message))
    }
}
