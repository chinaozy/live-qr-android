package io.github.chinaozy.liveqr.core

import android.content.Context
import android.content.SharedPreferences

enum class NoQrMode(val wireValue: Int, val label: String, val description: String) {
    PASSTHROUGH(0, "回退真实镜头", "未收到二维码或清除后，自动透传真实摄像头画面"),
    PLACEHOLDER(1, "显示等待占位图", "无二维码时显示纯白底等待提示，避免暴露真实镜头"),
    BLACK(2, "纯黑画面", "无二维码时输出纯黑画面");

    companion object {
        fun fromWireValue(value: Int): NoQrMode =
            entries.firstOrNull { it.wireValue == value } ?: PASSTHROUGH
    }
}

data class AppConfig(
    val serverUrl: String = "",
    val secret: String = "",
    val virtualCamEnabled: Boolean = true,
    val noQrMode: NoQrMode = NoQrMode.PASSTHROUGH,
    val qrScale: Float = 0.62f,
    val mirrorHorizontal: Boolean = false,
    val autoOpenWeChat: Boolean = false,
    val keepScreenOn: Boolean = false,
) {
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && secret.isNotBlank()
}

class AppConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): AppConfig {
        return AppConfig(
            serverUrl = prefs.getString(KEY_SERVER_URL, "").orEmpty(),
            secret = prefs.getString(KEY_SECRET, "").orEmpty(),
            virtualCamEnabled = prefs.getBoolean(KEY_VIRTUAL_CAM_ENABLED, true),
            noQrMode = NoQrMode.fromWireValue(prefs.getInt(KEY_NO_QR_MODE, NoQrMode.PASSTHROUGH.wireValue)),
            qrScale = prefs.getFloat(KEY_QR_SCALE, 0.62f).coerceIn(0.35f, 0.90f),
            mirrorHorizontal = prefs.getBoolean(KEY_MIRROR_HORIZONTAL, false),
            autoOpenWeChat = prefs.getBoolean(KEY_AUTO_OPEN_WECHAT, false),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false),
        )
    }

    fun save(config: AppConfig) {
        prefs.edit()
            .putString(KEY_SERVER_URL, config.serverUrl.trim())
            .putString(KEY_SECRET, config.secret.trim())
            .putBoolean(KEY_VIRTUAL_CAM_ENABLED, config.virtualCamEnabled)
            .putInt(KEY_NO_QR_MODE, config.noQrMode.wireValue)
            .putFloat(KEY_QR_SCALE, config.qrScale.coerceIn(0.35f, 0.90f))
            .putBoolean(KEY_MIRROR_HORIZONTAL, config.mirrorHorizontal)
            .putBoolean(KEY_AUTO_OPEN_WECHAT, config.autoOpenWeChat)
            .putBoolean(KEY_KEEP_SCREEN_ON, config.keepScreenOn)
            .apply()
    }

    fun update(transform: (AppConfig) -> AppConfig): AppConfig {
        val next = transform(load())
        save(next)
        return next
    }

    companion object {
        private const val PREFS_NAME = "live_qr_config"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_SECRET = "secret"
        private const val KEY_VIRTUAL_CAM_ENABLED = "virtual_cam_enabled"
        private const val KEY_NO_QR_MODE = "no_qr_mode"
        private const val KEY_QR_SCALE = "qr_scale"
        private const val KEY_MIRROR_HORIZONTAL = "mirror_horizontal"
        private const val KEY_AUTO_OPEN_WECHAT = "auto_open_wechat"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
    }
}
