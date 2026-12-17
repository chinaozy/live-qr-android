package io.github.chinaozy.liveqr.xposed

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight EGL14 + GLES20 preview surface relay.
 *
 * The real camera writes frames into [inputSurfaceTexture] / [inputSurface].
 * Depending on [HookStateClient.shouldReplaceFrame], this relay draws either the real
 * camera OES texture or the synthesized QR 2D texture onto the target app's [targetSurface],
 * allowing instant switching without restarting the camera session.
 */
class GLPreviewRelay private constructor(
    private val targetSurface: Surface,
    private val backend: IHookBackend,
) {
    private val glThread = HandlerThread("LiveQrGlRelay-${System.identityHashCode(this)}").apply { start() }
    private val glHandler = Handler(glThread.looper)
    private val released = AtomicBoolean(false)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var oesProgram = 0
    private var tex2dProgram = 0
    private var oesTexId = 0
    private var qrTexId = 0
    private var uploadedQrVersion: Long = -1L
    private var lastLoggedDimKey: Long = -1L

    private val stMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val identityMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    private val vertexBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(QUAD_VERTICES.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_VERTICES)
            position(0)
        }

    @Volatile
    var inputSurfaceTexture: SurfaceTexture? = null
        private set

    @Volatile
    var inputSurface: Surface? = null
        private set

    private val stateListener: () -> Unit = {
        if (!released.get()) {
            glHandler.post { drawCurrentFrame(hasNewOesFrame = false) }
        }
    }

    init {
        val latch = CountDownLatch(1)
        var initOk = false
        glHandler.post {
            initOk = initGl()
            latch.countDown()
        }
        latch.await(2, TimeUnit.SECONDS)
        if (initOk) {
            HookStateClient.addListener(stateListener)
        } else {
            release()
        }
    }

    val isReady: Boolean
        get() = !released.get() && inputSurface != null

    private fun initGl(): Boolean {
        try {
            if (!targetSurface.isValid) return false
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false

            val version = IntArray(2)
            if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0 || configs[0] == null
            ) {
                return false
            }

            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (eglContext == EGL14.EGL_NO_CONTEXT) return false

            val surfAttribs = intArrayOf(EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], targetSurface, surfAttribs, 0)
            if (eglSurface == EGL14.EGL_NO_SURFACE) return false

            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false

            oesProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER_OES)
            tex2dProgram = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER_2D)
            if (oesProgram == 0 || tex2dProgram == 0) return false

            val textures = IntArray(2)
            GLES20.glGenTextures(2, textures, 0)
            oesTexId = textures[0]
            qrTexId = textures[1]

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, qrTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(oesTexId)
            st.setDefaultBufferSize(1280, 720)
            st.setOnFrameAvailableListener({
                if (!released.get()) {
                    glHandler.post { drawCurrentFrame(hasNewOesFrame = true) }
                }
            }, glHandler)

            inputSurfaceTexture = st
            inputSurface = Surface(st)

            // Draw initial frame if virtual cam replacement is already active
            if (HookStateClient.shouldReplaceFrame()) {
                drawCurrentFrame(hasNewOesFrame = false)
            }
            return true
        } catch (t: Throwable) {
            backend.log("GLPreviewRelay initGl failed: ${t.message}")
            return false
        }
    }

    private fun drawCurrentFrame(hasNewOesFrame: Boolean) {
        if (released.get() || eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        if (!targetSurface.isValid) {
            release()
            return
        }
        try {
            if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return

            if (hasNewOesFrame) {
                inputSurfaceTexture?.let { st ->
                    st.updateTexImage()
                    st.getTransformMatrix(stMatrix)
                }
            }

            val dims = IntArray(2)
            EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_WIDTH, dims, 0)
            EGL14.eglQuerySurface(eglDisplay, eglSurface, EGL14.EGL_HEIGHT, dims, 1)
            val surfW = dims[0].coerceAtLeast(64)
            val surfH = dims[1].coerceAtLeast(64)
            val dm = Resources.getSystem().displayMetrics
            val dispW = dm.widthPixels.coerceAtLeast(1)
            val dispH = dm.heightPixels.coerceAtLeast(1)
            val dimKey = (surfW.toLong() shl 42) xor (surfH.toLong() shl 28) xor (dispW.toLong() shl 14) xor dispH.toLong()
            if (dimKey != lastLoggedDimKey) {
                lastLoggedDimKey = dimKey
                backend.log("GLPreviewRelay surface=${surfW}x${surfH} display=${dispW}x${dispH}")
            }
            GLES20.glViewport(0, 0, surfW, surfH)

            if (HookStateClient.shouldReplaceFrame()) {
                val state = HookStateClient.currentState
                val version = computeStateVersion(state, surfW, surfH, dispW, dispH)
                if (version != uploadedQrVersion) {
                    val bmp: Bitmap = QrFrameRenderer.getPreviewBitmap(
                        state = state,
                        width = surfW,
                        height = surfH,
                        displayWidth = dispW,
                        displayHeight = dispH,
                    )
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, qrTexId)
                    GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
                    uploadedQrVersion = version
                }
                drawQuad(tex2dProgram, GLES20.GL_TEXTURE_2D, qrTexId, flipYMatrix())
            } else {
                drawQuad(oesProgram, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId, stMatrix)
            }

            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        } catch (t: Throwable) {
            backend.log("GLPreviewRelay draw failed: ${t.message}")
        }
    }

    private fun drawQuad(program: Int, target: Int, texId: Int, texMatrix: FloatArray) {
        GLES20.glUseProgram(program)
        val aPos = GLES20.glGetAttribLocation(program, "aPosition")
        val aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
        val uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        val uTexture = GLES20.glGetUniformLocation(program, "uTexture")

        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        vertexBuffer.position(2)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 16, vertexBuffer)

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(target, texId)
        GLES20.glUniform1i(uTexture, 0)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun computeStateVersion(
        state: io.github.chinaozy.liveqr.ipc.IpcContract.VirtualCamState,
        w: Int,
        h: Int,
        dispW: Int,
        dispH: Int,
    ): Long {
        var acc = state.seq * 1_000_003L
        acc = acc * 31 + state.noQrMode
        acc = acc * 31 + state.qrScale.toBits()
        acc = acc * 31 + (if (state.mirrorHorizontal) 1 else 0)
        acc = acc * 31 + w
        acc = acc * 31 + h
        acc = acc * 31 + dispW
        acc = acc * 31 + dispH
        return acc
    }

    private fun flipYMatrix(): FloatArray {
        val m = identityMatrix.copyOf()
        Matrix.translateM(m, 0, 0f, 1f, 0f)
        Matrix.scaleM(m, 0, 1f, -1f, 1f)
        return m
    }

    fun updateInputSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            inputSurfaceTexture?.setDefaultBufferSize(width, height)
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        HookStateClient.removeListener(stateListener)
        glHandler.post {
            try {
                inputSurface?.release()
                inputSurface = null
                inputSurfaceTexture?.release()
                inputSurfaceTexture = null
                if (oesProgram != 0) GLES20.glDeleteProgram(oesProgram)
                if (tex2dProgram != 0) GLES20.glDeleteProgram(tex2dProgram)
                if (oesTexId != 0 || qrTexId != 0) {
                    GLES20.glDeleteTextures(2, intArrayOf(oesTexId, qrTexId), 0)
                }
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(
                        eglDisplay,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT,
                    )
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
            } catch (_: Throwable) {
            } finally {
                eglDisplay = EGL14.EGL_NO_DISPLAY
                eglContext = EGL14.EGL_NO_CONTEXT
                eglSurface = EGL14.EGL_NO_SURFACE
                glThread.quitSafely()
            }
        }
    }

    companion object {
        private val activeRelays = WeakHashMap<Surface, GLPreviewRelay>()

        @Synchronized
        fun getOrCreate(targetSurface: Surface, backend: IHookBackend): GLPreviewRelay? {
            if (!targetSurface.isValid) return null
            val existing = activeRelays[targetSurface]
            if (existing != null && existing.isReady) {
                return existing
            }
            val created = GLPreviewRelay(targetSurface, backend)
            if (!created.isReady) return null
            activeRelays[targetSurface] = created
            return created
        }

        @Synchronized
        fun releaseFor(targetSurface: Surface?) {
            if (targetSurface == null) return
            activeRelays.remove(targetSurface)?.release()
        }

        private val QUAD_VERTICES = floatArrayOf(
            -1f, -1f, 0f, 0f,
            1f, -1f, 1f, 0f,
            -1f, 1f, 0f, 1f,
            1f, 1f, 1f, 1f,
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * vec4(aTexCoord.xy, 0.0, 1.0)).xy;
            }
        """

        private const val FRAGMENT_SHADER_OES = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """

        private const val FRAGMENT_SHADER_2D = """
            precision mediump float;
            varying vec2 vTexCoord;
            uniform sampler2D uTexture;
            void main() {
                gl_FragColor = texture2D(uTexture, vTexCoord);
            }
        """

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            if (shader == 0) return 0
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                GLES20.glDeleteShader(shader)
                return 0
            }
            return shader
        }

        private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
            if (vs == 0 || fs == 0) return 0
            val program = GLES20.glCreateProgram()
            if (program == 0) return 0
            GLES20.glAttachShader(program, vs)
            GLES20.glAttachShader(program, fs)
            GLES20.glLinkProgram(program)
            val linked = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (linked[0] == 0) {
                GLES20.glDeleteProgram(program)
                return 0
            }
            return program
        }
    }
}
