package io.github.chinaozy.liveqr.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.chinaozy.liveqr.core.ModuleActivationState
import io.github.chinaozy.liveqr.service.ConnectionStatus
import io.github.chinaozy.liveqr.ui.theme.LiveQrTheme
import io.github.chinaozy.liveqr.ui.theme.StatusErr
import io.github.chinaozy.liveqr.ui.theme.StatusOk
import io.github.chinaozy.liveqr.ui.theme.StatusWarn

private enum class MainTab(val title: String) {
    WATCH("接收大屏"),
    UPLOAD("扫码上传"),
    SETTINGS("设置"),
}

class MainActivity : ComponentActivity() {
    private val viewModel: LiveQrViewModel by viewModels()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            LiveQrTheme {
                val state by viewModel.runtimeState.collectAsStateWithLifecycle()
                val activationState by viewModel.activationState.collectAsStateWithLifecycle()
                val lastSentText by viewModel.lastSentText.collectAsStateWithLifecycle()
                val lastSentSeq by viewModel.lastSentSeq.collectAsStateWithLifecycle()
                val testingConnection by viewModel.testingConnection.collectAsStateWithLifecycle()

                var selectedTab by remember(state.config.isConfigured) {
                    mutableStateOf(if (state.config.isConfigured) MainTab.WATCH else MainTab.SETTINGS)
                }
                val currentTab by rememberUpdatedState(selectedTab)
                var isDisguised by remember { mutableStateOf(false) }

                LaunchedEffect(state.config.keepScreenOn) {
                    if (state.config.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                val disguiseActive = isDisguised && selectedTab == MainTab.UPLOAD
                DisposableEffect(disguiseActive) {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    if (disguiseActive) {
                        controller.systemBarsBehavior =
                            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        controller.hide(WindowInsetsCompat.Type.systemBars())
                    } else {
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                    onDispose {
                        controller.show(WindowInsetsCompat.Type.systemBars())
                    }
                }

                LaunchedEffect(Unit) {
                    viewModel.events.collect { event ->
                        when (event) {
                            is UiEvent.Toast -> {
                                Toast.makeText(this@MainActivity, event.message, Toast.LENGTH_SHORT).show()
                            }
                            is UiEvent.OpenWeChatTarget -> {
                                if (currentTab != MainTab.UPLOAD) {
                                    openTargetInWeChat(event.text)
                                }
                            }
                            is UiEvent.OpenWeChatScanner -> {
                                if (currentTab != MainTab.UPLOAD) {
                                    openWeChatScanner()
                                }
                            }
                        }
                    }
                }

                // Single Scaffold instance so toggling disguise never unmounts UploadScreen/CameraX
                MainScaffold(
                    hideChrome = disguiseActive,
                    selectedTab = selectedTab,
                    onSelectTab = {
                        isDisguised = false
                        selectedTab = it
                    },
                    activationState = activationState,
                    connectionStatus = state.connectionStatus,
                    statusLabel = state.statusMessage,
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                    ) {
                        when (selectedTab) {
                            MainTab.WATCH -> WatchScreen(
                                state = state,
                                activationState = activationState,
                                uploadUrl = viewModel.buildUploadUrl(state.config),
                                onToggleVirtualCam = viewModel::updateVirtualCamEnabled,
                                onToggleAutoOpen = viewModel::updateAutoOpenWeChat,
                                onToggleKeepScreenOn = viewModel::updateKeepScreenOn,
                                onOpenWeChatTarget = {
                                    if (state.config.virtualCamEnabled) {
                                        openWeChatScanner()
                                    } else {
                                        openTargetInWeChat(it)
                                    }
                                },
                                onCopyText = viewModel::copyToClipboard,
                                onClearRemoteQr = { viewModel.clearRemoteQr(false) },
                            )
                            MainTab.UPLOAD -> UploadScreen(
                                connectionStatus = state.connectionStatus,
                                lastSentText = lastSentText,
                                lastSentSeq = lastSentSeq,
                                isDisguised = disguiseActive,
                                onDisguisedChange = { isDisguised = it },
                                onPushQrText = { txt, force, silent -> viewModel.pushText(txt, force, silent) },
                                onClearRemoteQr = { silent -> viewModel.clearRemoteQr(silent) },
                            )
                            MainTab.SETTINGS -> SettingsScreen(
                                state = state,
                                activationState = activationState,
                                testingConnection = testingConnection,
                                onSaveAndConnect = viewModel::saveAndConnect,
                                onStartService = viewModel::startServiceIfConfigured,
                                onStopService = viewModel::stopService,
                                onNoQrModeChange = viewModel::updateNoQrMode,
                                onQrScaleChange = viewModel::updateQrScale,
                                onMirrorHorizontalChange = viewModel::updateMirrorHorizontal,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun openWeChatScanner() {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.tencent.mm", "com.tencent.mm.ui.LauncherUI")
                putExtra("LauncherUI.From.Scaner.Shortcut", true)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            Intent(Intent.ACTION_VIEW, Uri.parse("weixin://scanqrcode")).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            },
            Intent().apply {
                component = ComponentName("com.tencent.mm", "com.tencent.mm.plugin.scanner.ui.BaseScanUI")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            },
        )
        for (intent in candidates) {
            try {
                startActivity(intent)
                return
            } catch (_: Exception) {
            }
        }
        Toast.makeText(this, "无法打开微信扫一扫，请确认已安装微信", Toast.LENGTH_SHORT).show()
    }

    private fun openTargetInWeChat(rawText: String) {
        val target = rawText.trim()
        if (target.isEmpty()) {
            Toast.makeText(this, "暂无可打开的链接", Toast.LENGTH_SHORT).show()
            return
        }
        viewModel.copyToClipboard("内容", target)
        val uriToLaunch = when {
            target.startsWith("weixin://", ignoreCase = true) ||
                target.startsWith("https://wxaurl.cn/", ignoreCase = true) -> Uri.parse(target)
            else -> Uri.parse("weixin://")
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uriToLaunch))
        } catch (_: Exception) {
            if (target.startsWith("http://", ignoreCase = true) ||
                target.startsWith("https://", ignoreCase = true)
            ) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)))
                } catch (_: Exception) {
                    Toast.makeText(this, "未找到可打开的应用，内容已复制到剪贴板", Toast.LENGTH_SHORT).show()
                }
            } else {
                Toast.makeText(this, "未安装微信，内容已复制到剪贴板", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
    hideChrome: Boolean,
    selectedTab: MainTab,
    onSelectTab: (MainTab) -> Unit,
    activationState: ModuleActivationState,
    connectionStatus: ConnectionStatus,
    statusLabel: String,
    content: @Composable (androidx.compose.foundation.layout.PaddingValues) -> Unit,
) {
    Scaffold(
        contentWindowInsets = if (hideChrome) WindowInsets(0, 0, 0, 0) else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            if (!hideChrome) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    title = {
                        Text(
                            "Live QR",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    actions = {
                        Row(
                            modifier = Modifier.padding(end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusPill(
                                dotColor = if (activationState.active) StatusOk else StatusWarn,
                                label = if (activationState.active) "模块已激活" else "模块未激活",
                                containerColor = if (activationState.active) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            )
                            StatusPill(
                                dotColor = when (connectionStatus) {
                                    ConnectionStatus.ONLINE -> StatusOk
                                    ConnectionStatus.ERROR -> StatusErr
                                    ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> StatusWarn
                                    ConnectionStatus.IDLE -> MaterialTheme.colorScheme.outline
                                },
                                label = statusLabel,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (!hideChrome) {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == MainTab.WATCH,
                        onClick = { onSelectTab(MainTab.WATCH) },
                        icon = { Icon(Icons.Default.QrCode2, contentDescription = null) },
                        label = { Text(MainTab.WATCH.title) },
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTab.UPLOAD,
                        onClick = { onSelectTab(MainTab.UPLOAD) },
                        icon = { Icon(Icons.Default.QrCodeScanner, contentDescription = null) },
                        label = { Text(MainTab.UPLOAD.title) },
                    )
                    NavigationBarItem(
                        selected = selectedTab == MainTab.SETTINGS,
                        onClick = { onSelectTab(MainTab.SETTINGS) },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text(MainTab.SETTINGS.title) },
                    )
                }
            }
        },
        content = content,
    )
}

@Composable
private fun StatusPill(
    dotColor: Color,
    label: String,
    containerColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
