package com.realitywar.ar.render

import android.opengl.GLES20
import android.opengl.Matrix
import com.realitywar.ar.combat.DroneEntity
import com.realitywar.ar.combat.ExplosionEffect
import com.realitywar.ar.combat.LaserBeam
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

class Combat3DRenderer {
    private var program = 0
    private var posAttr = 0
    private var mvpUniform = 0
    private var colorUniform = 0

    private lateinit var octaBuffer: FloatBuffer
    private var octaVertexCount = 0

    private lateinit var ringBuffer: FloatBuffer
    private var ringVertexCount = 0

    private val lineBuffer: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val modelMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private var spinAngle = 0f

    fun createOnGlThread() {
        val vsCode = """
            uniform mat4 u_Mvp;
            attribute vec3 a_Pos;
            void main() {
                gl_Position = u_Mvp * vec4(a_Pos, 1.0);
            }
        """.trimIndent()

        val fsCode = """
            precision mediump float;
            uniform vec4 u_Color;
            void main() {
                gl_FragColor = u_Color;
            }
        """.trimIndent()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsCode)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsCode)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)

        posAttr = GLES20.glGetAttribLocation(program, "a_Pos")
        mvpUniform = GLES20.glGetUniformLocation(program, "u_Mvp")
        colorUniform = GLES20.glGetUniformLocation(program, "u_Color")

        buildOctahedron()
        buildOrbitRing()
    }

    private fun buildOctahedron() {
        val top = floatArrayOf(0f, 1f, 0f)
        val bot = floatArrayOf(0f, -1f, 0f)
        val p0 = floatArrayOf(1f, 0f, 0f)
        val p1 = floatArrayOf(0f, 0f, 1f)
        val p2 = floatArrayOf(-1f, 0f, 0f)
        val p3 = floatArrayOf(0f, 0f, -1f)

        val verts = floatArrayOf(
            *top, *p0, *p1,
            *top, *p1, *p2,
            *top, *p2, *p3,
            *top, *p3, *p0,
            *bot, *p1, *p0,
            *bot, *p2, *p1,
            *bot, *p3, *p2,
            *bot, *p0, *p3
        )
        octaVertexCount = verts.size / 3
        octaBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(verts)
                position(0)
            }
    }

    private fun buildOrbitRing() {
        val segments = 24
        val verts = FloatArray(segments * 3)
        for (i in 0 until segments) {
            val a = (i.toFloat() / segments) * 2.0f * Math.PI.toFloat()
            verts[i * 3] = cos(a) * 1.45f
            verts[i * 3 + 1] = 0f
            verts[i * 3 + 2] = sin(a) * 1.45f
        }
        ringVertexCount = segments
        ringBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(verts)
                position(0)
            }
    }

    fun drawScene(
        viewMatrix: FloatArray,
        projMatrix: FloatArray,
        drones: List<DroneEntity>,
        lasers: List<LaserBeam>,
        explosions: List<ExplosionEffect>,
        dt: Float
    ) {
        spinAngle = (spinAngle + dt * 110f) % 360f
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(posAttr)

        // 1. Draw Drones
        for (d in drones) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, d.pos.x, d.pos.y, d.pos.z)
            Matrix.rotateM(modelMatrix, 0, spinAngle + d.id * 45f, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, d.radius, d.radius * 0.85f, d.radius)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)

            val r = if (d.hitFlash > 0.1f) 1f else if (d.isBoss) 0.95f else 0.12f
            val g = if (d.hitFlash > 0.1f) 1f else if (d.isBoss) 0.15f else 0.20f
            val b = if (d.hitFlash > 0.1f) 1f else if (d.isBoss) 0.35f else 0.32f
            GLES20.glUniform4f(colorUniform, r, g, b, 0.92f)
            octaBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)

            GLES20.glLineWidth(4f)
            if (d.isBoss) {
                GLES20.glUniform4f(colorUniform, 1f, 0.25f, 0.45f, 1f)
            } else {
                GLES20.glUniform4f(colorUniform, 0f, 0.95f, 1f, 1f)
            }
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, octaVertexCount)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, d.pos.x, d.pos.y, d.pos.z)
            Matrix.rotateM(modelMatrix, 0, -spinAngle * 1.4f, 0.3f, 1f, 0.2f)
            Matrix.scaleM(modelMatrix, 0, d.radius, d.radius, d.radius)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glLineWidth(5f)
            val hpRatio = (d.hp.toFloat() / d.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
            GLES20.glUniform4f(colorUniform, 1f - hpRatio, hpRatio, 0.3f, 0.95f)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        // 2. Draw 3D Laser Beams
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, vpMatrix, 0)
        GLES20.glLineWidth(10f)
        for (l in lasers) {
            val alpha = (l.life / l.maxLife).coerceIn(0f, 1f)
            if (l.isEnemy) {
                GLES20.glUniform4f(colorUniform, 1f, 0.15f, 0.25f, alpha)
            } else {
                GLES20.glUniform4f(colorUniform, 0f, 0.95f, 1f, alpha)
            }
            lineBuffer.position(0)
            lineBuffer.put(
                floatArrayOf(
                    l.start.x, l.start.y, l.start.z,
                    l.end.x, l.end.y, l.end.z
                )
            )
            lineBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, lineBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
        }

        // 3. Draw 3D Hit & Kill Explosions
        for (e in explosions) {
            val progress = 1f - (e.life / e.maxLife).coerceIn(0f, 1f)
            val scale = if (e.isKill) 0.15f + progress * 0.75f else 0.08f + progress * 0.28f
            val alpha = (1f - progress).coerceIn(0f, 1f)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, e.pos.x, e.pos.y, e.pos.z)
            Matrix.rotateM(modelMatrix, 0, progress * 240f, 1f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, scale, scale, scale)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)

            GLES20.glLineWidth(6f)
            if (e.isKill) {
                GLES20.glUniform4f(colorUniform, 1f, 0.45f, 0.05f, alpha)
            } else {
                GLES20.glUniform4f(colorUniform, 1f, 0.95f, 0.2f, alpha)
            }
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        GLES20.glDisableVertexAttribArray(posAttr)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
