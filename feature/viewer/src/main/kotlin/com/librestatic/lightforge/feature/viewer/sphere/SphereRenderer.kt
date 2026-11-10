package com.librestatic.lightforge.feature.viewer.sphere

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.Surface
import com.librestatic.lightforge.core.mediastore.SphereCoverage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Draws an equirectangular picture as seen from the middle of a sphere: a full-screen quad whose fragment
 * shader turns every pixel into a view ray, rotates it by the current yaw / pitch and samples the texture at
 * the matching longitude / latitude. Everything outside a partial panorama's [coverage] is left black.
 *
 * The [view] is written from the UI thread and read on the GL thread; the picture is handed over through
 * [setBitmap], which must be called on the GL thread (`GLSurfaceView.queueEvent`).
 */
internal class SphereRenderer(
    private val onMaxTextureSize: (Int) -> Unit,
    /** True for a 360 video: the picture is an external (SurfaceTexture) texture fed through [onVideoSurface]. */
    private val video: Boolean = false,
    /** Called on the GL thread with the Surface a video player should render into. */
    private val onVideoSurface: (Surface) -> Unit = {},
    /** Called from any thread when a new video frame is ready to draw. */
    private val onFrameAvailable: () -> Unit = {},
) : GLSurfaceView.Renderer {
    @Volatile var view: SphereView = SphereView()
    @Volatile var coverage: SphereCoverage = SphereCoverage.Full

    /** Part of the frame one eye occupies: (1, 1) for mono, (1, 0.5) top-bottom, (0.5, 1) left-right (first eye shown). */
    @Volatile var eyeScale: Pair<Float, Float> = 1f to 1f
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private val textureMatrix = FloatArray(16)

    private var program = 0
    private var texture = 0
    private var pendingBitmap: Bitmap? = null
    private var hasTexture = false
    private var width = 1
    private var height = 1
    private val quad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        position(0)
    }

    /** Call on the GL thread; the bitmap is uploaded on the next frame and recycled afterwards. */
    fun setBitmap(bitmap: Bitmap) {
        pendingBitmap?.recycle()
        pendingBitmap = bitmap
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        program = buildProgram()
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        hasTexture = false
        if (video) {
            GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, texture)
            GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            surfaceTexture?.release()
            videoSurface?.release()
            val st = SurfaceTexture(texture)
            st.setOnFrameAvailableListener { onFrameAvailable() }
            surfaceTexture = st
            videoSurface = Surface(st).also(onVideoSurface)
        }
        val max = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, max, 0)
        onMaxTextureSize(max[0])
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, w, h)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val frames = surfaceTexture
        if (frames != null) {
            try {
                frames.updateTexImage()
                frames.getTransformMatrix(textureMatrix)
                hasTexture = true
            } catch (_: RuntimeException) {
                // The player released the surface; nothing to draw.
            }
        }
        pendingBitmap?.let { bitmap ->
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            bitmap.recycle()
            pendingBitmap = null
            hasTexture = true
        }
        if (!hasTexture) return
        val current = view
        val cov = coverage
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(if (video) GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D, texture)
        if (video) {
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, textureMatrix, 0)
        }
        val eye = eyeScale
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uEye"), eye.first, eye.second)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)
        val yaw = Math.toRadians(current.yawDegrees.toDouble())
        val pitch = Math.toRadians(current.pitchDegrees.toDouble())
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uAngles"),
            sin(yaw).toFloat(), cos(yaw).toFloat(), sin(pitch).toFloat(), cos(pitch).toFloat(),
        )
        val tanHalf = tan(Math.toRadians(current.fovDegrees / 2.0)).toFloat()
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uScale"), tanHalf * width / height, tanHalf)
        GLES20.glUniform4f(
            GLES20.glGetUniformLocation(program, "uCoverage"),
            cov.left, cov.top, cov.width, cov.height,
        )
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
    }

    private fun buildProgram(): Int {
        val vertex = compile(GLES20.GL_VERTEX_SHADER, VertexShader)
        val fragment = compile(GLES20.GL_FRAGMENT_SHADER, if (video) videoFragmentShader() else FragmentShader)
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, vertex)
        GLES20.glAttachShader(id, fragment)
        GLES20.glLinkProgram(id)
        return id
    }

    private fun compile(type: Int, source: String): Int {
        val id = GLES20.glCreateShader(type)
        GLES20.glShaderSource(id, source)
        GLES20.glCompileShader(id)
        return id
    }

    /** Releases the video texture and surface. Must run on the GL thread (`queueEvent`) while the view lives: the SurfaceTexture is confined to it. */
    fun release() {
        surfaceTexture?.release()
        videoSurface?.release()
        surfaceTexture = null
        videoSurface = null
    }

    private fun videoFragmentShader(): String = FragmentShader
        .replace("#ifdef GL_FRAGMENT_PRECISION_HIGH", "#extension GL_OES_EGL_image_external : require\n#ifdef GL_FRAGMENT_PRECISION_HIGH")
        .replace("uniform sampler2D uTexture;", "uniform samplerExternalOES uTexture;\nuniform mat4 uTexMatrix;")
        .replace("texture2D(uTexture, uv * uEye)", "texture2D(uTexture, (uTexMatrix * vec4(uv.x * uEye.x, 1.0 - uv.y * uEye.y, 0.0, 1.0)).xy)")

    private companion object {
        const val GL_TEXTURE_EXTERNAL_OES = 0x8D65

        const val VertexShader = """
            attribute vec2 aPosition;
            varying vec2 vNdc;
            void main() {
                vNdc = aPosition;
                gl_Position = vec4(aPosition, 0.0, 1.0);
            }
        """

        // uAngles = (sin yaw, cos yaw, sin pitch, cos pitch); uScale = (tan(fov/2) * aspect, tan(fov/2));
        // uCoverage = (left, top, width, height) of the picture as fractions of the full sphere.
        const val FragmentShader = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            varying vec2 vNdc;
            uniform sampler2D uTexture;
            uniform vec4 uAngles;
            uniform vec2 uScale;
            uniform vec4 uCoverage;
            uniform vec2 uEye;
            void main() {
                vec3 d = normalize(vec3(vNdc * uScale, 1.0));
                float y1 = d.y * uAngles.w + d.z * uAngles.z;
                float z1 = -d.y * uAngles.z + d.z * uAngles.w;
                float x2 = d.x * uAngles.y + z1 * uAngles.x;
                float z2 = -d.x * uAngles.x + z1 * uAngles.y;
                float lon = atan(x2, z2);
                float lat = asin(clamp(y1, -1.0, 1.0));
                float uFull = lon / 6.2831853 + 0.5;
                float vFull = 0.5 - lat / 3.1415927;
                if (uFull < uCoverage.x) uFull += 1.0;
                vec2 uv = (vec2(uFull, vFull) - uCoverage.xy) / uCoverage.zw;
                if (uv.x < 0.0 || uv.x > 1.0 || uv.y < 0.0 || uv.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                } else {
                    gl_FragColor = vec4(texture2D(uTexture, uv * uEye).rgb, 1.0);
                }
            }
        """
    }
}
