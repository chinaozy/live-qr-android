package io.github.chinaozy.liveqr.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.chinaozy.liveqr.core.ModuleActivationState
import io.github.chinaozy.liveqr.core.QrMatrixGenerator
import io.github.chinaozy.liveqr.service.LiveQrRuntimeState
import io.github.chinaozy.liveqr.ui.theme.WeChatGreen

@Composable
fun WatchScreen(
    state: LiveQrRuntimeState,
    activationState: ModuleActivationState,
    uploadUrl: String,
    onToggleVirtualCam: (Boolean) -> Unit,
    onToggleAutoOpen: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onOpenWeChatTarget: (String) -> Unit,
    onCopyText: (String, String) -> Unit,
    onClearRemoteQr: () -> Unit,
) {
    var showUploadQrDialog by remember { mutableStateOf(false) }
    var showFullscreenQr by remember { mutableStateOf(false) }

    val qrBitmap: Bitmap? = remember(state.qrMatrix) {
        state.qrMatrix?.let { QrMatrixGenerator.renderUiBitmap(it, targetSizePx = 720, quietZoneModules = 2) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 虚拟摄像头主控卡片
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = if (state.config.virtualCamEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ) {
                        Icon(
                            imageVector = if (state.config.virtualCamEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                            contentDescription = null,
                            tint = if (state.config.virtualCamEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (state.config.virtualCamEnabled) "虚拟摄像头注入：开启" else "虚拟摄像头注入：关闭",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val subtitle = when {
                            !activationState.active -> "模块未激活，请在 LSPosed 启用并勾选目标 App"
                            !state.config.virtualCamEnabled -> "目标 App 使用真实摄像头画面"
                            state.qrMatrix != null -> "已将 #${state.seq} 二维码注入目标 App 摄像头"
                            else -> "当前无码：${state.config.noQrMode.label}"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = state.config.virtualCamEnabled,
                    onCheckedChange = onToggleVirtualCam,
                )
            }
        }

        // 自动打开开关
        ElevatedCard(
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleAutoOpen(!state.config.autoOpenWeChat) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = state.config.autoOpenWeChat,
                    onCheckedChange = onToggleAutoOpen,
                )
                Text(
                    text = if (state.config.virtualCamEnabled) {
                        "收到新码后自动打开（跳转微信扫一扫）"
                    } else {
                        "收到新码后自动打开（唤起微信 / 链接）"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (qrBitmap == null) {
            // 等待卡片
            ElevatedCard(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "等待对方投送…",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "全程 AES-256-GCM 端到端加密，服务端仅转发密文",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (uploadUrl.isNotBlank()) {
                                onCopyText("加密上传链接", uploadUrl)
                                showUploadQrDialog = true
                            }
                        },
                    ) {
                        Text("复制上传链接 / 入口二维码")
                    }
                }
            }
        } else {
            // 实时二维码卡片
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
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 二维码始终纯白底 + 外边框，确保暗色及莫奈配色下扫码成功率
                    Box(
                        modifier = Modifier
                            .sizeIn(maxWidth = 280.dp, maxHeight = 280.dp)
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .clickable { showFullscreenQr = true }
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Live QR Code",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.None,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fullscreen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "点击全屏展示 · 序号 #${state.seq}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WeChatGreen,
                            contentColor = Color.White,
                        ),
                        onClick = { onOpenWeChatTarget(state.plainText) },
                    ) {
                        Text(
                            if (state.config.virtualCamEnabled) "立即打开 / 跳转微信扫一扫" else "立即打开 / 跳转微信"
                        )
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = state.plainText,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { onCopyText("原文", state.plainText) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("复制")
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = { onToggleKeepScreenOn(!state.config.keepScreenOn) },
                        ) {
                            Icon(Icons.Default.LightMode, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(if (state.config.keepScreenOn) "防息屏: 开" else "防息屏: 关")
                        }
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (uploadUrl.isNotBlank()) {
                                    onCopyText("加密上传链接", uploadUrl)
                                    showUploadQrDialog = true
                                }
                            },
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("上传入口")
                        }
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        onClick = onClearRemoteQr,
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("清除原有二维码")
                    }
                }
            }
        }
    }

    if (showUploadQrDialog && uploadUrl.isNotBlank()) {
        val uploadBmp = remember(uploadUrl) {
            QrMatrixGenerator.renderUiBitmap(
                QrMatrixGenerator.encode(uploadUrl),
                targetSizePx = 560,
                quietZoneModules = 2,
            )
        }
        Dialog(onDismissRequest = { showUploadQrDialog = false }) {
            ElevatedCard(shape = MaterialTheme.shapes.extraLarge) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "上传端入口二维码",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Box(
                        modifier = Modifier
                            .sizeIn(maxWidth = 220.dp, maxHeight = 220.dp)
                            .aspectRatio(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(Color.White)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .padding(10.dp),
                    ) {
                        Image(
                            bitmap = uploadBmp.asImageBitmap(),
                            contentDescription = "Upload QR",
                            modifier = Modifier.fillMaxSize(),
                            filterQuality = FilterQuality.None,
                        )
                    }
                    Text(
                        "已复制上传链接 · 仅在本地绘制",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = { onCopyText("加密上传链接", uploadUrl) },
                        ) {
                            Text("再次复制")
                        }
                        FilledTonalButton(
                            modifier = Modifier.weight(1f),
                            onClick = { showUploadQrDialog = false },
                        ) {
                            Text("关闭")
                        }
                    }
                }
            }
        }
    }

    if (showFullscreenQr && qrBitmap != null) {
        Dialog(
            onDismissRequest = { showFullscreenQr = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White)
                    .clickable { showFullscreenQr = false }
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "Fullscreen QR",
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                )
                Spacer(Modifier.height(24.dp))
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF111827)),
                    onClick = { showFullscreenQr = false },
                ) {
                    Text("退出全屏", color = Color.White)
                }
            }
        }
    }
}
