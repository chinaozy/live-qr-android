package io.github.chinaozy.liveqr.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import io.github.chinaozy.liveqr.core.AppConfigStore
import io.github.chinaozy.liveqr.core.ClearResult
import io.github.chinaozy.liveqr.core.LiveQrClient
import io.github.chinaozy.liveqr.core.LiveQrCrypto
import io.github.chinaozy.liveqr.core.PollResult
import io.github.chinaozy.liveqr.core.QrMatrixGenerator
import io.github.chinaozy.liveqr.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class LiveQrForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = LiveQrClient()
    private var pollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        LiveQrStateHolder.ensureInitialized(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        LiveQrStateHolder.setServiceRunning(true)

        when (intent?.action) {
            ACTION_STOP -> {
                stopServiceCleanly()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_VIRTUAL_CAM -> {
                val next = AppConfigStore(this).update {
                    it.copy(virtualCamEnabled = !it.virtualCamEnabled)
                }
                LiveQrStateHolder.updateConfig(this, next)
                updateNotification()
            }
            ACTION_CLEAR_QR -> {
                performClearQr()
            }
            ACTION_REFRESH_CONFIG -> {
                val loaded = AppConfigStore(this).load()
                LiveQrStateHolder.updateConfig(this, loaded)
                restartPollingLoop()
            }
            else -> {
                if (pollJob == null || pollJob?.isActive != true) {
                    restartPollingLoop()
                }
            }
        }
        updateNotification()
        return START_STICKY
    }

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        LiveQrStateHolder.setServiceRunning(false)
        LiveQrStateHolder.updateConnection(ConnectionStatus.IDLE, "已停止")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun restartPollingLoop() {
        pollJob?.cancel()
        pollJob = serviceScope.launch {
            runPollingLoop()
        }
    }

    private suspend fun runPollingLoop() {
        val config = LiveQrStateHolder.state.value.config
        if (!config.isConfigured) {
            LiveQrStateHolder.updateConnection(ConnectionStatus.ERROR, "未配置服务器或密钥")
            stopServiceCleanly()
            return
        }

        val authToken = LiveQrCrypto.deriveAuthToken(config.secret)
        val aesKey = LiveQrCrypto.deriveAesKey(config.secret)
        var lastSeq = -1L

        LiveQrStateHolder.updateConnection(ConnectionStatus.CONNECTING, "连接中…")
        updateNotification()

        while (serviceScope.isActive) {
            val activeConfig = LiveQrStateHolder.state.value.config
            if (!activeConfig.isConfigured) break

            when (val res = client.poll(activeConfig.serverUrl, authToken, since = lastSeq)) {
                is PollResult.Data -> {
                    val isInitial = lastSeq == -1L
                    lastSeq = res.seq
                    try {
                        val plain = LiveQrCrypto.decryptPayload(aesKey, res.iv, res.ct)
                        val matrix = QrMatrixGenerator.encode(plain)
                        LiveQrStateHolder.updateQr(
                            context = this@LiveQrForegroundService,
                            seq = res.seq,
                            plainText = plain,
                            matrix = matrix,
                            viewers = res.viewers,
                        )
                        if (!isInitial) {
                            vibrateBriefly()
                        }
                    } catch (e: Exception) {
                        LiveQrStateHolder.updateConnection(
                            status = ConnectionStatus.ERROR,
                            message = "解密失败",
                            error = "收到密文但解密失败，请核对密钥",
                        )
                    }
                    updateNotification()
                }
                is PollResult.Cleared -> {
                    lastSeq = res.seq
                    LiveQrStateHolder.clearQr(
                        context = this@LiveQrForegroundService,
                        seq = res.seq,
                        viewers = res.viewers,
                    )
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.ONLINE,
                        message = "加密在线",
                        viewers = res.viewers,
                    )
                    updateNotification()
                }
                is PollResult.Unchanged -> {
                    lastSeq = res.seq
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.ONLINE,
                        message = "加密在线",
                        viewers = res.viewers,
                    )
                    updateNotification()
                }
                is PollResult.Unauthorized -> {
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.ERROR,
                        message = "密钥无效 (403)",
                        error = res.message,
                    )
                    updateNotification()
                    stopServiceCleanly()
                    return
                }
                is PollResult.NotConfigured -> {
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.ERROR,
                        message = "服务端未配置 SECRET",
                        error = res.message,
                    )
                    updateNotification()
                    delay(5000)
                }
                is PollResult.RateLimited -> {
                    LiveQrStateHolder.updateConnection(ConnectionStatus.RECONNECTING, "限流等待…")
                    updateNotification()
                    delay(2000)
                }
                is PollResult.Error -> {
                    if (!serviceScope.isActive) return
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.RECONNECTING,
                        message = "重连中…",
                        error = res.message,
                    )
                    updateNotification()
                    delay(1500)
                }
            }
        }
    }

    private fun performClearQr() {
        serviceScope.launch {
            val config = LiveQrStateHolder.state.value.config
            if (!config.isConfigured) return@launch
            val authToken = LiveQrCrypto.deriveAuthToken(config.secret)
            when (val res = client.clear(config.serverUrl, authToken)) {
                is ClearResult.Success -> {
                    LiveQrStateHolder.clearQr(
                        context = this@LiveQrForegroundService,
                        seq = res.seq,
                        viewers = res.viewers,
                    )
                }
                is ClearResult.Unauthorized -> {
                    LiveQrStateHolder.updateConnection(
                        status = ConnectionStatus.ERROR,
                        message = "密钥无效 (403)",
                        error = res.message,
                    )
                }
                else -> {
                    // Local clear fallback even if offline
                    LiveQrStateHolder.clearQr(
                        context = this@LiveQrForegroundService,
                        seq = LiveQrStateHolder.state.value.seq,
                        viewers = LiveQrStateHolder.state.value.viewers,
                    )
                }
            }
            updateNotification()
        }
    }

    private fun stopServiceCleanly() {
        pollJob?.cancel(CancellationException("Service stopped"))
        LiveQrStateHolder.setServiceRunning(false)
        LiveQrStateHolder.updateConnection(ConnectionStatus.IDLE, "已停止")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Live QR 后台接收与虚拟摄像头控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持端到端加密长轮询在线，并在通知栏快捷控制虚拟摄像头"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val state = LiveQrStateHolder.state.value
        val vCamOn = state.config.virtualCamEnabled
        val vCamText = if (vCamOn) "虚拟摄像头: 开" else "虚拟摄像头: 关"
        val qrText = if (state.qrMatrix != null) "已接收 #${state.seq}" else "等待推送"

        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleIntent = PendingIntent.getService(
            this,
            101,
            Intent(this, LiveQrForegroundService::class.java).setAction(ACTION_TOGGLE_VIRTUAL_CAM),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val clearIntent = PendingIntent.getService(
            this,
            102,
            Intent(this, LiveQrForegroundService::class.java).setAction(ACTION_CLEAR_QR),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            103,
            Intent(this, LiveQrForegroundService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("Live QR · ${state.connectionStatus.label}")
            .setContentText("$qrText · $vCamText")
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, if (vCamOn) "关闭虚拟像" else "开启虚拟像", toggleIntent)
            .addAction(0, "清除二维码", clearIntent)
            .addAction(0, "停止", stopIntent)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun vibrateBriefly() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(VibratorManager::class.java)
                vm?.defaultVibrator?.vibrate(
                    VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                v?.vibrate(VibrationEffect.createOneShot(40, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val CHANNEL_ID = "live_qr_service"
        private const val NOTIFICATION_ID = 20261

        const val ACTION_START = "io.github.chinaozy.liveqr.service.START"
        const val ACTION_STOP = "io.github.chinaozy.liveqr.service.STOP"
        const val ACTION_TOGGLE_VIRTUAL_CAM = "io.github.chinaozy.liveqr.service.TOGGLE_VIRTUAL_CAM"
        const val ACTION_CLEAR_QR = "io.github.chinaozy.liveqr.service.CLEAR_QR"
        const val ACTION_REFRESH_CONFIG = "io.github.chinaozy.liveqr.service.REFRESH_CONFIG"

        fun start(context: Context) {
            val intent = Intent(context, LiveQrForegroundService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun refreshConfig(context: Context) {
            val intent = Intent(context, LiveQrForegroundService::class.java).setAction(ACTION_REFRESH_CONFIG)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LiveQrForegroundService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
