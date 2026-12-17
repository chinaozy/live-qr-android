package io.github.chinaozy.liveqr.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import io.github.chinaozy.liveqr.service.ConnectionStatus
import io.github.chinaozy.liveqr.ui.theme.WeChatGreen
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.suspendCancellableCoroutine

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@OptIn(ExperimentalGetImage::class)
@Composable
fun UploadScreen(
    connectionStatus: ConnectionStatus,
    lastSentText: String,
    lastSentSeq: Long,
    isDisguised: Boolean,
    onDisguisedChange: (Boolean) -> Unit,
    onPushQrText: (text: String, force: Boolean, silent: Boolean) -> Unit,
    onClearRemoteQr: (silent: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    var scanningActive by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var maxZoomRatio by remember { mutableFloatStateOf(6f) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    BackHandler(enabled = isDisguised) {
        onDisguisedChange(false)
    }

    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    // Single persistent PreviewView instance using TextureView (COMPATIBLE) so moving
    // between card mode and full-screen disguise mode never causes a black surface.
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val movablePreview = remember {
        movableContentOf { modifier: Modifier ->
            AndroidView(
                modifier = modifier,
                factory = { previewView },
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            } catch (_: Exception) {
            }
            executor.shutdown()
            scanner.close()
        }
    }

    LaunchedEffect(scanningActive, useFrontCamera, hasCameraPermission) {
        val provider = suspendCancellableCoroutine<ProcessCameraProvider?> { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                val p = try {
                    future.get()
                } catch (_: Exception) {
                    null
                }
                if (cont.isActive) cont.resume(p)
            }, ContextCompat.getMainExecutor(context))
        } ?: return@LaunchedEffect

        if (!scanningActive || !hasCameraPermission) {
            provider.unbindAll()
            boundCamera = null
            return@LaunchedEffect
        }

        val selector = if (useFrontCamera) {
            CameraSelector.DEFAULT_FRONT_CAMERA
        } else {
            CameraSelector.DEFAULT_BACK_CAMERA
        }
        val preview = Preview.Builder().build().apply {
            surfaceProvider = previewView.surfaceProvider
        }
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        analysis.setAnalyzer(executor) { imageProxy ->
            val mediaImage = imageProxy.image
            if (mediaImage != null) {
                val input = InputImage.fromMediaImage(
                    mediaImage,
                    imageProxy.imageInfo.rotationDegrees,
                )
                scanner.process(input)
                    .addOnSuccessListener { barcodes ->
                        val raw = barcodes.firstOrNull()?.rawValue
                        if (!raw.isNullOrBlank()) {
                            onPushQrText(raw, false, isDisguised)
                        }
                    }
                    .addOnCompleteListener {
                        imageProxy.close()
                    }
            } else {
                imageProxy.close()
            }
        }

        try {
            provider.unbindAll()
            val cam = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            boundCamera = cam
            val zoomState = cam.cameraInfo.zoomState.value
            val maxZ = (zoomState?.maxZoomRatio ?: 6f).coerceIn(1f, 10f)
            maxZoomRatio = maxZ
            val clamped = zoomRatio.coerceIn(1f, maxZ)
            zoomRatio = clamped
            cam.cameraControl.setZoomRatio(clamped)
        } catch (_: Exception) {
        }
    }

    fun applyZoom(target: Float) {
        val clamped = target.coerceIn(1f, maxZoomRatio.coerceAtLeast(1f))
        zoomRatio = clamped
        boundCamera?.cameraControl?.setZoomRatio(clamped)
    }

    if (isDisguised) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (hasCameraPermission) {
                movablePreview(Modifier.fillMaxSize())
            }

            WeChatDisguiseOverlay(
                currentZoom = zoomRatio,
                maxZoom = maxZoomRatio,
                connectionStatus = connectionStatus,
                lastSentSeq = lastSentSeq,
                onExit = { onDisguisedChange(false) },
                onSelectZoom = { applyZoom(it) },
                onFlipCamera = { useFrontCamera = !useFrontCamera },
                onClearRemoteQr = { onClearRemoteQr(true) },
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (scanningActive && hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(3f / 4f)
                            .clip(MaterialTheme.shapes.medium)
                            .background(Color.Black),
                    ) {
                        movablePreview(Modifier.fillMaxSize())
                    }

                    // MD3 Segmented zoom presets + continuous slider
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val zoomOptions = listOf(1f, 2f, 3f, 5f)
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                zoomOptions.forEachIndexed { index, z ->
                                    val supported = z <= maxZoomRatio + 0.05f || z == 1f
                                    SegmentedButton(
                                        selected = abs(zoomRatio - z) < 0.2f,
                                        onClick = { applyZoom(z) },
                                        enabled = supported,
                                        shape = SegmentedButtonDefaults.itemShape(
                                            index = index,
                                            count = zoomOptions.size,
                                        ),
                                        label = { Text("${z.toInt()}x") },
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    "变焦",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Slider(
                                    modifier = Modifier.weight(1f),
                                    value = zoomRatio,
                                    onValueChange = { applyZoom(it) },
                                    valueRange = 1f..maxZoomRatio.coerceAtLeast(1.5f),
                                )
                                Text(
                                    "${"%.1f".format(zoomRatio)}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (!hasCameraPermission) {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            } else {
                                scanningActive = !scanningActive
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (scanningActive) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (scanningActive) "停止连扫" else "开启实时连扫")
                    }

                    FilledTonalButton(
                        modifier = Modifier.weight(1f),
                        onClick = { useFrontCamera = !useFrontCamera },
                    ) {
                        Icon(Icons.Default.Cameraswitch, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("切换镜头")
                    }
                }

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WeChatGreen,
                        contentColor = Color.White,
                    ),
                    onClick = {
                        if (!hasCameraPermission) {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        } else {
                            scanningActive = true
                            onDisguisedChange(true)
                        }
                    },
                ) {
                    Icon(Icons.Default.VisibilityOff, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("微信扫码伪装全屏")
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { onClearRemoteQr(false) },
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("清除原有二维码")
                }

                if (lastSentText.isNotBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Text(
                            text = "已加密投送 (#$lastSentSeq)：$lastSentText",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                        )
                    }
                }
            }
        }
    }
}
