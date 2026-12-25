package com.realitywar.ar.render

import android.opengl.GLES20
import android.opengl.Matrix
import com.realitywar.ar.combat.BloodParticle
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
import kotlin.math.sqrt

class Combat3DRenderer {
    private var program = 0
    private var posAttr = 0
    private var normalAttr = 0
    private var mvpUniform = 0
    private var mvUniform = 0
    private var modelUniform = 0
    private var colorUniform = 0
    private var emissiveUniform = 0
    private var useDepthUniform = 0
    private var depthTexUniform = 0
    private var uvBLUniform = 0
    private var uvBRUniform = 0
    private var uvTLUniform = 0
    private var uvTRUniform = 0

    private lateinit var cubePosBuf: FloatBuffer
    private lateinit var cubeNormBuf: FloatBuffer
    private var cubeVertexCount = 0

    private lateinit var octaPosBuf: FloatBuffer
    private lateinit var octaNormBuf: FloatBuffer
    private var octaVertexCount = 0

    private lateinit var ringBuffer: FloatBuffer
    private var ringVertexCount = 0

    private val lineBuffer: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private val modelMatrix = FloatArray(16)
    private val mvMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val rootMatrix = FloatArray(16)
    private val partMatrix = FloatArray(16)
    private var currentViewMatrix = FloatArray(16)

    private var animTime = 0f

