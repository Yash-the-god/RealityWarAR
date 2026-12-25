package com.realitywar.ar.render

import android.opengl.GLES20
import android.opengl.Matrix
import com.realitywar.ar.combat.CombatUnit
import com.realitywar.ar.combat.EnemyArchetype
import com.realitywar.ar.combat.ExplosionEffect
import com.realitywar.ar.combat.LaserBeam
import com.realitywar.ar.combat.PlasmaBolt
import com.realitywar.ar.combat.SkinRepository
import com.realitywar.ar.combat.TeamSide
import com.realitywar.ar.combat.Vec3
import com.realitywar.ar.combat.WeaponSkin
import com.realitywar.ar.combat.WeaponSpec
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.cos
import kotlin.math.sin

class Combat3DRenderer {
    private var program = 0
    private var posAttr = 0
    private var mvpUniform = 0
    private var mvUniform = 0
    private var colorUniform = 0
    private var lightUniform = 0
    private var useDepthUniform = 0
    private var depthTexUniform = 0
    private var uvBLUniform = 0
    private var uvBRUniform = 0
    private var uvTLUniform = 0
    private var uvTRUniform = 0

    private lateinit var cubeBuffer: FloatBuffer
    private var cubeVertexCount = 0
    private lateinit var octaBuffer: FloatBuffer
    private var octaVertexCount = 0
    private lateinit var ringBuffer: FloatBuffer
    private var ringVertexCount = 0

    private val lineBuffer: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val modelMatrix = FloatArray(16)
    private val mvMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val gunRootMatrix = FloatArray(16)
    private val partMatrix = FloatArray(16)
    private var currentViewMatrix = FloatArray(16)

    private var animTime = 0f

