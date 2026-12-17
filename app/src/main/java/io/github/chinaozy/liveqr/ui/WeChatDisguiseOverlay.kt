package io.github.chinaozy.liveqr.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.chinaozy.liveqr.service.ConnectionStatus
import io.github.chinaozy.liveqr.ui.theme.WeChatGreen
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen WeChat scanner disguise overlay with half-spindle scan beam fading
 * around 2/3 screen height and compact bottom pills matching the reference layout.
 */
@Composable
fun WeChatDisguiseOverlay(
    currentZoom: Float,
    maxZoom: Float,
    connectionStatus: ConnectionStatus,
    lastSentSeq: Long,
    onExit: () -> Unit,
    onSelectZoom: (Float) -> Unit,
    onFlipCamera: () -> Unit,
    onClearRemoteQr: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (menuOpen) menuOpen = false
            },
    ) {
        // Half-spindle green scan beam fading out at ~2/3 of the screen height
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.67f)
                .padding(top = statusBarTop + 56.dp)
                .clipToBounds(),
        ) {
            val density = LocalDensity.current
            val areaHeightPx = with(density) { maxHeight.toPx() }
            val beamHeightDp = 58.dp
            val beamHeightPx = with(density) { beamHeightDp.toPx() }

            val transition = rememberInfiniteTransition(label = "wxScanLine")
            val progress by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 2700, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "wxScanProgress",
            )

            val yOffset = (-beamHeightPx + (areaHeightPx + beamHeightPx * 0.2f) * progress).roundToInt()
            val alpha = when {
                progress < 0.12f -> (progress / 0.12f).coerceIn(0f, 1f)
                progress > 0.72f -> ((1f - progress) / 0.28f).coerceIn(0f, 1f)
                else -> 1f
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(beamHeightDp)
                    .offset { IntOffset(0, yOffset) },
            ) {
                val cx = size.width / 2f
                val bottomY = size.height
                val rx = (size.width * 0.49f).coerceAtLeast(1f)
                val ry = (size.height * 0.96f).coerceAtLeast(1f)

                // Half-spindle radial aura: clipped to [0..bottomY], elliptical scale in Y
                clipRect(left = 0f, top = 0f, right = size.width, bottom = bottomY) {
                    scale(scaleX = 1f, scaleY = ry / rx, pivot = Offset(cx, bottomY)) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.0f to Color(0xFF39F287).copy(alpha = 0.56f * alpha),
                                0.45f to Color(0xFF07C160).copy(alpha = 0.26f * alpha),
                                0.80f to Color(0xFF07C160).copy(alpha = 0.06f * alpha),
                                1.0f to Color.Transparent,
                                center = Offset(cx, bottomY),
                                radius = rx,
                            ),
                            radius = rx,
                            center = Offset(cx, bottomY),
                        )
                    }
                }

                // Crisp bright horizontal line tapering to transparent at both left & right edges
                val lineY = bottomY - 1.5.dp.toPx()
                drawLine(
                    brush = Brush.horizontalGradient(
                        0.0f to Color.Transparent,
                        0.08f to Color(0xFF19D96C).copy(alpha = 0.22f * alpha),
                        0.28f to Color(0xFF2EF586).copy(alpha = 0.82f * alpha),
                        0.50f to Color(0xFF70FFB2).copy(alpha = alpha),
                        0.72f to Color(0xFF2EF586).copy(alpha = 0.82f * alpha),
                        0.92f to Color(0xFF19D96C).copy(alpha = 0.22f * alpha),
                        1.0f to Color.Transparent,
                    ),
                    start = Offset(0f, lineY),
                    end = Offset(size.width, lineY),
                    strokeWidth = 2.6.dp.toPx(),
                )
            }
        }

        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = statusBarTop + 14.dp, start = 18.dp, end = 18.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.92f))
                    .clickable(onClick = onExit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "退出伪装",
                    tint = Color(0xFF111111),
                    modifier = Modifier.size(16.dp),
                )
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .clickable { menuOpen = !menuOpen },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.MoreHoriz,
                    contentDescription = "更多设置",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Top-right more menu
        if (menuOpen) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = statusBarTop + 52.dp, end = 16.dp)
                    .width(204.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xEB18181C))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(1f, 2f, 3f, 5f)
                        .filter { it <= maxZoom.coerceAtLeast(1f) + 0.05f || it == 1f }
                        .forEach { z ->
                            val active = abs(currentZoom - z) < 0.25f
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (active) WeChatGreen else Color.White.copy(alpha = 0.08f))
                                    .border(
                                        1.dp,
                                        if (active) WeChatGreen else Color.White.copy(alpha = 0.14f),
                                        RoundedCornerShape(8.dp),
                                    )
                                    .clickable {
                                        onSelectZoom(z)
                                        menuOpen = false
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${z.toInt()}x", color = Color.White, fontSize = 12.sp)
                            }
                        }
                }

                WxMenuButton("切换摄像头") {
                    onFlipCamera()
                    menuOpen = false
                }

                WxMenuButton("清除原有二维码") {
                    onClearRemoteQr()
                    menuOpen = false
                }
            }
        }

        // Bottom WeChat Scanner Chrome
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter),
        ) {
            Text(
                text = "识别二维码 / 花草 / 动物 / 商品等",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 22.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 22.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Compact "我的二维码" pill matching screenshot proportions
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0xB8262629))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.90f),
                        modifier = Modifier.size(22.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "我的二维码",
                                color = Color.White,
                                style = TextStyle(
                                    fontSize = 13.5.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                ),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFFFA5151))
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "NEW",
                                    color = Color.White,
                                    style = TextStyle(
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    ),
                                )
                            }
                        }
                        Text(
                            text = "添加朋友，收照片，收红包",
                            color = Color.White.copy(alpha = 0.52f),
                            style = TextStyle(
                                fontSize = 10.5.sp,
                                lineHeight = 12.sp,
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                            ),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(0xB8262629)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xD9000000)),
                        )
                    )
                    .padding(top = 8.dp, bottom = navBarBottom + 14.dp, start = 16.dp, end = 16.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(38.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            "扫一扫",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                    Text(
                        "翻译",
                        color = Color.White.copy(alpha = 0.45f),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val dotColor = when {
                    lastSentSeq > 0L -> WeChatGreen
                    connectionStatus == ConnectionStatus.ONLINE -> WeChatGreen
                    connectionStatus == ConnectionStatus.ERROR -> Color(0xFFDC2626)
                    else -> Color(0xFFD97706)
                }
                val label = if (lastSentSeq > 0L) "已发送 #$lastSentSeq" else connectionStatus.label
                Row(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x99141418))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                    Text(
                        text = label,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun WxMenuButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
