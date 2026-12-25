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
        // Upgraded Gunmetal Specular + Rim-Lit 3D Shader
        val vsCode = """
            uniform mat4 u_Mvp;
            uniform mat4 u_Mv;
            uniform mat4 u_Model;
            attribute vec3 a_Pos;
            attribute vec3 a_Normal;
            varying float v_Shade;
            varying float v_Spec;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                vec4 clip = u_Mvp * vec4(a_Pos, 1.0);
                gl_Position = clip;
                v_Ndc = clip.xy / max(abs(clip.w), 0.0001);
                vec4 mvPos = u_Mv * vec4(a_Pos, 1.0);
                v_ViewDepth = -mvPos.z;
                vec3 n = normalize((u_Mv * vec4(a_Normal, 0.0)).xyz + vec3(0.0001));
                vec3 keyL = normalize(vec3(0.45, 0.80, 0.65));
                vec3 fillL = normalize(vec3(-0.65, 0.30, 0.35));
                vec3 viewDir = normalize(-mvPos.xyz + vec3(0.0001));
                vec3 halfV = normalize(keyL + viewDir);
                float diff = max(dot(n, keyL), 0.0) * 0.62 + max(dot(n, fillL), 0.0) * 0.28;
                v_Spec = pow(max(dot(n, halfV), 0.0), 18.0) * 0.36;
                v_Shade = 0.44 + diff * 0.62;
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
            varying float v_Spec;
            varying vec2 v_Ndc;
            varying float v_ViewDepth;
            void main() {
                vec3 litRgb = u_Color.rgb * v_Shade + vec3(v_Spec);
                vec3 finalRgb = clamp(mix(litRgb, u_Color.rgb * 1.15, u_Emissive), 0.0, 1.0);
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
        calibrationPointB: Vec3? = null,
        adsFactor: Float = 0f,
        swayX: Float = 0f,
        swayY: Float = 0f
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

        // 1. Solo Robots & Practice Bullseyes
        for (u in units) {
            if (!u.isAlive) continue
            when (u.archetype) {
                EnemyArchetype.PRACTICE_TARGET -> drawPracticeBullseye(u, spinAngle)
                else -> drawArmoredCombatRobot(u, spinAngle)
            }
        }

        // 2. World Laser Beams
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

        // 3. Enemy Plasma Bolts
        for (b in bolts) {
            drawWorldOcta(b.pos.x, b.pos.y, b.pos.z, 0.10f, 0.10f, 0.10f, spinAngle * 3f, b.r, b.g, b.b, 1.0f, 1.0f)
        }

        // 4. Shockwave Explosions
        disableNormals()
        GLES20.glUniform1f(emissiveUniform, 1.0f)
        for (e in explosions) {
            val progress = 1f - (e.life / e.maxLife).coerceIn(0f, 1f)
            val scale = if (e.isKill) 0.20f + progress * 1.10f else 0.08f + progress * 0.30f
            val alpha = (1f - progress).coerceIn(0f, 1f)
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, e.pos.x, e.pos.y, e.pos.z)
            Matrix.rotateM(modelMatrix, 0, progress * 240f, 1f, 1f, 0f)
            Matrix.scaleM(modelMatrix, 0, scale, scale, scale)
            uploadWorldMatrices()
            GLES20.glLineWidth(6.5f)
            GLES20.glUniform4f(colorUniform, e.r, e.g, e.b, alpha)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }

        // 5. LIGHT WARS AR STYLE 3D TACTICAL EVO WEAPON + TRUE 3D HOLO OPTIC ADS!
        // Always rendered — smoothly moves from Hip-Fire (right) to Center-Screen Holo Sight ADS!
        GLES20.glUniform1f(useDepthUniform, 0.0f)
        GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT)
        drawTacticalLightWarsWeapon(
            projMatrix, weapon, skin, evoLevel, recoil, muzzleFlashTimer,
            isReloading, spinAngle, adsFactor, swayX, swayY
        )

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

    /**
     * High-Detail 3D Tactical Rifle inspired by Light Wars AR / BGMI / Counter-Strike:
     * - Hip-Fire (adsFactor=0): Realistic tactical position with gloved hands & live 3D green/neon laser sight beam!
     * - ADS (adsFactor=1): Smoothly aligns the 3D Holographic Reflex Optic Window directly onto (0,0) center screen!
     */
    private fun drawTacticalLightWarsWeapon(
        projMatrix: FloatArray,
        weapon: WeaponSpec,
        skin: WeaponSkin,
        evoLevel: Int,
        recoil: Float,
        muzzleFlashTimer: Float,
        isReloading: Boolean,
        spinAngle: Float,
        adsFactor: Float,
        swayX: Float,
        swayY: Float
    ) {
        val hipWeight = 1f - adsFactor
        val bobX = sin(animTime * 2.0f) * 0.0045f * (0.25f + hipWeight * 0.75f) + swayX.coerceIn(-0.028f, 0.028f) * (0.35f + hipWeight * 0.65f)
        val bobY = cos(animTime * 4.0f) * 0.0038f * (0.25f + hipWeight * 0.75f) + swayY.coerceIn(-0.028f, 0.028f) * (0.35f + hipWeight * 0.65f)
        val reloadPitch = if (isReloading) -36f else 0f
        val reloadRoll = if (isReloading) 18f else 0f
        val reloadDrop = if (isReloading) -0.09f else 0f

        // Optic window sits at local y = +0.088f. At adsFactor=1.0, gunY = -0.088f puts sight EXACTLY at (0,0) center!
        val gunX = (0.195f * hipWeight) + bobX
        val gunY = (-0.185f * hipWeight + (-0.088f) * adsFactor) + bobY + reloadDrop
        val gunZ = (-0.44f * hipWeight + (-0.28f) * adsFactor) + recoil * (0.055f * (0.5f + hipWeight * 0.5f))

        Matrix.setIdentityM(rootMatrix, 0)
        Matrix.translateM(rootMatrix, 0, gunX, gunY, gunZ)
        Matrix.rotateM(rootMatrix, 0, -5.5f * hipWeight, 0f, 1f, 0f)
        Matrix.rotateM(rootMatrix, 0, recoil * (7.5f - adsFactor * 3.5f) + reloadPitch, 1f, 0f, 0f)
        if (reloadRoll != 0f) Matrix.rotateM(rootMatrix, 0, reloadRoll, 0f, 0f, 1f)

        val len = weapon.barrelLengthScale
        val wid = weapon.barrelWidthScale

        // Neon Energy Accent (Skin override or Weapon default)
        val pr = if (skin.overrideEnergyColor) skin.r else weapon.primaryR
        val pg = if (skin.overrideEnergyColor) skin.g else weapon.primaryG
        val pb = if (skin.overrideEnergyColor) skin.b else weapon.primaryB

        // Tactical Gunmetal / Desert-Tan / Obsidian Alloy colors
        val isFactory = skin.id == "default_evo"
        val baseR = if (isFactory) 0.24f else (skin.chassisR + 0.16f).coerceAtMost(0.48f)
        val baseG = if (isFactory) 0.26f else (skin.chassisG + 0.16f).coerceAtMost(0.48f)
        val baseB = if (isFactory) 0.30f else (skin.chassisB + 0.18f).coerceAtMost(0.52f)
        val darkR = baseR * 0.52f; val darkG = baseG * 0.52f; val darkB = baseB * 0.55f
        val accentMetalR = baseR + 0.12f; val accentMetalG = baseG + 0.12f; val accentMetalB = baseB + 0.14f
        val pulse = 0.80f + 0.20f * sin(animTime * (5f + evoLevel * 2f))

        // 1. Upper & Lower Tactical Receiver
        drawGunPart(projMatrix, 0f, 0.008f, -0.02f, 0.064f * wid, 0.068f, 0.28f, baseR, baseG, baseB, 1.0f, 0.0f)
        drawGunPart(projMatrix, 0f, -0.028f, 0.01f, 0.056f * wid, 0.040f, 0.20f, darkR, darkG, darkB, 1.0f, 0.0f)

        // 2. Top Picatinny Rail Spine (Notched Tactical Look)
        drawGunPart(projMatrix, 0f, 0.046f, -0.07f * len, 0.036f, 0.012f, 0.34f * len, darkR, darkG, darkB, 1.0f, 0.0f)

        // 3. Tactical Handguard Shroud + Cooling Vents
        drawGunPart(projMatrix, 0f, 0.008f, -0.22f * len, 0.058f * wid, 0.062f, 0.24f * len, accentMetalR, accentMetalG, accentMetalB, 1.0f, 0.0f)
        drawGunPart(projMatrix, -0.032f * wid, 0.008f, -0.22f * len, 0.010f, 0.020f, 0.20f * len, pr * pulse, pg * pulse, pb * pulse, 0.96f, 1.0f)
        drawGunPart(projMatrix, 0.032f * wid, 0.008f, -0.22f * len, 0.010f, 0.020f, 0.20f * len, pr * pulse, pg * pulse, pb * pulse, 0.96f, 1.0f)

        // 4. Heavy Barrel + Muzzle Brake / Suppressor Tip
        drawGunPart(projMatrix, 0f, 0.012f, -0.37f * len, 0.028f * wid, 0.028f, 0.16f * len, darkR, darkG, darkB, 1.0f, 0.0f)
        drawGunPart(projMatrix, 0f, 0.012f, -0.45f * len, 0.038f * wid, 0.038f, 0.055f, baseR, baseG, baseB, 1.0f, 0.0f)
        // Glowing barrel muzzle ring
        drawGunPart(projMatrix, 0f, 0.012f, -0.478f * len, 0.030f * wid, 0.030f, 0.010f, pr, pg, pb, 0.95f, 1.0f)

        // 5. Rear Buttstock, Pistol Grip & Curved Magazine
        drawGunPart(projMatrix, 0f, -0.010f, 0.18f, 0.052f, 0.075f, 0.14f, darkR, darkG, darkB, 1.0f, 0.0f)
        drawGunPart(projMatrix, 0f, -0.088f, 0.06f, 0.044f, 0.11f, 0.062f, darkR * 0.85f, darkG * 0.85f, darkB * 0.9f, 1.0f, 0.0f)
        drawGunPart(projMatrix, 0f, -0.105f, -0.08f, 0.036f, 0.13f, 0.064f, darkR, darkG, darkB, 1.0f, 0.0f)
        // Glowing magazine ammo strip
        drawGunPart(projMatrix, 0.020f, -0.105f, -0.08f, 0.008f, 0.095f, 0.018f, pr, pg, pb, 0.95f, 1.0f)

        // 6. Side Tactical Laser Module (PEQ Box) + LIVE 3D GREEN/NEON LASER POINTER BEAM!
        drawGunPart(projMatrix, -0.040f * wid, 0.022f, -0.26f * len, 0.026f, 0.024f, 0.075f, darkR, darkG, darkB, 1.0f, 0.0f)
        drawGunPart(projMatrix, -0.040f * wid, 0.022f, -0.30f * len, 0.014f, 0.014f, 0.010f, 0.05f, 1.0f, 0.35f, 1.0f, 1.0f)

        // Live 3D Laser Pointer Beam projecting forward from the gun (just like Light Wars AR!)
        if (!isReloading) {
            disableNormals()
            GLES20.glUniform1f(emissiveUniform, 1.0f)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, rootMatrix, 0)
            GLES20.glUniformMatrix4fv(modelUniform, 1, false, rootMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, rootMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glLineWidth(if (adsFactor > 0.5f) 2.5f else 4.2f)
            GLES20.glUniform4f(colorUniform, 0.08f, 1.0f, 0.42f, if (adsFactor > 0.5f) 0.28f else 0.72f)
            lineBuffer.position(0)
            lineBuffer.put(floatArrayOf(-0.040f * wid, 0.022f, -0.30f * len, -0.040f * wid * 0.25f, 0.022f, -4.5f))
            lineBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, lineBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINES, 0, 2)
        }

        // 7. 3D GLOVED TACTICAL HANDS (Visible in Hip-Fire, sleek tactical realism)
        if (adsFactor < 0.80f) {
            val gloveR = 0.14f; val gloveG = 0.15f; val gloveB = 0.17f
            val armorPadR = 0.26f; val armorPadG = 0.27f; val armorPadB = 0.30f
            // Left support hand gripping forward handguard
            drawGunPart(projMatrix, -0.048f * wid, -0.044f, -0.20f * len, 0.068f, 0.056f, 0.095f, gloveR, gloveG, gloveB, 1.0f, 0.0f)
            drawGunPart(projMatrix, -0.056f * wid, -0.036f, -0.20f * len, 0.022f, 0.032f, 0.065f, armorPadR, armorPadG, armorPadB, 1.0f, 0.0f)
            // Right trigger hand gripping pistol grip
            drawGunPart(projMatrix, 0.012f, -0.092f, 0.065f, 0.066f, 0.072f, 0.082f, gloveR, gloveG, gloveB, 1.0f, 0.0f)
        }

        // 8. TRUE 3D HOLOGRAPHIC REFLEX OPTIC SIGHT (OPEN GLASS WINDOW AT y = +0.088f!)
        // When ADS = 1.0, this open optic frame centers directly over the camera — look right through it!
        val opticZ = -0.01f
        val opticY = 0.088f
        val winHalfW = if (weapon.id == "chronos_rail") 0.044f else 0.038f
        val winHalfH = if (weapon.id == "chronos_rail") 0.036f else 0.030f
        val frameThick = 0.0085f
        val frameDepth = 0.072f

        // Optic base mount on top rail
        drawGunPart(projMatrix, 0f, opticY - winHalfH - 0.008f, opticZ, winHalfW * 2.1f, 0.018f, frameDepth + 0.01f, darkR, darkG, darkB, 1.0f, 0.0f)
        // Left & Right protective metallic hood posts
        drawGunPart(projMatrix, -winHalfW, opticY, opticZ, frameThick, winHalfH * 2f, frameDepth, baseR, baseG, baseB, 1.0f, 0.0f)
        drawGunPart(projMatrix, winHalfW, opticY, opticZ, frameThick, winHalfH * 2f, frameDepth, baseR, baseG, baseB, 1.0f, 0.0f)
        // Top protective hood bar
        drawGunPart(projMatrix, 0f, opticY + winHalfH, opticZ, winHalfW * 2.15f, frameThick, frameDepth, baseR, baseG, baseB, 1.0f, 0.0f)
        // Subtle glowing optic side edges
        drawGunPart(projMatrix, -winHalfW + 0.005f, opticY, opticZ + 0.034f, 0.003f, winHalfH * 1.5f, 0.004f, pr, pg, pb, 0.90f, 1.0f)
        drawGunPart(projMatrix, winHalfW - 0.005f, opticY, opticZ + 0.034f, 0.003f, winHalfH * 1.5f, 0.004f, pr, pg, pb, 0.90f, 1.0f)
        // Ultra-clear lightly tinted holographic glass pane (92% transparent!)
        drawGunPart(projMatrix, 0f, opticY, opticZ, winHalfW * 1.85f, winHalfH * 1.85f, 0.002f, pr * 0.4f, pg * 0.6f, pb * 0.7f, 0.09f, 1.0f)

        // Glowing Holographic Red-Dot Center Reticle inside the 3D glass lens!
        drawGunPart(projMatrix, 0f, opticY, opticZ, 0.0042f, 0.0042f, 0.0042f, 1.0f, 0.15f, 0.25f, 1.0f, 1.0f)

        // 9. EVO TIER II / III FLOATING ENERGY COILS AROUND BARREL (Hip-fire flair, fades in ADS for clean sightline)
        if (evoLevel >= 2 && adsFactor < 0.75f) {
            disableNormals()
            GLES20.glUniform1f(emissiveUniform, 1.0f)
            val ringCount = (evoLevel - 1).coerceIn(1, 2)
            for (i in 0 until ringCount) {
                Matrix.setIdentityM(partMatrix, 0)
                Matrix.translateM(partMatrix, 0, 0f, 0.012f, -0.26f * len - i * 0.09f * len)
                Matrix.rotateM(partMatrix, 0, 90f, 1f, 0f, 0f)
                Matrix.rotateM(partMatrix, 0, spinAngle * (if (i % 2 == 0) 2.2f else -2.6f), 0f, 1f, 0f)
                val rScale = 0.042f + i * 0.006f
                Matrix.scaleM(partMatrix, 0, rScale, rScale, rScale)
                Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
                Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
                GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
                GLES20.glLineWidth(3.5f)
                GLES20.glUniform4f(colorUniform, pr, pg, pb, 0.82f * (1f - adsFactor))
                ringBuffer.position(0)
                GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
                GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
            }
        }

        // 10. Crisp 3D Plasma Muzzle Flash
        if (muzzleFlashTimer > 0f) {
            Matrix.setIdentityM(partMatrix, 0)
            Matrix.translateM(partMatrix, 0, 0f, 0.012f, -0.50f * len)
            Matrix.rotateM(partMatrix, 0, spinAngle * 9f, 0f, 0f, 1f)
            val fScale = (0.072f * wid) * (1f - adsFactor * 0.35f)
            Matrix.scaleM(partMatrix, 0, fScale, fScale, fScale * 1.5f)
            Matrix.multiplyMM(modelMatrix, 0, rootMatrix, 0, partMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(modelUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvUniform, 1, false, modelMatrix, 0)
            GLES20.glUniformMatrix4fv(mvpUniform, 1, false, mvpMatrix, 0)
            GLES20.glUniform1f(emissiveUniform, 1.0f)
            GLES20.glUniform4f(colorUniform, 1f, 0.96f, 0.78f, 0.94f)
            octaPosBuf.position(0)
            octaNormBuf.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, octaPosBuf)
            if (normalAttr >= 0) {
                GLES20.glEnableVertexAttribArray(normalAttr)
                GLES20.glVertexAttribPointer(normalAttr, 3, GLES20.GL_FLOAT, false, 0, octaNormBuf)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, octaVertexCount)
        }
    }

    private fun drawGunPart(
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
            if (u.hitFlash > 0.1f) GLES20.glUniform4f(colorUniform, 1f, 1f, 1f, 1f)
            else if (i == 0) GLES20.glUniform4f(colorUniform, 0.0f, 1.0f, 0.58f, 1.0f)
            else GLES20.glUniform4f(colorUniform, 1.0f, 0.20f, 0.40f, 1.0f)
            ringBuffer.position(0)
            GLES20.glVertexAttribPointer(posAttr, 3, GLES20.GL_FLOAT, false, 0, ringBuffer)
            GLES20.glDrawArrays(GLES20.GL_LINE_LOOP, 0, ringVertexCount)
        }
        drawWorldOcta(u.pos.x, u.pos.y, u.pos.z, s * 0.42f, s * 0.42f, s * 0.42f, spinAngle, 1f, 0.85f, 0.12f, 1.0f, 1.0f)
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

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }
}
