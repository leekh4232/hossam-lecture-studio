package kr.hossam.lecturestudio.android.feature.record

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** 문서 자리만 잘라 그리는 그림 장치를 열지 못함 */
internal class NoCropException(
    message: String,
) : RuntimeException(message)

/**
 * 화면 전체를 [input]으로 받아 일부를 [slots]개의 자리에 담아 두고, 고른 자리를 코덱의 [output]에 그리는 GL.
 * 만든 뒤에는 [attach]한 스레드에서만 부르고, [release] 전에 [detach]함
 */
internal class CropGl(
    output: Surface,
    private val width: Int,
    private val height: Int,
    slots: Int,
) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: EGLContext
    private val target: EGLSurface
    private val fromScreen: Program
    private val fromSlot: Program
    private val slots: List<Slot>
    private val screen: SurfaceTexture

    /** 화면을 받는 곳 */
    val input: Surface

    /** 받은 화면이 있는지 */
    var hasScreen = false
        private set

    private class Slot(
        val texture: Int,
        val frame: Int,
    )

    init {
        check(EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0), "eglInitialize")
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, CONFIG, 0, configs, 0, 1, count, 0) && count[0] > 0, "eglChooseConfig")
        val version = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, version, 0)
        check(context != EGL14.EGL_NO_CONTEXT, "eglCreateContext")
        target = EGL14.eglCreateWindowSurface(display, configs[0], output, intArrayOf(EGL14.EGL_NONE), 0)
        check(target != EGL14.EGL_NO_SURFACE, "eglCreateWindowSurface")
        attach()
        fromScreen = Program(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, "#extension GL_OES_EGL_image_external : require\n", "samplerExternalOES")
        fromSlot = Program(GLES20.GL_TEXTURE_2D, "", "sampler2D")
        this.slots = List(slots) { newSlot() }
        screen = SurfaceTexture(newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES))
        input = Surface(screen)
        checkGl("setup")
        detach()
    }

    fun attach() = check(EGL14.eglMakeCurrent(display, target, target, context), "eglMakeCurrent")

    fun detach() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
    }

    fun resizeInput(
        width: Int,
        height: Int,
    ) = screen.setDefaultBufferSize(width, height)

    /** 밀린 것을 건너뛰고 가장 새 화면을 집음 */
    fun latch() {
        repeat(MOST_QUEUED) {
            val before = screen.timestamp
            screen.updateTexImage()
            if (screen.timestamp == before) return
            hasScreen = true
        }
    }

    /** 앞서 받은 화면을 잊음. 다시 받을 때까지 [hasScreen]이 거짓 */
    fun forget() {
        latch()
        hasScreen = false
    }

    /** 집은 화면에서 [corners] 안쪽을 자리 [slot]에 담음 */
    fun keep(
        slot: Int,
        corners: FloatArray,
    ) {
        val matrix = FloatArray(16)
        screen.getTransformMatrix(matrix)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, slots[slot].frame)
        fromScreen.draw(floats(corners), matrix)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
    }

    /** 자리 [slot]의 그림을 [time]나노초의 것으로 코덱에 넘김 */
    fun show(
        slot: Int,
        time: Long,
    ) {
        fromSlot.draw(WHOLE, IDENTITY, slots[slot].texture)
        checkGl("draw")
        EGLExt.eglPresentationTimeANDROID(display, target, time)
        check(EGL14.eglSwapBuffers(display, target), "eglSwapBuffers")
    }

    fun release() {
        input.release()
        screen.release()
        EGL14.eglDestroySurface(display, target)
        EGL14.eglDestroyContext(display, context)
    }

    private fun newSlot(): Slot {
        val texture = newTexture(GLES20.GL_TEXTURE_2D)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        val frame = IntArray(1).also { GLES20.glGenFramebuffers(1, it, 0) }[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0)
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE, "framebuffer")
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return Slot(texture, frame)
    }

    private fun newTexture(kind: Int): Int {
        val texture = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        GLES20.glBindTexture(kind, texture)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return texture
    }

    /** 그림 하나를 화면 가득 그리는 셰이더. [kind]는 그림의 종류 */
    private inner class Program(
        private val kind: Int,
        extension: String,
        sampler: String,
    ) {
        private val id = GLES20.glCreateProgram()

        init {
            GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, VERTEX))
            GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, extension + FRAGMENT.replace("SAMPLER", sampler)))
            GLES20.glLinkProgram(id)
            val linked = IntArray(1).also { GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, it, 0) }[0]
            check(linked == GLES20.GL_TRUE, "program")
        }

        private val place = GLES20.glGetAttribLocation(id, "place")
        private val corner = GLES20.glGetAttribLocation(id, "corner")
        private val matrix = GLES20.glGetUniformLocation(id, "matrix")

        /** [texture]가 null이면 지금 집어 둔 그림 */
        fun draw(
            corners: FloatBuffer,
            turned: FloatArray,
            texture: Int? = null,
        ) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(id)
            if (texture != null) GLES20.glBindTexture(kind, texture)
            GLES20.glUniformMatrix4fv(matrix, 1, false, turned, 0)
            GLES20.glEnableVertexAttribArray(place)
            GLES20.glVertexAttribPointer(place, 2, GLES20.GL_FLOAT, false, 0, PLACES)
            GLES20.glEnableVertexAttribArray(corner)
            GLES20.glVertexAttribPointer(corner, 2, GLES20.GL_FLOAT, false, 0, corners)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    private companion object {
        /** 버퍼 줄에 밀릴 수 있는 화면의 수보다 넉넉한 값 */
        const val MOST_QUEUED = 5

        /** 코덱에 넘길 수 있는 그림. EGL14에는 이름이 없음 */
        const val EGL_RECORDABLE_ANDROID = 0x3142
        val CONFIG =
            intArrayOf(
                EGL14.EGL_RED_SIZE,
                8,
                EGL14.EGL_GREEN_SIZE,
                8,
                EGL14.EGL_BLUE_SIZE,
                8,
                EGL14.EGL_RENDERABLE_TYPE,
                EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID,
                1,
                EGL14.EGL_NONE,
            )

        // 띠 차례: 왼쪽 아래, 오른쪽 아래, 왼쪽 위, 오른쪽 위
        val PLACES = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        val WHOLE = floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        val IDENTITY = FloatArray(16) { if (it % 5 == 0) 1f else 0f }

        const val VERTEX = """
            attribute vec2 place;
            attribute vec2 corner;
            uniform mat4 matrix;
            varying vec2 at;
            void main() {
                gl_Position = vec4(place, 0.0, 1.0);
                at = (matrix * vec4(corner, 0.0, 1.0)).xy;
            }
        """

        const val FRAGMENT = """
            precision highp float;
            varying vec2 at;
            uniform SAMPLER picture;
            void main() {
                gl_FragColor = vec4(texture2D(picture, at).rgb, 1.0);
            }
        """

        fun shader(
            kind: Int,
            code: String,
        ): Int {
            val id = GLES20.glCreateShader(kind)
            GLES20.glShaderSource(id, code)
            GLES20.glCompileShader(id)
            val compiled = IntArray(1).also { GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, it, 0) }[0]
            check(compiled == GLES20.GL_TRUE, "shader")
            return id
        }

        fun floats(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(values)
                position(0)
            }

        fun check(
            done: Boolean,
            what: String,
        ) {
            if (!done) throw NoCropException(what)
        }

        fun checkGl(what: String) = check(GLES20.glGetError() == GLES20.GL_NO_ERROR, what)
    }
}
