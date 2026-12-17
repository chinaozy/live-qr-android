package io.github.chinaozy.liveqr.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.chinaozy.liveqr.core.LiveQrCrypto
import io.github.chinaozy.liveqr.core.ModuleActivationState
import io.github.chinaozy.liveqr.core.NoQrMode
import io.github.chinaozy.liveqr.service.LiveQrRuntimeState
import io.github.chinaozy.liveqr.ui.theme.StatusOk
import io.github.chinaozy.liveqr.ui.theme.StatusWarn
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: LiveQrRuntimeState,
    activationState: ModuleActivationState,
    testingConnection: Boolean,
    onSaveAndConnect: (serverUrl: String, secret: String) -> Unit,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
    onNoQrModeChange: (NoQrMode) -> Unit,
    onQrScaleChange: (Float) -> Unit,
    onMirrorHorizontalChange: (Boolean) -> Unit,
) {
    var serverInput by remember(state.config.serverUrl) { mutableStateOf(state.config.serverUrl) }
    var secretInput by remember(state.config.secret) { mutableStateOf(state.config.secret) }
    var showSecret by remember { mutableStateOf(false) }
    var showImportScanner by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // LSPosed 状态卡片
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (activationState.active) Icons.Default.CheckCircle else Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = if (activationState.active) StatusOk else StatusWarn,
                    )
                    Text(
                        text = if (activationState.active) {
                            "Xposed 模块已激活 (${activationState.label})"
                        } else {
                            "Xposed 模块未激活"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = if (activationState.active) {
                        "已在框架中绑定。请在作用域勾选目标 App（如微信）并重启目标 App。"
                    } else {
                        "请在 LSPosed / JingMatrix LSPosed / LSPatch 中启用「Live QR」模块，并在作用域中勾选目标 App。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 服务器与密钥配置卡片
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "连接与密钥配置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedTextField(
                    value = serverInput,
                    onValueChange = { raw ->
                        val parsed = LiveQrCrypto.parseConnectionInput(raw)
                        if (parsed.serverUrl != null) {
                            serverInput = parsed.serverUrl
                            if (!parsed.secret.isNullOrBlank()) {
                                secretInput = parsed.secret
                            }
                        } else {
                            serverInput = raw
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("服务器地址或完整 #k= 链接") },
                    placeholder = { Text("https://your-worker.workers.dev/#k=...") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = secretInput,
                    onValueChange = { secretInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("共享密钥 (SECRET)") },
                    singleLine = true,
                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(
                            text = if (showSecret) "隐藏" else "显示",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier
                                .clickable { showSecret = !showSecret }
                                .padding(horizontal = 8.dp),
                        )
                    },
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        modifier = Modifier.weight(1f),
                        onClick = { showImportScanner = true },
                    ) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("扫码导入")
                    }

                    Button(
                        modifier = Modifier.weight(1f),
                        enabled = !testingConnection,
                        onClick = { onSaveAndConnect(serverInput, secretInput) },
                    ) {
                        if (testingConnection) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("验证并连接")
                    }
                }

                if (state.config.isConfigured) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = onStartService,
                            enabled = !state.serviceRunning,
                        ) {
                            Text("启动后台服务")
                        }
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = onStopService,
                            enabled = state.serviceRunning,
                        ) {
                            Text("停止后台服务")
                        }
                    }
                }
            }
        }

        // 虚拟摄像头参数设置
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "虚拟摄像头行为设置",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )

                Text(
                    "无二维码 / 清除后的画面表现",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NoQrMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable { onNoQrModeChange(mode) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = state.config.noQrMode == mode,
                            onClick = { onNoQrModeChange(mode) },
                        )
                        Column {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                mode.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "二维码画面占比",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "${(state.config.qrScale * 100).roundToInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Slider(
                    value = state.config.qrScale,
                    onValueChange = onQrScaleChange,
                    valueRange = 0.35f..0.90f,
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size((120f * state.config.qrScale).dp)
                            .aspectRatio(1f)
                            .background(Color(0xFF111827), MaterialTheme.shapes.extraSmall),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("QR", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("水平镜像画面", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "仅当前置镜头自拍扫码需要镜像矫正时开启",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.config.mirrorHorizontal,
                        onCheckedChange = onMirrorHorizontalChange,
                    )
                }
            }
        }
    }

    if (showImportScanner) {
        QrScannerDialog(
            title = "扫描 Live QR 入口二维码",
            onResult = { scanned ->
                showImportScanner = false
                val parsed = LiveQrCrypto.parseConnectionInput(scanned)
                if (parsed.serverUrl != null && !parsed.secret.isNullOrBlank()) {
                    serverInput = parsed.serverUrl
                    secretInput = parsed.secret
                    onSaveAndConnect(parsed.serverUrl, parsed.secret)
                } else {
                    if (parsed.serverUrl != null) serverInput = parsed.serverUrl
                    if (!parsed.secret.isNullOrBlank()) secretInput = parsed.secret
                }
            },
            onDismiss = { showImportScanner = false },
        )
    }
}