    fun createOnGlThread() {
        val vsCode = """
            uniform mat4 u_Mvp;
            uniform mat4 u_Mv;
            attribute vec3 a_Pos;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                vec4 clip = u_Mvp * vec4(a_Pos, 1.0);
                gl_Position = clip;
                v_Ndc = clip.xy / max(abs(clip.w), 0.0001);
                v_ViewDepth = -(u_Mv * vec4(a_Pos, 1.0)).z;
            }
        """.trimIndent()

        val fsCode = """
            precision mediump float;
            uniform vec4 u_Color;
            uniform float u_LightIntensity;
            uniform float u_UseDepth;
            uniform sampler2D u_DepthTex;
            uniform vec2 u_UvBL;
            uniform vec2 u_UvBR;
            uniform vec2 u_UvTL;
            uniform vec2 u_UvTR;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                vec3 litRgb = u_Color.rgb * clamp(u_LightIntensity, 0.58, 1.32);
                float outAlpha = u_Color.a;
                if (u_UseDepth > 0.5 && v_ViewDepth > 0.25) {
                    vec2 screenUv = clamp(v_Ndc * 0.5 + 0.5, 0.0, 1.0);
                    vec2 bottom = mix(u_UvBL, u_UvBR, screenUv.x);
                    vec2 top = mix(u_UvTL, u_UvTR, screenUv.x);
                    vec2 depthUv = mix(bottom, top, screenUv.y);
                    vec4 dSample = texture2D(u_DepthTex, depthUv);
                    float realDepthMm = dSample.r * 255.0 + dSample.a * 65280.0;
                    float realDepthM = realDepthMm * 0.001;
                    if (realDepthM > 0.18 && realDepthM < 7.5 && v_ViewDepth > realDepthM + 0.16) {
                        outAlpha *= 0.14;
                    }
                }
                gl_FragColor = vec4(litRgb, outAlpha);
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
        mvUniform = GLES20.glGetUniformLocation(program, "u_Mv")
        colorUniform = GLES20.glGetUniformLocation(program, "u_Color")
        lightUniform = GLES20.glGetUniformLocation(program, "u_LightIntensity")
        useDepthUniform = GLES20.glGetUniformLocation(program, "u_UseDepth")
        depthTexUniform = GLES20.glGetUniformLocation(program, "u_DepthTex")
        uvBLUniform = GLES20.glGetUniformLocation(program, "u_UvBL")
        uvBRUniform = GLES20.glGetUniformLocation(program, "u_UvBR")
        uvTLUniform = GLES20.glGetUniformLocation(program, "u_UvTL")
        uvTRUniform = GLES20.glGetUniformLocation(program, "u_UvTR")

        buildUnitCube()
        buildOctahedron()
        buildOrbitRing()
    }

    private fun buildUnitCube() {
        val s = 0.5f
        val verts = floatArrayOf(
            -s,-s, s,  s,-s, s,  s, s, s,  -s,-s, s,  s, s, s, -s, s, s,
             s,-s,-s, -s,-s,-s, -s, s,-s,   s,-s,-s, -s, s,-s,  s, s,-s,
            -s,-s,-s, -s,-s, s, -s, s, s,  -s,-s,-s, -s, s, s, -s, s,-s,
             s,-s, s,  s,-s,-s,  s, s,-s,   s,-s, s,  s, s,-s,  s, s, s,
            -s, s, s,  s, s, s,  s, s,-s,  -s, s, s,  s, s,-s, -s, s,-s,
            -s,-s,-s,  s,-s,-s,  s,-s, s,  -s,-s,-s,  s,-s, s, -s,-s, s
        )
        cubeVertexCount = verts.size / 3
        cubeBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(verts)
                position(0)
            }
    }

    private fun buildOctahedron() {
        val top = floatArrayOf(0f, 1f, 0f)
        val bot = floatArrayOf(0f, -1f, 0f)
        val p0 = floatArrayOf(1f, 0f, 0f)
        val p1 = floatArrayOf(0f, 0f, 1f)
        val p2 = floatArrayOf(-1f, 0f, 0f)
        val p3 = floatArrayOf(0f, 0f, -1f)

        val verts = floatArrayOf(
            *top, *p0, *p1, *top, *p1, *p2, *top, *p2, *p3, *top, *p3, *p0,
            *bot, *p1, *p0, *bot, *p2, *p1, *bot, *p3, *p2, *bot, *p0, *p3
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
        units: List<CombatUnit>,
        lasers: List<LaserBeam>,
        bolts: List<PlasmaBolt>,
        explosions: List<ExplosionEffect>,
        weapon: WeaponSpec,
        evoLevel: Int,
        recoil: Float,
        muzzleFlashTimer: Float,
        isReloading: Boolean,
        dt: Float,
        sharedOriginBeacon: Vec3? = null,
        lightIntensity: Float = 1.0f,
        depthOcclusion: DepthOcclusionHelper? = null,
        skin: WeaponSkin = SkinRepository.getActive()
    ) {
        animTime += dt
        val spinAngle = (animTime * 120f) % 360f
        currentViewMatrix = viewMatrix
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(posAttr)
        GLES20.glUniform1f(lightUniform, lightIntensity)

        val useDepth = depthOcclusion != null && depthOcclusion.hasValidDepth && depthOcclusion.depthTextureId > 0
        if (useDepth && depthOcclusion != null) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthOcclusion.depthTextureId)
            GLES20.glUniform1i(depthTexUniform, 1)
            GLES20.glUniform2f(uvBLUniform, depthOcclusion.uvCorners[0], depthOcclusion.uvCorners[1])
            GLES20.glUniform2f(uvBRUniform, depthOcclusion.uvCorners[2], depthOcclusion.uvCorners[3])
            GLES20.glUniform2f(uvTLUniform, depthOcclusion.uvCorners[4], depthOcclusion.uvCorners[5])
            GLES20.glUniform2f(uvTRUniform, depthOcclusion.uvCorners[6], depthOcclusion.uvCorners[7])
            GLES20.glUniform1f(useDepthUniform, 1.0f)
        } else {
            GLES20.glUniform1f(useDepthUniform, 0.0f)
        }

        if (sharedOriginBeacon != null) {
            drawCalibrationBeacon(sharedOriginBeacon, spinAngle)
        }

        for (u in units) {
            if (!u.isAlive) continue
            when (u.archetype) {
                EnemyArchetype.SQUAD_AVATAR -> drawSquadAvatar(u, spinAngle)
                EnemyArchetype.PRACTICE_TARGET -> drawPracticeBullseye(u, spinAngle)
                else -> drawAiDrone(u, spinAngle)
            }
        }

        // Lasers (world space)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, vpMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, viewMatrix, 0)
        for (l in lasers) {
            val alpha = (l.life / l.maxLife).coerceIn(0f, 1f)
            GLES20.glLineWidth(l.width)
            GLES20.glUniform4f(colorUniform, l.r, l.g, l.b, alpha)
            lineBuffer.position(0)
            lineBuffer.put(floatArrayOf(l.start.x, l.start.y, l.start.z, l.end.x, l.end.y, l.end.z))
            lineBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, lineBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
        }

        // Plasma Bolts
        for (b in bolts) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, b.pos.x, b.pos.y, b.pos.z)
            Matrix.rotateM(modelMatrix, 0, spinAngle * 3f, 1f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, 0.08f, 0.08f, 0.08f)
            uploadWorldMatrices()
            GLES20.glUniform4f(colorUniform, b.r, b.g, b.b, 0.95f)
            octaBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
        }

        // Shockwave Explosions
        for (e in explosions) {
            val progress = 1f - (e.life / e.maxLife).coerceIn(0f, 1f)
            val scale = if (e.isKill) 0.16f + progress * 0.95f else 0.08f + progress * 0.30f
            val alpha = (1f - progress).coerceIn(0f, 1f)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, e.pos.x, e.pos.y, e.pos.z)
            Matrix.rotateM(modelMatrix, 0, progress * 240f, 1f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, scale, scale, scale)
            uploadWorldMatrices()
            GLES20.glLineWidth(6f)
            GLES20.glUniform4f(colorUniform, e.r, e.g, e.b, alpha)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        // 1st-Person Evo Gun (Never occluded by real-world depth)
        GLES20.glUniform1f(useDepthUniform, 0.0f)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        drawFirstPersonEvoWeapon(projMatrix, weapon, skin, evoLevel, recoil, muzzleFlashTimer, isReloading, spinAngle)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glDisableVertexAttribArray(posAttr)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun uploadWorldMatrices() {
        Matrix.multiplyMM(mvMatrix, 0, currentViewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, mvMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
    }

    private fun drawCalibrationBeacon(pos: Vec3, spinAngle: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pos.x, pos.y, pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle * 0.8f, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 0.25f, 0.25f, 0.25f)
        uploadWorldMatrices()
        GLES20.glLineWidth(5f)
        GLES20.glUniform4f(colorUniform, 0.0f, 1.0f, 0.72f, 0.85f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)

        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, vpMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, currentViewMatrix, 0)
        GLES20.glLineWidth(4f)
        GLES20.glUniform4f(colorUniform, 0.0f, 0.95f, 1.0f, 0.55f)
        lineBuffer.position(0)
        lineBuffer.put(floatArrayOf(pos.x, pos.y, pos.z, pos.x, pos.y + 0.9f, pos.z))
        lineBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, lineBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
    }

    private fun drawPracticeBullseye(u: CombatUnit, spinAngle: Float) {
        // Concentric glowing holographic rings + core
        for (i in 0..1) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
            Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, if (i == 0) spinAngle else -spinAngle * 1.4f, 0f, 1f, 0f)
            val sc = u.radius * (if (i == 0) 0.95f else 0.55f)
            Matrix.scaleM(modelMatrix, 0, sc, sc, sc)
            uploadWorldMatrices()
            GLES20.glLineWidth(6f)
            if (u.hitFlash > 0.1f) {
                GLES20.glUniform4f(colorUniform, 1f, 1f, 1f, 1f)
            } else if (i == 0) {
                GLES20.glUniform4f(colorUniform, 0.0f, 0.95f, 1.0f, 0.95f)
            } else {
                GLES20.glUniform4f(colorUniform, 1.0f, 0.25f, 0.45f, 0.95f)
            }
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.scaleM(modelMatrix, 0, u.radius * 0.36f, u.radius * 0.36f, u.radius * 0.36f)
        uploadWorldMatrices()
        GLES20.glUniform4f(colorUniform, 1f, 0.85f, 0.1f, 0.95f)
        octaBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
    }

    private fun drawAiDrone(u: CombatUnit, spinAngle: Float) {
        val (cr, cg, cb) = when (u.archetype) {
            EnemyArchetype.BOSS_DREADNOUGHT -> Triple(1.0f, 0.16f, 0.25f)
            EnemyArchetype.PHANTOM_DODGER -> Triple(0.75f, 0.18f, 1.0f)
            EnemyArchetype.STRIKER -> Triple(1.0f, 0.50f, 0.08f)
            else -> Triple(0.05f, 0.85f, 1.0f)
        }

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle + u.id * 45f, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, u.radius, u.radius * 0.85f, u.radius)
        uploadWorldMatrices()

        if (u.hitFlash > 0.1f) {
            GLES20.glUniform4f(colorUniform, 1f, 1f, 1f, 0.98f)
        } else {
            GLES20.glUniform4f(colorUniform, cr * 0.28f, cg * 0.28f, cb * 0.35f, 0.92f)
        }
        octaBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)

        GLES20.glLineWidth(4.5f)
        GLES20.glUniform4f(colorUniform, cr, cg, cb, 1f)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, octaVertexCount)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle * 0.8f + u.id * 30f, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, u.radius * 2.1f, u.radius * 0.16f, u.radius * 0.35f)
        uploadWorldMatrices()
        GLES20.glUniform4f(colorUniform, cr, cg, cb, 0.80f)
        cubeBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)

        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, -spinAngle * 1.5f, 0.3f, 1f, 0.2f)
        Matrix.scaleM(modelMatrix, 0, u.radius, u.radius, u.radius)
        uploadWorldMatrices()
        GLES20.glLineWidth(5.5f)
        val hpRatio = (u.hp.toFloat() / u.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        GLES20.glUniform4f(colorUniform, 1f - hpRatio, hpRatio, 0.25f, 0.95f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
    }

    private fun drawSquadAvatar(u: CombatUnit, spinAngle: Float) {
        val (tr, tg, tb) = when {
            u.isAlly -> Triple(0.10f, 0.65f, 1.0f)
            u.team == TeamSide.BLUE -> Triple(0.10f, 0.65f, 1.0f)
            u.team == TeamSide.RED -> Triple(1.0f, 0.18f, 0.28f)
            else -> Triple(1.0f, 0.68f, 0.08f)
        }

        drawWorldCube(
            u.pos.x, u.pos.y - 0.12f, u.pos.z,
            0.38f, 0.54f, 0.24f,
            if (u.hitFlash > 0.1f) 1f else tr * 0.35f,
            if (u.hitFlash > 0.1f) 1f else tg * 0.35f,
            if (u.hitFlash > 0.1f) 1f else tb * 0.42f,
            0.90f
        )
        drawWorldCube(
            u.pos.x, u.pos.y + 0.28f, u.pos.z,
            0.24f, 0.24f, 0.24f,
            if (u.hitFlash > 0.1f) 1f else tr,
            if (u.hitFlash > 0.1f) 1f else tg,
            if (u.hitFlash > 0.1f) 1f else tb,
            0.95f
        )
        drawWorldCube(
            u.pos.x, u.pos.y + 0.08f, u.pos.z,
            0.54f, 0.12f, 0.26f,
            tr, tg, tb, 0.85f
        )
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y + 0.50f, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 0.22f, 0.22f, 0.22f)
        uploadWorldMatrices()
        GLES20.glLineWidth(6f)
        val hpRatio = (u.hp.toFloat() / u.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        GLES20.glUniform4f(colorUniform, 1f - hpRatio, hpRatio, 0.3f, 0.95f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
    }

    private fun drawWorldCube(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        uploadWorldMatrices()
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        cubeBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun drawFirstPersonEvoWeapon(
        projMatrix: FloatArray,
        weapon: WeaponSpec,
        skin: WeaponSkin,
        evoLevel: Int,
        recoil: Float,
        muzzleFlashTimer: Float,
        isReloading: Boolean,
        spinAngle: Float
    ) {
        val bobX = sin(animTime * 2.2f) * 0.006f
        val bobY = cos(animTime * 4.4f) * 0.005f
        val reloadPitch = if (isReloading) -32f else 0f
        val reloadDrop = if (isReloading) -0.08f else 0f

        Matrix.setIdentityM(gunRootMatrix, 0)
        Matrix.translateM(
            gunRootMatrix, 0,
            0.24f + bobX,
            -0.21f + bobY + reloadDrop,
            -0.54f + recoil * 0.09f
        )
        Matrix.rotateM(gunRootMatrix, 0, -7f, 0f, 1f, 0f)
        Matrix.rotateM(gunRootMatrix, 0, recoil * 11f + reloadPitch, 1f, 0f, 0f)

        val len = weapon.barrelLengthScale
        val wid = weapon.barrelWidthScale
        val pr = if (skin.overrideEnergyColor) skin.r else weapon.primaryR
        val pg = if (skin.overrideEnergyColor) skin.g else weapon.primaryG
        val pb = if (skin.overrideEnergyColor) skin.b else weapon.primaryB
        val cr = skin.chassisR
        val cg = skin.chassisG
        val cb = skin.chassisB
        val pulse = 0.72f + 0.28f * sin(animTime * (4f + evoLevel * 2.5f))

        drawGunCube(projMatrix, 0f, 0f, 0.02f, 0.085f * wid, 0.095f, 0.32f, cr, cg, cb, 0.96f)
        drawGunCube(projMatrix, 0f, -0.075f, 0.11f, 0.055f, 0.11f, 0.08f, cr * 0.8f, cg * 0.8f, cb * 0.8f, 0.96f)
        drawGunCube(projMatrix, 0f, 0.042f, -0.18f * len, 0.046f * wid, 0.028f, 0.36f * len, cr + 0.06f, cg + 0.06f, cb + 0.08f, 0.95f)
        drawGunCube(projMatrix, 0f, -0.032f, -0.16f * len, 0.046f * wid, 0.026f, 0.32f * len, cr + 0.04f, cg + 0.04f, cb + 0.06f, 0.95f)
        drawGunCube(projMatrix, 0f, 0.005f, -0.17f * len, 0.024f * wid, 0.022f, 0.34f * len, pr * pulse, pg * pulse, pb * pulse, 0.96f)
        drawGunCube(projMatrix, -0.052f * wid, 0.015f, -0.04f, 0.014f, 0.045f, 0.20f, pr, pg, pb, 0.88f)
        drawGunCube(projMatrix, 0.052f * wid, 0.015f, -0.04f, 0.014f, 0.045f, 0.20f, pr, pg, pb, 0.88f)
        drawGunCube(projMatrix, 0f, 0.078f, 0.01f, 0.048f, 0.036f, 0.07f, cr, cg, cb, 0.78f)
        drawGunCube(projMatrix, 0f, 0.078f, 0.01f, 0.030f, 0.018f, 0.012f, pr, pg, pb, 0.55f)

        Matrix.setIdentityM(partMatrix, 0)
        Matrix.translateM(partMatrix, 0, 0f, 0.012f, -0.04f)
        Matrix.rotateM(partMatrix, 0, spinAngle * (1.2f + evoLevel * 0.6f), 0f, 0f, 1f)
        Matrix.rotateM(partMatrix, 0, 45f, 1f, 1f, 0f)
        Matrix.scaleM(partMatrix, 0, 0.034f, 0.034f, 0.034f)
        Matrix.multiplyMM(modelMatrix, 0, gunRootMatrix, 0, partMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
        GLES20.glUniform4f(colorUniform, pr, pg, pb, 0.95f)
        octaBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)

        for (i in 0 until evoLevel) {
            Matrix.setIdentityM(partMatrix, 0)
            Matrix.translateM(partMatrix, 0, 0f, 0.008f, -0.10f - i * 0.10f * len)
            Matrix.rotateM(partMatrix, 0, 90f, 1f, 0f, 0f)
            Matrix.rotateM(partMatrix, 0, spinAngle * (if (i % 2 == 0) 2f else -2.5f), 0f, 1f, 0f)
            val rScale = 0.045f + i * 0.008f
            Matrix.scaleM(partMatrix, 0, rScale, rScale, rScale)
            Matrix.multiplyMM(modelMatrix, 0, gunRootMatrix, 0, partMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glLineWidth(3.5f + evoLevel)
            GLES20.glUniform4f(colorUniform, pr, pg, pb, 0.90f)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        if (muzzleFlashTimer > 0f) {
            Matrix.setIdentityM(partMatrix, 0)
            Matrix.translateM(partMatrix, 0, 0f, 0.01f, -0.37f * len)
            Matrix.rotateM(partMatrix, 0, spinAngle * 7f, 0f, 0f, 1f)
            val fScale = 0.085f * wid
            Matrix.scaleM(partMatrix, 0, fScale, fScale, fScale * 1.4f)
            Matrix.multiplyMM(modelMatrix, 0, gunRootMatrix, 0, partMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glUniform4f(colorUniform, 1f, 0.98f, 0.85f, 0.92f)
            octaBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
        }
    }

    private fun drawGunCube(
        projMatrix: FloatArray,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float
    ) {
        Matrix.setIdentityM(partMatrix, 0)
        Matrix.translateM(partMatrix, 0, tx, ty, tz)
        Matrix.scaleM(partMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(modelMatrix, 0, gunRootMatrix, 0, partMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        cubeBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
