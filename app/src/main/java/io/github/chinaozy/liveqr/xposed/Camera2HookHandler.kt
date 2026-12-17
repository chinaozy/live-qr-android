package io.github.chinaozy.liveqr.xposed

import android.graphics.ImageFormat
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.view.Surface
import java.nio.ByteBuffer
import java.util.Collections
import java.util.WeakHashMap

object Camera2HookHandler {

    private data class ImageReaderMeta(
        val width: Int,
        val height: Int,
        val format: Int,
    )

    private data class PlaneMeta(
        val width: Int,
        val height: Int,
        val format: Int,
        val planeIndex: Int,
        val rowStride: Int,
        val pixelStride: Int,
    )

    private val imageReaderSurfaces = Collections.synchronizedMap(WeakHashMap<Surface, ImageReaderMeta>())
    private val hookedPlanes = Collections.synchronizedMap(WeakHashMap<Image.Plane, PlaneMeta>())

    @Volatile
    private var planeGetBufferHooked = false

    fun init(classLoader: ClassLoader, backend: IHookBackend) {
        hookImageReader(classLoader, backend)
        hookCaptureRequestBuilder(classLoader, backend)
        hookCameraDeviceImplSessions(classLoader, backend)
    }

    private fun hookImageReader(classLoader: ClassLoader, backend: IHookBackend) {
        val readerClass = try {
            Class.forName("android.media.ImageReader", false, classLoader)
        } catch (t: Throwable) {
            backend.log("ImageReader class not found", t)
            return
        }

        // Track ImageReader surfaces so we don't wrap them in GLPreviewRelay
        for (method in readerClass.declaredMethods) {
            if (method.name == "newInstance") {
                backend.hookMethod(method) { chain ->
                    val reader = chain.proceed(chain.args) as? ImageReader
                    if (reader != null) {
                        try {
                            imageReaderSurfaces[reader.surface] = ImageReaderMeta(
                                width = reader.width,
                                height = reader.height,
                                format = reader.imageFormat,
                            )
                        } catch (_: Throwable) {
                        }
                    }
                    reader
                }
            }
        }

        // Hook acquireLatestImage / acquireNextImage to register planes for replacement
        for (methodName in listOf("acquireLatestImage", "acquireNextImage")) {
            try {
                val method = readerClass.getDeclaredMethod(methodName)
                backend.hookMethod(method) { chain ->
                    val image = chain.proceed(chain.args) as? Image
                    if (image != null && HookStateClient.shouldReplaceFrame()) {
                        registerImagePlanes(image, backend)
                    }
                    image
                }
            } catch (t: Throwable) {
                backend.log("Hook ImageReader.$methodName failed", t)
            }
        }
    }

    private fun registerImagePlanes(image: Image, backend: IHookBackend) {
        val format = try {
            image.format
        } catch (_: Throwable) {
            return
        }
        if (format != ImageFormat.YUV_420_888 && format != ImageFormat.JPEG) return

        val width = image.width
        val height = image.height
        val planes = try {
            image.planes
        } catch (_: Throwable) {
            return
        } ?: return

        for (index in planes.indices) {
            val plane = planes[index]
            ensureSurfacePlaneHooked(plane.javaClass, backend)
            hookedPlanes[plane] = PlaneMeta(
                width = width,
                height = height,
                format = format,
                planeIndex = index,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
            )
        }
    }

    private fun ensureSurfacePlaneHooked(planeClass: Class<*>, backend: IHookBackend) {
        if (planeGetBufferHooked) return
        synchronized(this) {
            if (planeGetBufferHooked) return
            try {
                val getBuffer = planeClass.getDeclaredMethod("getBuffer")
                backend.hookMethod(getBuffer) { chain ->
                    val original = chain.proceed(chain.args) as? ByteBuffer
                    val plane = chain.thisObject as? Image.Plane
                    val meta = if (plane != null) hookedPlanes[plane] else null
                    if (meta != null && original != null && HookStateClient.shouldReplaceFrame()) {
                        val state = HookStateClient.currentState
                        return@hookMethod when (meta.format) {
                            ImageFormat.YUV_420_888 -> QrFrameRenderer.getYuv420PlaneBuffer(
                                state = state,
                                width = meta.width,
                                height = meta.height,
                                planeIndex = meta.planeIndex,
                                rowStride = meta.rowStride,
                                pixelStride = meta.pixelStride,
                                capacity = original.capacity(),
                            )
                            ImageFormat.JPEG -> QrFrameRenderer.getJpegBuffer(
                                state = state,
                                width = meta.width,
                                height = meta.height,
                            )
                            else -> original
                        }
                    }
                    original
                }
                planeGetBufferHooked = true
                backend.log("Hooked ${planeClass.name}.getBuffer()")
            } catch (t: Throwable) {
                backend.log("Hook ${planeClass.name}.getBuffer() failed", t)
            }
        }
    }

