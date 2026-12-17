@file:Suppress("DEPRECATION")

package io.github.chinaozy.liveqr.xposed

import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.view.Surface
import android.view.SurfaceHolder
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

object Camera1HookHandler {
    private val hookedCallbackClasses = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val cameraRelays = Collections.synchronizedMap(WeakHashMap<Camera, RelayEntry>())

    private data class RelayEntry(
        val targetSurface: Surface,
        val relay: GLPreviewRelay,
    )

    fun init(classLoader: ClassLoader, backend: IHookBackend) {
        val cameraClass = try {
            Class.forName("android.hardware.Camera", false, classLoader)
        } catch (t: Throwable) {
            backend.log("Camera1 class not found", t)
            return
        }

        hookSetPreviewTexture(cameraClass, backend)
        hookSetPreviewDisplay(cameraClass, backend)
        hookPreviewCallbacks(cameraClass, backend)
        hookLifecycle(cameraClass, backend)
    }

    private fun hookSetPreviewTexture(cameraClass: Class<*>, backend: IHookBackend) {
        try {
            val method = cameraClass.getDeclaredMethod("setPreviewTexture", SurfaceTexture::class.java)
            backend.hookMethod(method) { chain ->
                val camera = chain.thisObject as? Camera
                val targetSt = chain.args.firstOrNull() as? SurfaceTexture
                if (camera == null || targetSt == null) {
                    return@hookMethod chain.proceed(chain.args)
                }

                releaseCameraRelay(camera)
                val targetSurface = Surface(targetSt)
                val relay = GLPreviewRelay.getOrCreate(targetSurface, backend)
                val proxySt = relay?.inputSurfaceTexture
                if (relay != null && proxySt != null) {
                    try {
                        val size = camera.parameters?.previewSize
                        if (size != null) {
                            targetSt.setDefaultBufferSize(size.width, size.height)
                            relay.updateInputSize(size.width, size.height)
                        }
                    } catch (_: Throwable) {
                    }
                    cameraRelays[camera] = RelayEntry(targetSurface, relay)
                    val newArgs = chain.args.copyOf()
                    newArgs[0] = proxySt
                    return@hookMethod chain.proceed(newArgs)
                }

                targetSurface.release()
                chain.proceed(chain.args)
            }
        } catch (t: Throwable) {
            backend.log("Hook Camera.setPreviewTexture failed", t)
        }
    }

    private fun hookSetPreviewDisplay(cameraClass: Class<*>, backend: IHookBackend) {
        try {
            val method = cameraClass.getDeclaredMethod("setPreviewDisplay", SurfaceHolder::class.java)
            backend.hookMethod(method) { chain ->
                val camera = chain.thisObject as? Camera
                val holder = chain.args.firstOrNull() as? SurfaceHolder
                val targetSurface = holder?.surface
                if (camera == null || holder == null || targetSurface == null || !targetSurface.isValid) {
                    return@hookMethod chain.proceed(chain.args)
                }

                releaseCameraRelay(camera)
                val relay = GLPreviewRelay.getOrCreate(targetSurface, backend)
                val proxySurface = relay?.inputSurface
                if (relay != null && proxySurface != null) {
                    cameraRelays[camera] = RelayEntry(targetSurface, relay)
                    val proxyHolder = ProxySurfaceHolder(holder, proxySurface)
                    val newArgs = chain.args.copyOf()
                    newArgs[0] = proxyHolder
                    return@hookMethod chain.proceed(newArgs)
                }
                chain.proceed(chain.args)
            }
        } catch (t: Throwable) {
            backend.log("Hook Camera.setPreviewDisplay failed", t)
        }
    }

    private fun hookPreviewCallbacks(cameraClass: Class<*>, backend: IHookBackend) {
        val methods = listOf(
            "setPreviewCallback",
            "setPreviewCallbackWithBuffer",
            "setOneShotPreviewCallback",
        )
        for (name in methods) {
            try {
                val method = cameraClass.getDeclaredMethod(name, Camera.PreviewCallback::class.java)
                backend.hookMethod(method) { chain ->
                    val cb = chain.args.firstOrNull() as? Camera.PreviewCallback
                    if (cb != null) {
                        hookCallbackClass(cb.javaClass, backend)
                    }
                    chain.proceed(chain.args)
                }
            } catch (t: Throwable) {
                backend.log("Hook Camera.$name failed", t)
            }
        }
    }

    private fun hookCallbackClass(cbClass: Class<*>, backend: IHookBackend) {
        val name = cbClass.name
        if (!hookedCallbackClasses.add(name)) return
        try {
            val onPreviewFrame = cbClass.getDeclaredMethod(
                "onPreviewFrame",
                ByteArray::class.java,
                Camera::class.java,
            )
            backend.hookMethod(onPreviewFrame) { chain ->
                val data = chain.args.getOrNull(0) as? ByteArray
                val camera = chain.args.getOrNull(1) as? Camera
                if (data != null && camera != null && HookStateClient.shouldReplaceFrame()) {
                    try {
                        val size = camera.parameters?.previewSize
                        if (size != null && size.width > 0 && size.height > 0) {
                            QrFrameRenderer.copyNv21Into(
                                state = HookStateClient.currentState,
                                width = size.width,
                                height = size.height,
                                dest = data,
                            )
                        }
                    } catch (_: Throwable) {
                    }
                }
                chain.proceed(chain.args)
            }
            backend.log("Hooked PreviewCallback.onPreviewFrame on $name")
        } catch (t: Throwable) {
            backend.log("Hook onPreviewFrame failed on $name", t)
        }
    }

    private fun hookLifecycle(cameraClass: Class<*>, backend: IHookBackend) {
        for (name in listOf("stopPreview", "release")) {
            try {
                val method = cameraClass.getDeclaredMethod(name)
                backend.hookMethod(method) { chain ->
                    val camera = chain.thisObject as? Camera
                    if (camera != null && name == "release") {
                        releaseCameraRelay(camera)
                    }
                    chain.proceed(chain.args)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun releaseCameraRelay(camera: Camera) {
        val entry = cameraRelays.remove(camera) ?: return
        GLPreviewRelay.releaseFor(entry.targetSurface)
    }

    private class ProxySurfaceHolder(
        private val delegate: SurfaceHolder,
        private val proxySurface: Surface,
    ) : SurfaceHolder {
        override fun addCallback(callback: SurfaceHolder.Callback) = delegate.addCallback(callback)
        override fun removeCallback(callback: SurfaceHolder.Callback) = delegate.removeCallback(callback)
        override fun isCreating(): Boolean = delegate.isCreating
        @Deprecated("Deprecated in Java")
        override fun setType(type: Int) = delegate.setType(type)
        override fun setFixedSize(width: Int, height: Int) = delegate.setFixedSize(width, height)
        override fun setSizeFromLayout() = delegate.setSizeFromLayout()
        override fun setFormat(format: Int) = delegate.setFormat(format)
        override fun setKeepScreenOn(screenOn: Boolean) = delegate.setKeepScreenOn(screenOn)
        override fun lockCanvas(): Canvas? = delegate.lockCanvas()
        override fun lockCanvas(dirty: Rect?): Canvas? = delegate.lockCanvas(dirty)
        override fun unlockCanvasAndPost(canvas: Canvas?) = delegate.unlockCanvasAndPost(canvas)
        override fun getSurfaceFrame(): Rect = delegate.surfaceFrame
        override fun getSurface(): Surface = proxySurface
    }
}