    fun createOnGlThread() {
        val vsCode = """
            uniform mat4 u_Mvp;
            uniform mat4 u_Mv;
            uniform mat4 u_Model;
            attribute vec3 a_Pos;
            attribute vec3 a_Normal;
            varying float v_Shade;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                vec4 clip = u_Mvp * vec4(a_Pos, 1.0);
                gl_Position = clip;
                v_Ndc = clip.xy / max(abs(clip.w), 0.0001);
                v_ViewDepth = -(u_Mv * vec4(a_Pos, 1.0)).z;
                vec3 worldN = normalize((u_Model * vec4(a_Normal, 0.0)).xyz + vec3(0.0001));
                vec3 keyLight = normalize(vec3(0.45, 0.85, 0.55));
                vec3 fillLight = normalize(vec3(-0.6, 0.25, -0.5));
                float diff = max(dot(worldN, keyLight), 0.0) * 0.65 + max(dot(worldN, fillLight), 0.0) * 0.30;
                v_Shade = 0.58 + diff * 0.52;
            }
        """.trimIndent()

        val fsCode = """
            precision mediump float;
            uniform vec4 u_Color;
            uniform float u_Emissive;
            uniform float u_UseDepth;
            uniform sampler2D u_DepthTex;
            uniform vec2 u_UvBL;
            uniform vec2 u_UvBR;
            uniform vec2 u_UvTL;
            uniform vec2 u_UvTR;
            varying float v_Shade;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                float shade = mix(v_Shade, 1.12, u_Emissive);
                vec3 finalRgb = clamp(u_Color.rgb * shade, 0.0, 1.0);
                float outAlpha = u_Color.a;
                if (u_UseDepth > 0.5 && v_ViewDepth > 0.35) {
                    vec2 screenUv = clamp(v_Ndc * 0.5 + 0.5, 0.0, 1.0);
                    vec2 bottom = mix(u_UvBL, u_UvBR, screenUv.x);
                    vec2 top = mix(u_UvTL, u_UvTR, screenUv.x);
                    vec2 depthUv = mix(bottom, top, screenUv.y);
                    vec4 dSample = texture2D(u_DepthTex, depthUv);
                    float lowByte = floor(dSample.r * 255.0 + 0.5);
                    float highByte = mod(floor(dSample.a * 255.0 + 0.5), 32.0);
                    float realDepthM = (lowByte + highByte * 256.0) * 0.001;
                    if (realDepthM > 0.25 && realDepthM < 7.0 && v_ViewDepth > realDepthM + 0.22) {
                        outAlpha *= 0.42;
                    }
                }
                gl_FragColor = vec4(finalRgb, outAlpha);
            }
        """.trimIndent()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsCode)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsCode)
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)

        posAttr = GLES20.glGetAttribLocation(program, "a_Pos")
        normalAttr = GLES20.glGetAttribLocation(program, "a_Normal")
        mvpUniform = GLES20.glGetUniformLocation(program, "u_Mvp")
        mvUniform = GLES20.glGetUniformLocation(program, "u_Mv")
        modelUniform = GLES20.glGetUniformLocation(program, "u_Model")
        colorUniform = GLES20.glGetUniformLocation(program, "u_Color")
        emissiveUniform = GLES20.glGetUniformLocation(program, "u_Emissive")
        useDepthUniform = GLES20.glGetUniformLocation(program, "u_UseDepth")
        depthTexUniform = GLES20.glGetUniformLocation(program, "u_DepthTex")
        uvBLUniform = GLES20.glGetUniformLocation(program, "u_UvBL")
        uvBRUniform = GLES20.glGetUniformLocation(program, "u_UvBR")
        uvTLUniform = GLES20.glGetUniformLocation(program, "u_UvTL")
        uvTRUniform = GLES20.glGetUniformLocation(program, "u_UvTR")

        buildUnitCubeWithNormals()
        buildOctahedronWithNormals()
        buildOrbitRing()
    }

    private fun buildUnitCubeWithNormals() {
        val s = 0.5f
        val verts = floatArrayOf(
            -s,-s, s,  s,-s, s,  s, s, s,  -s,-s, s,  s, s, s, -s, s, s,
             s,-s,-s, -s,-s,-s, -s, s,-s,   s,-s,-s, -s, s,-s,  s, s,-s,
            -s,-s,-s, -s,-s, s, -s, s, s,  -s,-s,-s, -s, s, s, -s, s,-s,
             s,-s, s,  s,-s,-s,  s, s,-s,   s,-s, s,  s, s,-s,  s, s, s,
            -s, s, s,  s, s, s,  s, s,-s,  -s, s, s,  s, s,-s, -s, s,-s,
            -s,-s,-s,  s,-s,-s,  s,-s, s,  -s,-s,-s,  s,-s, s, -s,-s, s
        )
        val norms = floatArrayOf(
             0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,
             0f, 0f,-1f,  0f, 0f,-1f,  0f, 0f,-1f,  0f, 0f,-1f,  0f, 0f,-1f,  0f, 0f,-1f,
            -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f,
             1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,
             0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,
             0f,-1f, 0f,  0f,-1f, 0f,  0f,-1f, 0f,  0f,-1f, 0f,  0f,-1f, 0f,  0f,-1f, 0f
        )
        cubeVertexCount = verts.size / 3
        cubePosBuf = toFloatBuffer(verts)
        cubeNormBuf = toFloatBuffer(norms)
    }

    private fun buildOctahedronWithNormals() {
        val top = floatArrayOf(0f, 1f, 0f)
        val bot = floatArrayOf(0f, -1f, 0f)
        val p0 = floatArrayOf(1f, 0f, 0f)
        val p1 = floatArrayOf(0f, 0f, 1f)
        val p2 = floatArrayOf(-1f, 0f, 0f)
        val p3 = floatArrayOf(0f, 0f, -1f)

        val tris = arrayOf(
            arrayOf(top, p0, p1), arrayOf(top, p1, p2), arrayOf(top, p2, p3), arrayOf(top, p3, p0),
            arrayOf(bot, p1, p0), arrayOf(bot, p2, p1), arrayOf(bot, p3, p2), arrayOf(bot, p0, p3)
        )
        val verts = FloatArray(tris.size * 9)
        val norms = FloatArray(tris.size * 9)
        var vi = 0
        for (tri in tris) {
            val a = tri[0]; val b = tri[1]; val c = tri[2]
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-5f)
            nx /= len; ny /= len; nz /= len
            for (pt in tri) {
                verts[vi] = pt[0]; verts[vi + 1] = pt[1]; verts[vi + 2] = pt[2]
                norms[vi] = nx; norms[vi + 1] = ny; norms[vi + 2] = nz
                vi += 3
            }
        }
        octaVertexCount = verts.size / 3
        octaPosBuf = toFloatBuffer(verts)
        octaNormBuf = toFloatBuffer(norms)
    }

    private fun buildOrbitRing() {
        val segments = 28
        val verts = FloatArray(segments * 3)
        for (i in 0 until segments) {
            val a = (i.toFloat() / segments) * 2.0f * Math.PI.toFloat()
            verts[i * 3] = cos(a) * 1.35f
            verts[i * 3 + 1] = 0f
            verts[i * 3 + 2] = sin(a) * 1.35f
        }
        ringVertexCount = segments
        ringBuffer = toFloatBuffer(verts)
    }

    private fun toFloatBuffer(arr: FloatArray): FloatBuffer {
        return ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(arr)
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
        skin: WeaponSkin = SkinRepository.getActive(),
        bloodParticles: List<BloodParticle> = emptyList(),
        calibrationPointB: Vec3? = null
    ) {
        animTime += dt
        val spinAngle = (animTime * 115f) % 360f
        currentViewMatrix = viewMatrix
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glEnableVertexAttribArray(posAttr)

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

        // 0. 2-Point AR Calibration Beacons (Point A = Emerald, Point B = Gold + Axis Line)
        if (sharedOriginBeacon != null) {
            drawCalibrationBeacon(sharedOriginBeacon, spinAngle, 0.0f, 1.0f, 0.62f)
            if (calibrationPointB != null) {
                drawCalibrationBeacon(calibrationPointB, -spinAngle, 1.0f, 0.84f, 0.12f)
                drawWorldLine(sharedOriginBeacon, calibrationPointB, 0.0f, 0.95f, 1.0f, 0.85f, 6f)
            }
        }

        // 1. World Combatants (Robots, Practice Bullseyes, Rotating/Running Cyber-Trooper Avatars)
        for (u in units) {
            if (!u.isAlive) continue
            when (u.archetype) {
                EnemyArchetype.SQUAD_AVATAR -> drawCyberTrooperAvatar(u, spinAngle)
                EnemyArchetype.PRACTICE_TARGET -> drawPracticeBullseye(u, spinAngle)
                else -> drawArmoredCombatRobot(u, spinAngle)
            }
        }

        // 2. 3D Crimson Blood Splatter Impact Droplets (High-Contrast Emissive)
        for (bp in bloodParticles) {
            val alpha = (bp.life / bp.maxLife).coerceIn(0f, 1f)
            drawWorldOcta(
                bp.pos.x, bp.pos.y, bp.pos.z,
                bp.size, bp.size * 1.25f, bp.size,
                spinAngle * 4f,
                bp.r, bp.g, bp.b, alpha * 0.96f,
                emissive = 0.85f
            )
        }

        // 3. Laser Beams
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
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

        // 4. Flying Plasma Bolts
        for (b in bolts) {
            drawWorldOcta(b.pos.x, b.pos.y, b.pos.z, 0.11f, 0.11f, 0.11f, spinAngle * 3f, b.r, b.g, b.b, 1.0f, 1.0f)
        }

        // 5. Shockwave Explosions
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        for (e in explosions) {
            val progress = 1f - (e.life / e.maxLife).coerceIn(0f, 1f)
            val scale = if (e.isKill) 0.22f + progress * 1.2f else 0.10f + progress * 0.38f
            val alpha = (1f - progress).coerceIn(0f, 1f)

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, e.pos.x, e.pos.y, e.pos.z)
            Matrix.rotateM(modelMatrix, 0, progress * 240f, 1f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, scale, scale, scale)
            uploadWorldMatrices()
            GLES20.glLineWidth(7f)
            GLES20.glUniform4f(colorUniform, e.r, e.g, e.b, alpha)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        // 6. First-Person 3D Evo Laser Rifle Viewmodel
        GLES20.glUniform1f(useDepthUniform, 0.0f)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        drawFirstPersonEvoWeapon(projMatrix, weapon, skin, evoLevel, recoil, muzzleFlashTimer, isReloading, spinAngle)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        disableNormals()
        GLES20.glDisableVertexAttribArray(posAttr)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun disableNormals() {
        if (normalAttr >= 0) {
            GLES20.glDisableVertexAttribArray(normalAttr)
            GLES20.glVertexAttrib3f(normalAttr, 0f, 1f, 0f)
        }
    }

    private fun uploadWorldMatrices() {
        Matrix.multiplyMM(mvMatrix, 0, currentViewMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, mvMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
    }

    private fun drawWorldLine(a: Vec3, b: Vec3, r: Float, g: Float, bl: Float, alpha: Float, width: Float) {
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, vpMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, currentViewMatrix, 0)
        GLES20.glLineWidth(width)
        GLES20.glUniform4f(colorUniform, r, g, bl, alpha)
        lineBuffer.position(0)
        lineBuffer.put(floatArrayOf(a.x, a.y, a.z, b.x, b.y, b.z))
        lineBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, lineBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
    }

    private fun drawArmoredCombatRobot(u: CombatUnit, spinAngle: Float) {
        val (nr, ng, nb) = when (u.archetype) {
            EnemyArchetype.BOSS_DREADNOUGHT -> Triple(1.0f, 0.14f, 0.25f)
            EnemyArchetype.PHANTOM_DODGER -> Triple(0.85f, 0.22f, 1.0f)
            EnemyArchetype.STRIKER -> Triple(1.0f, 0.48f, 0.05f)
            else -> Triple(0.0f, 1.0f, 0.58f)
        }

        val hit = u.hitFlash > 0.1f
        val s = u.radius * 1.45f
        val armorR = if (hit) 1f else if (u.archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.34f else 0.72f
        val armorG = if (hit) 0.2f else if (u.archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.16f else 0.78f
        val armorB = if (hit) 0.2f else if (u.archetype == EnemyArchetype.BOSS_DREADNOUGHT) 0.22f else 0.86f
        val yaw = u.facingYawDeg

        drawWorldBox(u.pos.x, u.pos.y, u.pos.z, s * 0.95f, s * 0.95f, s * 0.72f, yaw, armorR, armorG, armorB, 1.0f, 0.0f)
        drawWorldBox(u.pos.x, u.pos.y + s * 0.68f, u.pos.z, s * 0.62f, s * 0.42f, s * 0.58f, yaw, armorR * 0.85f, armorG * 0.85f, armorB * 0.92f, 1.0f, 0.0f)
        drawWorldBox(u.pos.x, u.pos.y + s * 0.70f, u.pos.z, s * 0.68f, s * 0.15f, s * 0.64f, yaw, nr, ng, nb, 1.0f, 1.0f)
        drawWorldBox(u.pos.x, u.pos.y + s * 0.08f, u.pos.z, s * 2.15f, s * 0.24f, s * 0.34f, yaw, armorR * 0.75f, armorG * 0.78f, armorB * 0.85f, 1.0f, 0.0f)
        drawWorldBox(u.pos.x, u.pos.y + s * 0.08f, u.pos.z, s * 2.30f, s * 0.12f, s * 0.16f, yaw, nr, ng, nb, 1.0f, 1.0f)
        drawWorldBox(u.pos.x, u.pos.y - s * 0.66f, u.pos.z, s * 0.44f, s * 0.34f, s * 0.44f, yaw, nr, ng, nb, 0.95f, 1.0f)
        drawWorldOcta(u.pos.x, u.pos.y, u.pos.z, s * 0.58f, s * 0.58f, s * 0.58f, -spinAngle * 2f, nr, ng, nb, 0.98f, 1.0f)

        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, -spinAngle * 1.4f, 0.25f, 1f, 0.15f)
        Matrix.scaleM(modelMatrix, 0, s * 0.98f, s * 0.98f, s * 0.98f)
        uploadWorldMatrices()
        GLES20.glLineWidth(6.5f)
        val hpRatio = (u.hp.toFloat() / u.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        GLES20.glUniform4f(colorUniform, 1f - hpRatio, hpRatio, 0.3f, 1.0f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)

        if (u.archetype == EnemyArchetype.BOSS_DREADNOUGHT) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
            Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, spinAngle * 1.8f, 0f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, s * 1.22f, s * 1.22f, s * 1.22f)
            uploadWorldMatrices()
            GLES20.glLineWidth(7.5f)
            GLES20.glUniform4f(colorUniform, 1f, 0.84f, 0.1f, 1.0f)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }
    }

    /**
     * Full 3D Articulated Cyber-Trooper Avatar:
     * Rotates dynamically to match the real friend's camera aim direction (u.facingYawDeg),
     * animates running legs & arms from u.walkCycle, holds a glowing 3D laser rifle pointing forward (+Z),
     * and shows a Spawn Protection halo after respawning.
     */
    private fun drawCyberTrooperAvatar(u: CombatUnit, spinAngle: Float) {
        val (tr, tg, tb) = when {
            u.isAlly || u.team == TeamSide.BLUE -> Triple(0.08f, 0.72f, 1.0f)
            u.team == TeamSide.RED -> Triple(1.0f, 0.16f, 0.30f)
            else -> Triple(1.0f, 0.78f, 0.08f)
        }
        val hit = u.hitFlash > 0.1f
        val bodyR = if (hit) 1.0f else 0.74f
        val bodyG = if (hit) 0.18f else 0.80f
        val bodyB = if (hit) 0.22f else 0.88f

        Matrix.setIdentityM(rootMatrix, 0)
        Matrix.translateM(rootMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
        Matrix.rotateM(rootMatrix, 0, u.facingYawDeg, 0f, 1f, 0f)

        val legSwing = sin(u.walkCycle) * 28f

        // 1. Armored Exo-Suit Torso + Glowing Team Chest Core
        drawAvatarPart(0f, -0.06f, 0f, 0f, 0.42f, 0.54f, 0.26f, bodyR, bodyG, bodyB, 1.0f, 0.0f)
        drawAvatarPart(0f, -0.02f, 0.04f, 0f, 0.45f, 0.20f, 0.24f, tr, tg, tb, 1.0f, 1.0f)
        // 2. Cyber Helmet + Forward-Facing Glowing Visor (+Z)
        drawAvatarPart(0f, 0.36f, 0f, 0f, 0.28f, 0.28f, 0.28f, bodyR, bodyG, bodyB, 1.0f, 0.0f)
        drawAvatarPart(0f, 0.38f, 0.11f, 0f, 0.26f, 0.10f, 0.12f, tr, tg, tb, 1.0f, 1.0f)
        // 3. Shoulder Armor Pauldrons
        drawAvatarPart(0f, 0.15f, 0f, 0f, 0.66f, 0.14f, 0.28f, tr, tg, tb, 1.0f, 0.35f)
        // 4. Left & Right Animated Running Legs
        drawAvatarPart(-0.13f, -0.54f, 0f, legSwing, 0.16f, 0.46f, 0.18f, bodyR * 0.72f, bodyG * 0.75f, bodyB * 0.82f, 1.0f, 0.0f)
        drawAvatarPart(0.13f, -0.54f, 0f, -legSwing, 0.16f, 0.46f, 0.18f, bodyR * 0.72f, bodyG * 0.75f, bodyB * 0.82f, 1.0f, 0.0f)
        // 5. Left Arm + Right Weapon Arm
        drawAvatarPart(-0.29f, -0.04f, 0.06f, -legSwing * 0.5f, 0.13f, 0.40f, 0.14f, bodyR * 0.82f, bodyG * 0.82f, bodyB * 0.88f, 1.0f, 0.0f)
        drawAvatarPart(0.28f, 0.02f, 0.18f, 0f, 0.13f, 0.14f, 0.34f, bodyR * 0.85f, bodyG * 0.85f, bodyB * 0.90f, 1.0f, 0.0f)
        // 6. Held 3D Laser Rifle pointing forward (+Z)
        drawAvatarPart(0.28f, 0.04f, 0.42f, 0f, 0.08f, 0.10f, 0.48f, 0.14f, 0.18f, 0.25f, 1.0f, 0.0f)
        drawAvatarPart(0.28f, 0.06f, 0.46f, 0f, 0.04f, 0.04f, 0.46f, tr, tg, tb, 1.0f, 1.0f)

        // 7. Overhead Health Ring (and Spawn Protection Shield Ring if active)
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y + 0.64f, u.pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 0.28f, 0.28f, 0.28f)
        uploadWorldMatrices()
        GLES20.glLineWidth(6.5f)
        val hpRatio = (u.hp.toFloat() / u.maxHp.coerceAtLeast(1)).coerceIn(0f, 1f)
        GLES20.glUniform4f(colorUniform, 1f - hpRatio, hpRatio, 0.3f, 1.0f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)

        if (u.spawnProtected) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
            Matrix.rotateM(modelMatrix, 0, spinAngle * 2f, 0.2f, 1f, 0.2f)
            Matrix.scaleM(modelMatrix, 0, 0.56f, 0.56f, 0.56f)
            uploadWorldMatrices()
            GLES20.glLineWidth(6f)
            GLES20.glUniform4f(colorUniform, 0.0f, 1.0f, 1.0f, 0.85f)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }
    }

    private fun drawAvatarPart(
        tx: Float, ty: Float, tz: Float,
        pitchDeg: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float,
        emissive: Float
    ) {
        Matrix.setIdentityM(partMatrix, 0)
        Matrix.translateM(partMatrix, 0, tx, ty, tz)
        if (pitchDeg != 0f) Matrix.rotateM(partMatrix, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.scaleM(partMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
        uploadWorldMatrices()
        GLES20.glUniform1f(emissiveUniform, emissive)
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        cubePosBuf.position(0)
        cubeNormBuf.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubePosBuf)
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr)
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, cubeNormBuf)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun drawPracticeBullseye(u: CombatUnit, spinAngle: Float) {
        val s = u.radius * 1.35f
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        for (i in 0..1) {
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, u.pos.x, u.pos.y, u.pos.z)
            Matrix.rotateM(modelMatrix, 0, 90f, 1f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, if (i == 0) spinAngle else -spinAngle * 1.4f, 0f, 1f, 0f)
            val sc = s * (if (i == 0) 0.95f else 0.56f)
            Matrix.scaleM(modelMatrix, 0, sc, sc, sc)
            uploadWorldMatrices()
            GLES20.glLineWidth(7.5f)
            if (u.hitFlash > 0.1f) {
                GLES20.glUniform4f(colorUniform, 1f, 1f, 1f, 1f)
            } else if (i == 0) {
                GLES20.glUniform4f(colorUniform, 0.0f, 1.0f, 0.58f, 1.0f)
            } else {
                GLES20.glUniform4f(colorUniform, 1.0f, 0.20f, 0.40f, 1.0f)
            }
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }
        drawWorldOcta(u.pos.x, u.pos.y, u.pos.z, s * 0.42f, s * 0.42f, s * 0.42f, spinAngle, 1f, 0.85f, 0.12f, 1.0f, 1.0f)
    }

    private fun drawCalibrationBeacon(pos: Vec3, spinAngle: Float, r: Float, g: Float, b: Float) {
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, pos.x, pos.y, pos.z)
        Matrix.rotateM(modelMatrix, 0, spinAngle * 0.8f, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, 0.28f, 0.28f, 0.28f)
        uploadWorldMatrices()
        GLES20.glLineWidth(6.5f)
        GLES20.glUniform4f(colorUniform, r, g, b, 0.96f)
        ringBuffer.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
        GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)

        drawWorldLine(pos, Vec3(pos.x, pos.y + 1.05f, pos.z), r, g, b, 0.82f, 5.5f)
    }

    private fun drawWorldBox(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        yawDeg: Float,
        r: Float, g: Float, b: Float, a: Float,
        emissive: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        if (yawDeg != 0f) Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        uploadWorldMatrices()
        GLES20.glUniform1f(emissiveUniform, emissive)
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        cubePosBuf.position(0)
        cubeNormBuf.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubePosBuf)
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr)
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, cubeNormBuf)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun drawWorldOcta(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        yawDeg: Float,
        r: Float, g: Float, b: Float, a: Float,
        emissive: Float
    ) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, y, z)
        Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        uploadWorldMatrices()
        GLES20.glUniform1f(emissiveUniform, emissive)
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        octaPosBuf.position(0)
        octaNormBuf.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaPosBuf)
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr)
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, octaNormBuf)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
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

        Matrix.setIdentityM(rootMatrix, 0)
        Matrix.translateM(rootMatrix, 0, 0.24f + bobX, -0.21f + bobY + reloadDrop, -0.54f + recoil * 0.09f)
        Matrix.rotateM(rootMatrix, 0, -7f, 0f, 1f, 0f)
        Matrix.rotateM(rootMatrix, 0, recoil * 11f + reloadPitch, 1f, 0f, 0f)

        val len = weapon.barrelLengthScale
        val wid = weapon.barrelWidthScale
        val pr = if (skin.overrideEnergyColor) skin.r else weapon.primaryR
        val pg = if (skin.overrideEnergyColor) skin.g else weapon.primaryG
        val pb = if (skin.overrideEnergyColor) skin.b else weapon.primaryB
        val cr = (skin.chassisR + 0.14f).coerceAtMost(0.45f)
        val cg = (skin.chassisG + 0.16f).coerceAtMost(0.48f)
        val cb = (skin.chassisB + 0.20f).coerceAtMost(0.55f)
        val pulse = 0.78f + 0.22f * sin(animTime * (4.5f + evoLevel * 2.5f))

        drawGunCube(projMatrix, 0f, 0f, 0.02f, 0.088f * wid, 0.098f, 0.33f, cr, cg, cb, 1.0f, 0.0f)
        drawGunCube(projMatrix, 0f, -0.075f, 0.11f, 0.056f, 0.11f, 0.08f, cr * 0.75f, cg * 0.75f, cb * 0.80f, 1.0f, 0.0f)
        drawGunCube(projMatrix, 0f, 0.044f, -0.18f * len, 0.048f * wid, 0.028f, 0.38f * len, cr + 0.14f, cg + 0.15f, cb + 0.18f, 1.0f, 0.0f)
        drawGunCube(projMatrix, 0f, -0.032f, -0.16f * len, 0.048f * wid, 0.026f, 0.34f * len, cr + 0.10f, cg + 0.12f, cb + 0.15f, 1.0f, 0.0f)
        drawGunCube(projMatrix, 0f, 0.006f, -0.17f * len, 0.026f * wid, 0.022f, 0.36f * len, pr * pulse, pg * pulse, pb * pulse, 1.0f, 1.0f)
        drawGunCube(projMatrix, -0.054f * wid, 0.015f, -0.04f, 0.014f, 0.045f, 0.21f, pr, pg, pb, 0.95f, 1.0f)
        drawGunCube(projMatrix, 0.054f * wid, 0.015f, -0.04f, 0.014f, 0.045f, 0.21f, pr, pg, pb, 0.95f, 1.0f)
        drawGunCube(projMatrix, 0f, 0.078f, 0.01f, 0.050f, 0.036f, 0.07f, cr, cg, cb, 0.92f, 0.0f)
        drawGunCube(projMatrix, 0f, 0.078f, 0.01f, 0.032f, 0.018f, 0.012f, pr, pg, pb, 0.75f, 1.0f)

        Matrix.setIdentityM(partMatrix, 0)
        Matrix.translateM(partMatrix, 0, 0f, 0.012f, -0.04f)
        Matrix.rotateM(partMatrix, 0, spinAngle * (1.2f + evoLevel * 0.6f), 0f, 0f, 1f)
        Matrix.rotateM(partMatrix, 0, 45f, 1f, 1f, 0f)
        Matrix.scaleM(partMatrix, 0, 0.036f, 0.036f, 0.036f)
        Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        GLES20.glUniform4f(colorUniform, pr, pg, pb, 1.0f)
        octaPosBuf.position(0)
        octaNormBuf.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaPosBuf)
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr)
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, octaNormBuf)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)

        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        for (i in 0 until evoLevel) {
            Matrix.setIdentityM(partMatrix, 0)
            Matrix.translateM(partMatrix, 0, 0f, 0.008f, -0.10f - i * 0.10f * len)
            Matrix.rotateM(partMatrix, 0, 90f, 1f, 0f, 0f)
            Matrix.rotateM(partMatrix, 0, spinAngle * (if (i % 2 == 0) 2f else -2.5f), 0f, 1f, 0f)
            val rScale = 0.048f + i * 0.009f
            Matrix.scaleM(partMatrix, 0, rScale, rScale, rScale)
            Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glLineWidth(4.0f + evoLevel)
            GLES20.glUniform4f(colorUniform, pr, pg, pb, 0.95f)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        if (muzzleFlashTimer > 0f) {
            Matrix.setIdentityM(partMatrix, 0)
            Matrix.translateM(partMatrix, 0, 0f, 0.01f, -0.38f * len)
            Matrix.rotateM(partMatrix, 0, spinAngle * 7f, 0f, 0f, 1f)
            val fScale = 0.092f * wid
            Matrix.scaleM(partMatrix, 0, fScale, fScale, fScale * 1.45f)
            Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(emissiveUniform, 1.0f)
            GLES20.glUniform4f(colorUniform, 1f, 0.98f, 0.85f, 0.96f)
            octaPosBuf.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaPosBuf)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
        }
    }

    private fun drawGunCube(
        projMatrix: FloatArray,
        tx: Float, ty: Float, tz: Float,
        sx: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, a: Float,
        emissive: Float
    ) {
        Matrix.setIdentityM(partMatrix, 0)
        Matrix.translateM(partMatrix, 0, tx, ty, tz)
        Matrix.scaleM(partMatrix, 0, sx, sy, sz)
        Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
        Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
        GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
        GLES20.glUniform1f(emissiveUniform, emissive)
        GLES20.glUniform4f(colorUniform, r, g, b, a)
        cubePosBuf.position(0)
        cubeNormBuf.position(0)
        GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, cubePosBuf)
        if (normalAttr >= 0) {
            GLES20.glEnableVertexAttribArray(normalAttr)
            GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, cubeNormBuf)
        }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, cubeVertexCount)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