    private fun hookCaptureRequestBuilder(classLoader: ClassLoader, backend: IHookBackend) {
        try {
            val builderClass = CaptureRequest.Builder::class.java
            val addTarget = builderClass.getDeclaredMethod("addTarget", Surface::class.java)
            backend.hookMethod(addTarget) { chain ->
                val surface = chain.args.firstOrNull() as? Surface
                val mapped = mapSurfaceIfPreview(surface, backend)
                if (mapped != null && mapped !== surface) {
                    val newArgs = chain.args.copyOf()
                    newArgs[0] = mapped
                    chain.proceed(newArgs)
                } else {
                    chain.proceed(chain.args)
                }
            }

            val removeTarget = builderClass.getDeclaredMethod("removeTarget", Surface::class.java)
            backend.hookMethod(removeTarget) { chain ->
                val surface = chain.args.firstOrNull() as? Surface
                val mapped = mapSurfaceIfPreview(surface, backend)
                if (mapped != null && mapped !== surface) {
                    val newArgs = chain.args.copyOf()
                    newArgs[0] = mapped
                    chain.proceed(newArgs)
                } else {
                    chain.proceed(chain.args)
                }
            }
        } catch (t: Throwable) {
            backend.log("Hook CaptureRequest.Builder targets failed", t)
        }
    }

    private fun hookCameraDeviceImplSessions(classLoader: ClassLoader, backend: IHookBackend) {
        val deviceImplClass = try {
            Class.forName("android.hardware.camera2.impl.CameraDeviceImpl", false, classLoader)
        } catch (t: Throwable) {
            backend.log("CameraDeviceImpl class not found", t)
            return
        }

        val sessionMethodNames = setOf(
            "createCaptureSession",
            "createCaptureSessionByOutputConfigurations",
            "createReprocessableCaptureSession",
            "createReprocessableCaptureSessionByConfigurations",
            "createConstrainedHighSpeedCaptureSession",
        )

        for (method in deviceImplClass.declaredMethods) {
            if (method.name in sessionMethodNames) {
                backend.hookMethod(method) { chain ->
                    val args = chain.args.copyOf()
                    rewriteSessionArgs(args, backend)
                    chain.proceed(args)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun rewriteSessionArgs(args: Array<Any?>, backend: IHookBackend) {
        for (i in args.indices) {
            val arg = args[i] ?: continue
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && arg is SessionConfiguration) {
                val origConfigs = arg.outputConfigurations
                val mapped = mapOutputConfigurations(origConfigs, backend)
                if (mapped !== origConfigs) {
                    args[i] = SessionConfiguration(
                        arg.sessionType,
                        mapped,
                        arg.executor,
                        arg.stateCallback,
                    ).apply {
                        if (arg.inputConfiguration != null) {
                            inputConfiguration = arg.inputConfiguration
                        }
                        if (arg.sessionParameters != null) {
                            sessionParameters = arg.sessionParameters
                        }
                    }
                }
            } else if (arg is List<*> && arg.isNotEmpty()) {
                when (arg.firstOrNull()) {
                    is Surface -> {
                        val list = arg as List<Surface>
                        args[i] = list.map { mapSurfaceIfPreview(it, backend) ?: it }
                    }
                    is OutputConfiguration -> {
                        val list = arg as List<OutputConfiguration>
                        args[i] = mapOutputConfigurations(list, backend)
                    }
                }
            }
        }
    }

    private fun mapOutputConfigurations(
        configs: List<OutputConfiguration>,
        backend: IHookBackend,
    ): List<OutputConfiguration> {
        var changed = false
        val out = configs.map { cfg ->
            val surface = cfg.surface
            if (surface != null) {
                val mapped = mapSurfaceIfPreview(surface, backend)
                if (mapped != null && mapped !== surface) {
                    changed = true
                    OutputConfiguration(cfg.surfaceGroupId, mapped)
                } else {
                    cfg
                }
            } else {
                cfg
            }
        }
        return if (changed) out else configs
    }

    private fun mapSurfaceIfPreview(surface: Surface?, backend: IHookBackend): Surface? {
        if (surface == null || !surface.isValid) return surface
        if (imageReaderSurfaces.containsKey(surface)) {
            return surface
        }
        val relay = GLPreviewRelay.getOrCreate(surface, backend) ?: return surface
        return relay.inputSurface ?: surface
    }
}
