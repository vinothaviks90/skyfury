package ca.skyfury.game.gl

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import ca.skyfury.game.sim.Enemy
import ca.skyfury.game.sim.EnvTheme
import ca.skyfury.game.sim.Levels
import ca.skyfury.game.sim.PickupKind
import ca.skyfury.game.sim.Rgb
import ca.skyfury.game.sim.Sim
import ca.skyfury.game.sim.SimEvent
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * OpenGL ES 2.0 renderer: lit flat-shaded 3D with fog, gradient sky dome,
 * scrolling environments (cloud sea / city / asteroid field / ice), pooled
 * particles, glow sprites, shockwaves, lightning and orbital beams.
 * "Bloom" is approximated with additive glow sprites — the mobile-friendly
 * stand-in documented in the README.
 */
class GameRenderer(
    private val sim: Sim,
    private val eventSink: (List<SimEvent>) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var paused = false
    @Volatile var attractMode = false // menu backdrop: drift the world slowly
    @Volatile var quality = 1 // 0 low, 1 medium, 2 high
    @Volatile var fpsCap30 = false
    @Volatile var reducedShake = false

    private var meshProg = 0
    private var pointProg = 0
    private var basicProg = 0
    private var spriteProg = 0
    private var glowTex = 0

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private val tmp = FloatArray(16)

    private var width = 1
    private var height = 1
    private var lastFrameNs = 0L
    private var attractAngle = 0f
    private var groundMesh: GpuMesh? = null
    private val rnd = Random(42)

    private class GpuMesh(val vbo: Int, val count: Int)
    private val meshCache = HashMap<String, GpuMesh>()
    private var domeMesh: GpuMesh? = null
    private var quadMesh: GpuMesh? = null

    // ---------------- effects state ----------------
    private val maxParticles = 1000
    private val pPos = FloatArray(maxParticles * 3)
    private val pCol = FloatArray(maxParticles * 4)
    private val pSize = FloatArray(maxParticles)
    private val pVel = FloatArray(maxParticles * 3)
    private val pLife = FloatArray(maxParticles)
    private val pMaxLife = FloatArray(maxParticles)
    private val pGrav = FloatArray(maxParticles)
    private var pCursor = 0
    private val particleArr = FloatArray(maxParticles * 8)
    // GLES requires a direct, native-order buffer for client-side vertex data.
    private val particleBuf: FloatBuffer = ByteBuffer.allocateDirect(maxParticles * 8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    private class Shock(var x: Float, var y: Float, var z: Float, var maxR: Float, var t: Float, var dur: Float, var color: Rgb)
    private val shocks = ArrayList<Shock>()
    private class BeamFx(var x: Float, var y: Float, var z: Float, var t: Float)
    private val beams = ArrayList<BeamFx>()
    private class Bolt(var pts: List<FloatArray>, var t: Float)
    private val bolts = ArrayList<Bolt>()
    private class Glow(var x: Float, var y: Float, var z: Float, var size: Float, var color: Rgb, var t: Float, var dur: Float)
    private val glows = ArrayList<Glow>()

    // ---------------- environment ----------------
    private class EnvInst(val mesh: String, val x: Float, val y: Float, val zBase: Float, val scale: Float, val rotY: Float, val tint: Rgb, val alpha: Float)
    private var envTheme: EnvTheme? = null
    private val envInsts = ArrayList<EnvInst>()
    private var starBuf: FloatBuffer? = null
    private var starCount = 0

    @Volatile private var glBroken = false
    private var frameErrors = 0

    private fun recordError(t: Throwable) {
        if (lastError == null) {
            val sw = StringWriter()
            t.printStackTrace(PrintWriter(sw))
            lastError = ("GL error:\n" + sw.toString()).take(4500)
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // A GPU/driver quirk must degrade the backdrop, never kill the app.
        try { initSurfaces() } catch (t: Throwable) { recordError(t); glBroken = true }
    }

    private fun initSurfaces() {
        meshProg = GlUtil.linkProgram(MESH_VS, MESH_FS)
        pointProg = GlUtil.linkProgram(POINT_VS, POINT_FS)
        basicProg = GlUtil.linkProgram(BASIC_VS, BASIC_FS)
        spriteProg = GlUtil.linkProgram(SPRITE_VS, SPRITE_FS)
        glowTex = GlUtil.uploadTexture(GlUtil.glowTexture())
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        buildDome()
        buildQuad()
        buildStars()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w; height = h
        GLES20.glViewport(0, 0, w, h)
        val aspect = w.toFloat() / h.toFloat()
        Matrix.perspectiveM(proj, 0, 62f, aspect, 0.5f, 700f)
    }

    private fun gpuMesh(id: String, body: Rgb, accent: Rgb): GpuMesh {
        meshCache[id]?.let { return it }
        val data = Models.build(id, body, accent)
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        val buf = GlUtil.floatBuffer(data.data)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.data.size * 4, buf, GLES20.GL_STATIC_DRAW)
        val mesh = GpuMesh(ids[0], data.vertexCount)
        meshCache[id] = mesh
        return mesh
    }

    private fun buildDome() {
        // gradient sphere: color lerps horizon->top by height; rebuilt per theme via tint trick:
        // vertex colors store the gradient factor in R (G,B unused), fragment of mesh shader can't
        // reinterpret, so the dome uses BASIC shader colors directly.
        val mb = MeshBuilder()
        mb.sphere(430f, Rgb(1f, 1f, 1f), 10, 16)
        val data = mb.build()
        // rewrite colors: t = clamp(y/430 * 0.5 + 0.5)
        val arr = data.data
        for (i in 0 until data.vertexCount) {
            val y = arr[i * 9 + 1]
            arr[i * 9 + 6] = (y / 430f * 0.5f + 0.5f).coerceIn(0f, 1f)
            arr[i * 9 + 7] = 0f
            arr[i * 9 + 8] = 0f
        }
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, arr.size * 4, GlUtil.floatBuffer(arr), GLES20.GL_STATIC_DRAW)
        domeMesh = GpuMesh(ids[0], data.vertexCount)
    }

    private fun buildQuad() {
        val mb = MeshBuilder()
        mb.planeQuad(1f, 1f, Rgb(1f, 1f, 1f))
        val data = mb.build()
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.data.size * 4, GlUtil.floatBuffer(data.data), GLES20.GL_STATIC_DRAW)
        quadMesh = GpuMesh(ids[0], data.vertexCount)
    }

    private fun buildStars() {
        starCount = 420
        val arr = FloatArray(starCount * 8)
        for (i in 0 until starCount) {
            val a = rnd.nextFloat() * 6.283f
            val y = rnd.nextFloat() * 0.9f + 0.05f
            val r = sqrt(1f - y * y) * 400f
            arr[i * 8 + 0] = cos(a) * r
            arr[i * 8 + 1] = y * 400f - 60f
            arr[i * 8 + 2] = -sin(a) * r - 60f
            arr[i * 8 + 3] = 1f; arr[i * 8 + 4] = 1f; arr[i * 8 + 5] = 1f
            arr[i * 8 + 6] = 0.9f
            arr[i * 8 + 7] = 1.6f + rnd.nextFloat() * 2.2f
        }
        starBuf = GlUtil.floatBuffer(arr)
    }

    // ------------------------------------------------------------------ themes

    private data class ThemeColors(val top: Rgb, val horizon: Rgb, val fog: Rgb)

    private fun themeColors(t: EnvTheme): ThemeColors = when (t) {
        EnvTheme.SKY -> ThemeColors(Rgb(0.13f, 0.42f, 0.92f), Rgb(0.74f, 0.88f, 1f), Rgb(0.72f, 0.86f, 1f))
        EnvTheme.CITY -> ThemeColors(Rgb(0.09f, 0.16f, 0.45f), Rgb(0.98f, 0.6f, 0.34f), Rgb(0.85f, 0.62f, 0.5f))
        EnvTheme.ATMOSPHERE -> ThemeColors(Rgb(0.03f, 0.07f, 0.32f), Rgb(0.45f, 0.68f, 1f), Rgb(0.4f, 0.6f, 0.95f))
        EnvTheme.FROZEN -> ThemeColors(Rgb(0.34f, 0.54f, 0.84f), Rgb(0.9f, 0.96f, 1f), Rgb(0.86f, 0.93f, 1f))
        EnvTheme.SPACE -> ThemeColors(Rgb(0.005f, 0.005f, 0.04f), Rgb(0.07f, 0.05f, 0.17f), Rgb(0.05f, 0.04f, 0.12f))
        EnvTheme.NEBULA -> ThemeColors(Rgb(0.07f, 0.02f, 0.15f), Rgb(0.36f, 0.1f, 0.42f), Rgb(0.22f, 0.08f, 0.3f))
    }

    private fun currentTheme(): EnvTheme {
        if (sim.mode == ca.skyfury.game.sim.SimMode.ENDLESS) {
            val themes = EnvTheme.values()
            return themes[(maxOf(1, sim.wave) / 4) % themes.size]
        }
        return Levels.def(sim.levelNumber).theme
    }

    private fun buildEnvironment(theme: EnvTheme) {
        envInsts.clear()
        val cloudTint = when (theme) {
            EnvTheme.CITY -> Rgb(0.95f, 0.75f, 0.7f)
            EnvTheme.SPACE, EnvTheme.NEBULA -> Rgb(0.5f, 0.5f, 0.65f)
            else -> Rgb(1f, 1f, 1f)
        }
        // free-roam: scenery is scattered across the whole arena disc (world coords)
        fun discPos(minR: Float, maxR: Float): Pair<Float, Float> {
            val a = rnd.nextFloat() * 6.28318f
            val r = minR + rnd.nextFloat() * (maxR - minR)
            return (sin(a) * r) to (cos(a) * r)
        }
        val cloudCount = when (quality) { 0 -> 16; 1 -> 26; else -> 36 }
        for (i in 0 until cloudCount) {
            val below = i % 3 != 0
            val (cx, cz) = discPos(20f, 370f)
            envInsts.add(EnvInst("cloud",
                cx,
                if (below) -7f - rnd.nextFloat() * 9f else 30f + rnd.nextFloat() * 26f,
                cz,
                1.4f + rnd.nextFloat() * 2.4f, rnd.nextFloat() * 6.28f, cloudTint, 0.92f))
        }
        when (theme) {
            EnvTheme.CITY -> {
                val variants = arrayOf("building", "building2", "building3")
                for (i in 0 until 22) {
                    val (bx, bz) = discPos(45f, 330f)
                    envInsts.add(EnvInst(variants[i % 3],
                        bx, -16f, bz,
                        1f, rnd.nextFloat() * 6.28f, Rgb(1f, 1f, 1f), 1f))
                }
            }
            EnvTheme.SPACE, EnvTheme.NEBULA -> {
                for (i in 0 until 14) {
                    val (ax, az) = discPos(30f, 360f)
                    envInsts.add(EnvInst("asteroid",
                        ax, rnd.nextFloat() * 52f - 8f,
                        az, 0.7f + rnd.nextFloat() * 1.8f,
                        rnd.nextFloat() * 6.28f, Rgb(1f, 1f, 1f), 1f))
                }
                envInsts.add(EnvInst(if (theme == EnvTheme.SPACE) "planet_b" else "planet_a",
                    -290f, 88f, -290f, 1f, 0f, Rgb(1f, 1f, 1f), 1f))
            }
            EnvTheme.ATMOSPHERE -> {
                envInsts.add(EnvInst("planet_a", 300f, 70f, -310f, 1f, 0f, Rgb(1f, 1f, 1f), 1f))
            }
            EnvTheme.FROZEN -> {
                for (i in 0 until 12) {
                    val (ix, iz) = discPos(30f, 330f)
                    envInsts.add(EnvInst("iceshard",
                        ix, -8f - rnd.nextFloat() * 6f,
                        iz, 0.8f + rnd.nextFloat() * 1.6f,
                        rnd.nextFloat() * 6.28f, Rgb(1f, 1f, 1f), 0.95f))
                }
            }
            EnvTheme.SKY -> {
                envInsts.add(EnvInst("planet_a", -300f, 120f, -260f, 0.7f, 0f, Rgb(0.8f, 0.9f, 1f), 0.8f))
            }
        }
        // terrain: rolling hills inside the arena, a mountain ring on the horizon
        if (theme != EnvTheme.SPACE && theme != EnvTheme.NEBULA) {
            val terrainTint = when (theme) {
                EnvTheme.FROZEN -> Rgb(0.9f, 0.95f, 1.05f)
                EnvTheme.CITY -> Rgb(0.55f, 0.6f, 0.5f)
                EnvTheme.ATMOSPHERE -> Rgb(0.7f, 0.6f, 0.9f)
                else -> Rgb(1f, 1f, 1f)
            }
            val hillCount = if (theme == EnvTheme.CITY) 6 else 14
            for (i in 0 until hillCount) {
                val (hx, hz) = discPos(55f, 300f)
                envInsts.add(EnvInst("hill", hx, -2f, hz, 0.8f + rnd.nextFloat() * 0.9f, rnd.nextFloat() * 6.28f, terrainTint, 1f))
            }
            val mtnCount = if (quality == 0) 10 else 16
            for (i in 0 until mtnCount) {
                val a = (i.toFloat() / mtnCount) * 6.28318f + rnd.nextFloat() * 0.3f
                val r = 305f + rnd.nextFloat() * 55f
                envInsts.add(EnvInst("mountain", sin(a) * r, -2f, cos(a) * r, 0.9f + rnd.nextFloat() * 1.1f, rnd.nextFloat() * 6.28f, terrainTint, 1f))
            }
        }
        // arena floor: a patchwork of fields so the ground reads clearly from
        // the air and gives a sense of speed (space levels get a dark surface far below)
        val (gA, gB, gY) = when (theme) {
            EnvTheme.SKY -> Triple(Rgb(0.22f, 0.42f, 0.20f), Rgb(0.31f, 0.53f, 0.25f), 0f)
            EnvTheme.CITY -> Triple(Rgb(0.15f, 0.15f, 0.17f), Rgb(0.22f, 0.22f, 0.25f), 0f)
            EnvTheme.FROZEN -> Triple(Rgb(0.72f, 0.80f, 0.88f), Rgb(0.60f, 0.71f, 0.84f), 0f)
            EnvTheme.ATMOSPHERE -> Triple(Rgb(0.30f, 0.24f, 0.38f), Rgb(0.39f, 0.30f, 0.45f), 0f)
            else -> Triple(Rgb(0.13f, 0.12f, 0.16f), Rgb(0.19f, 0.17f, 0.22f), -20f)
        }
        val gb = MeshBuilder()
        val cells = 20; val cell = 62f; val half = cells * cell / 2f
        for (ix in 0 until cells) {
            for (iz in 0 until cells) {
                var col = if ((ix + iz) % 2 == 0) gA else gB
                if (rnd.nextFloat() < 0.12f) col = col.scaled(1.25f)
                gb.push()
                gb.translate(-half + ix * cell + cell / 2f, gY, -half + iz * cell + cell / 2f)
                gb.rotate(-90f, 1f, 0f, 0f)
                gb.planeQuad(cell - 0.6f, cell - 0.6f, col)
                gb.pop()
            }
        }
        groundMesh = uploadMesh(gb.build())
    }

    // ------------------------------------------------------------------ particles

    private fun spawnParticle(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float,
                              life: Float, size: Float, color: Rgb, alpha: Float, grav: Float = 0f) {
        val i = pCursor
        pCursor = (pCursor + 1) % maxParticles
        pPos[i * 3] = x; pPos[i * 3 + 1] = y; pPos[i * 3 + 2] = z
        pVel[i * 3] = vx; pVel[i * 3 + 1] = vy; pVel[i * 3 + 2] = vz
        pCol[i * 4] = color.r; pCol[i * 4 + 1] = color.g; pCol[i * 4 + 2] = color.b; pCol[i * 4 + 3] = alpha
        pSize[i] = size
        pLife[i] = life; pMaxLife[i] = life; pGrav[i] = grav
    }

    private fun explosionFx(x: Float, y: Float, z: Float, big: Boolean, color: Rgb) {
        val q = when (quality) { 0 -> 0.5f; 1 -> 0.8f; else -> 1.1f }
        val n = ((if (big) 46 else 24) * q).toInt().coerceAtLeast(6)
        for (i in 0 until n) {
            val a = rnd.nextFloat() * 6.283f
            val b = rnd.nextFloat() * 3.141f - 1.57f
            val sp = (4f + rnd.nextFloat() * (if (big) 17f else 11f))
            spawnParticle(x, y, z,
                cos(a) * cos(b) * sp, sin(b) * sp, sin(a) * cos(b) * sp + 6f,
                0.45f + rnd.nextFloat() * 0.6f, (if (big) 3.4f else 2.4f) + rnd.nextFloat() * 2f,
                if (i % 3 == 0) Rgb(1f, 0.85f, 0.5f) else color, 1f, -3f)
        }
        glows.add(Glow(x, y, z, if (big) 15f else 8f, color, 0f, 0.28f))
        if (big) shocks.add(Shock(x, y, z, 16f, 0f, 0.5f, color))
    }

    private fun updateParticles(dt: Float) {
        for (i in 0 until maxParticles) {
            if (pLife[i] <= 0f) continue
            pLife[i] -= dt
            pVel[i * 3 + 1] += pGrav[i] * dt
            pPos[i * 3] += pVel[i * 3] * dt
            pPos[i * 3 + 1] += pVel[i * 3 + 1] * dt
            pPos[i * 3 + 2] += pVel[i * 3 + 2] * dt
        }
    }

    // ------------------------------------------------------------------ events

    private fun drainEvents() {
        if (sim.events.isEmpty()) return
        val evts = ArrayList(sim.events)
        sim.events.clear()
        for (e in evts) {
            when (e) {
                is SimEvent.Explosion -> explosionFx(e.x, e.y, e.z, e.big, e.color)
                is SimEvent.Spark -> repeat(4) {
                    spawnParticle(e.x, e.y, e.z,
                        (rnd.nextFloat() - 0.5f) * 9f, (rnd.nextFloat() - 0.5f) * 9f, (rnd.nextFloat() - 0.5f) * 9f + 4f,
                        0.3f, 1.8f, e.color, 1f)
                }
                is SimEvent.Muzzle -> glows.add(Glow(e.x, e.y, e.z, 2.6f, e.color, 0f, 0.07f))
                is SimEvent.Shockwave -> shocks.add(Shock(e.x, e.y, e.z, e.radius, 0f, 0.6f, e.color))
                is SimEvent.Lightning -> bolts.add(Bolt(e.points.map { floatArrayOf(it.x, it.y, it.z) }, 0f))
                is SimEvent.Beam -> {
                    beams.add(BeamFx(e.x, e.y, e.z, 0f))
                    glows.add(Glow(e.x, e.y, e.z, 17f, Rgb(1f, 0.9f, 0.55f), 0f, 0.5f))
                }
                is SimEvent.PickupCollected -> repeat(9) { i ->
                    val a = i * 0.7f
                    spawnParticle(e.x, e.y, e.z, cos(a) * 5f, sin(a) * 5f, 2f, 0.4f, 2f, e.kind.color, 1f)
                }
                is SimEvent.PlayerHit -> repeat(10) {
                    spawnParticle(sim.px, sim.py, sim.pz,
                        (rnd.nextFloat() - 0.5f) * 12f, (rnd.nextFloat() - 0.5f) * 12f, (rnd.nextFloat() - 0.5f) * 6f,
                        0.4f, 2.4f, Rgb(1f, 0.5f, 0.2f), 1f)
                }
                is SimEvent.Dash -> repeat(12) { i ->
                    spawnParticle(sim.px - sim.fwdX * (1.5f + i * 0.3f), sim.py, sim.pz - sim.fwdZ * (1.5f + i * 0.3f),
                        -sim.fwdX * 10f, 0f, -sim.fwdZ * 10f, 0.3f, 2.2f, Rgb(0.6f, 0.9f, 1f), 0.8f)
                }
                else -> { }
            }
        }
        eventSink(evts)
    }

    // ------------------------------------------------------------------ frame

    override fun onDrawFrame(gl: GL10?) {
        if (glBroken) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            return
        }
        try {
            drawFrameInternal()
            frameErrors = 0
        } catch (t: Throwable) {
            recordError(t)
            frameErrors++
            if (frameErrors >= 3) glBroken = true
        }
    }

    private fun drawFrameInternal() {
        val now = System.nanoTime()
        var dt = if (lastFrameNs == 0L) 0.016f else (now - lastFrameNs) / 1e9f
        lastFrameNs = now
        dt = dt.coerceIn(0.001f, 0.05f)

        if (paused && attractMode) {
            attractAngle += dt * 0.07f
        }
        if (!paused) {
            sim.update(dt)
            drainEvents()
            // engine exhaust / tread dust + wingtip contrails, all heading-relative
            val ac = sim.aircraft
            val flicker = 0.8f + rnd.nextFloat() * 0.5f
            if (sim.playerAlive) {
                if (ac.ground) {
                    spawnParticle(sim.px - sim.rightX * 1.8f, 0.6f, sim.pz - sim.rightZ * 1.8f, -sim.fwdX * 4f, 1.5f, -sim.fwdZ * 4f, 0.5f, 2.8f, Rgb(0.55f, 0.48f, 0.38f), 0.4f)
                    spawnParticle(sim.px + sim.rightX * 1.8f, 0.6f, sim.pz + sim.rightZ * 1.8f, -sim.fwdX * 4f, 1.5f, -sim.fwdZ * 4f, 0.5f, 2.8f, Rgb(0.55f, 0.48f, 0.38f), 0.4f)
                } else {
                    spawnParticle(sim.px - sim.fwdX * 2.3f, sim.py - 0.1f, sim.pz - sim.fwdZ * 2.3f, -sim.fwdX * 26f, 0f, -sim.fwdZ * 26f, 0.3f, 2.6f * flicker, Rgb(0.45f, 0.8f, 1f), 0.7f)
                    if (quality > 0) {
                        spawnParticle(sim.px - sim.rightX * 2f * ac.scale, sim.py, sim.pz - sim.rightZ * 2f * ac.scale, 0f, 0f, 0f, 0.55f, 1.3f, Rgb(1f, 1f, 1f), 0.35f)
                        spawnParticle(sim.px + sim.rightX * 2f * ac.scale, sim.py, sim.pz + sim.rightZ * 2f * ac.scale, 0f, 0f, 0f, 0.55f, 1.3f, Rgb(1f, 1f, 1f), 0.35f)
                    }
                }
            }
        }
        updateParticles(dt)
        for (s in shocks) s.t += dt
        shocks.removeAll { it.t > it.dur }
        for (b in beams) b.t += dt
        beams.removeAll { it.t > 0.7f }
        for (b in bolts) b.t += dt
        bolts.removeAll { it.t > 0.13f }
        for (g in glows) g.t += dt
        glows.removeAll { it.t > it.dur }

        val theme = currentTheme()
        if (theme != envTheme) { envTheme = theme; buildEnvironment(theme) }
        val tc = themeColors(theme)

        GLES20.glClearColor(tc.horizon.r, tc.horizon.g, tc.horizon.b, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        // camera: chase behind the vehicle along its heading (slow orbit in attract mode)
        val shakeAmp = if (reducedShake) 0.25f else 1f
        val shX = (rnd.nextFloat() - 0.5f) * sim.shake * 0.7f * shakeAmp
        val shY = (rnd.nextFloat() - 0.5f) * sim.shake * 0.7f * shakeAmp
        val camX: Float; val camY: Float; val camZ: Float
        val lookX: Float; val lookY: Float; val lookZ: Float
        if (paused && attractMode) {
            camX = sim.px + sin(attractAngle) * 17f + shX
            camY = sim.py + 5.5f + shY
            camZ = sim.pz + cos(attractAngle) * 17f
            lookX = sim.px; lookY = sim.py + 0.8f; lookZ = sim.pz
        } else {
            camX = sim.px - sim.fwdX * 13.5f + shX
            camY = sim.py + 5.4f + shY
            camZ = sim.pz - sim.fwdZ * 13.5f
            lookX = sim.px + sim.fwdX * 24f
            lookY = sim.py + 1.2f
            lookZ = sim.pz + sim.fwdZ * 24f
        }
        camPos[0] = camX; camPos[1] = camY; camPos[2] = camZ
        Matrix.setLookAtM(view, 0, camX, camY, camZ, lookX, lookY, lookZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        drawDome(tc)
        if (theme == EnvTheme.SPACE || theme == EnvTheme.NEBULA || theme == EnvTheme.ATMOSPHERE) drawStars()
        drawGround(tc)
        drawEnvironment()
        drawEntities(tc)
        drawEffects()

        if (fpsCap30) {
            val elapsed = (System.nanoTime() - now) / 1_000_000
            if (elapsed < 33) try { Thread.sleep(33 - elapsed) } catch (e: InterruptedException) { }
        }
    }

    private fun drawDome(tc: ThemeColors) {
        val mesh = domeMesh ?: return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glUseProgram(basicProg)
        val aPos = GLES20.glGetAttribLocation(basicProg, "aPos")
        val aColor = GLES20.glGetAttribLocation(basicProg, "aColor")
        val uVP = GLES20.glGetUniformLocation(basicProg, "uVP")
        val uTop = GLES20.glGetUniformLocation(basicProg, "uTop")
        val uBottom = GLES20.glGetUniformLocation(basicProg, "uBottom")
        val uAlpha = GLES20.glGetUniformLocation(basicProg, "uAlpha")
        val uGradient = GLES20.glGetUniformLocation(basicProg, "uGradient")
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, sim.px, 0f, sim.pz)
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(uVP, 1, false, mvp, 0)
        GLES20.glUniform1f(uGradient, 1f)
        GLES20.glUniform3f(uTop, tc.top.r, tc.top.g, tc.top.b)
        GLES20.glUniform3f(uBottom, tc.horizon.r, tc.horizon.g, tc.horizon.b)
        GLES20.glUniform1f(uAlpha, 1f)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vbo)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 36, 0)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 36, 24)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
    }

    private var camPos = floatArrayOf(0f, 8f, 11.5f)
    private var bubbleMesh: GpuMesh? = null
    private var beamMesh: GpuMesh? = null

    private fun uploadMesh(data: MeshData): GpuMesh {
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.data.size * 4, GlUtil.floatBuffer(data.data), GLES20.GL_STATIC_DRAW)
        return GpuMesh(ids[0], data.vertexCount)
    }

    private fun drawStars() {
        val buf = starBuf ?: return
        GLES20.glUseProgram(pointProg)
        val aPos = GLES20.glGetAttribLocation(pointProg, "aPos")
        val aColor = GLES20.glGetAttribLocation(pointProg, "aColor")
        val aSize = GLES20.glGetAttribLocation(pointProg, "aSize")
        val uVP = GLES20.glGetUniformLocation(pointProg, "uVP")
        val uPx = GLES20.glGetUniformLocation(pointProg, "uPxScale")
        // stars ride with the player so the field never runs out
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, sim.px, 0f, sim.pz)
        Matrix.multiplyMM(tmp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(uVP, 1, false, tmp, 0)
        GLES20.glUniform1f(uPx, height * 0.5f)
        buf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, buf)
        buf.position(3)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, 32, buf)
        buf.position(7)
        GLES20.glEnableVertexAttribArray(aSize)
        GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, 32, buf)
        GLES20.glDepthMask(false)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, starCount)
        GLES20.glDepthMask(true)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glDisableVertexAttribArray(aSize)
    }

    private fun drawGround(tc: ThemeColors) {
        val mesh = groundMesh ?: return
        Matrix.setIdentityM(model, 0)
        drawMesh(mesh, Rgb(1f, 1f, 1f), 1f, 0f, fogColor = tc.fog)
    }

    private fun drawEnvironment() {
        for (inst in envInsts) {
            val dx = inst.x - sim.px; val dz = inst.zBase - sim.pz
            if (dx * dx + dz * dz > 470f * 470f) continue // beyond the dome fog
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, inst.x, inst.y, inst.zBase)
            val spin = if (inst.mesh == "asteroid") sim.timeSec * 0.15f else 0f
            Matrix.rotateM(model, 0, (inst.rotY + spin) * 57.2958f, 0f, 1f, 0f)
            Matrix.scaleM(model, 0, inst.scale, inst.scale, inst.scale)
            val mesh = gpuMesh(inst.mesh, Rgb(1f, 1f, 1f), Rgb(1f, 1f, 1f))
            drawMesh(mesh, inst.tint, inst.alpha, 0f, blend = if (inst.alpha < 1f) 1 else 0)
        }
    }

    /** blend: 0 opaque, 1 alpha, 2 additive */
    private fun drawMesh(mesh: GpuMesh, tint: Rgb, alpha: Float, emissive: Float, blend: Int = 0, fogColor: Rgb = Rgb(0.7f, 0.85f, 1f)) {
        GLES20.glUseProgram(meshProg)
        val aPos = GLES20.glGetAttribLocation(meshProg, "aPos")
        val aNormal = GLES20.glGetAttribLocation(meshProg, "aNormal")
        val aColor = GLES20.glGetAttribLocation(meshProg, "aColor")
        val uMVP = GLES20.glGetUniformLocation(meshProg, "uMVP")
        val uModel = GLES20.glGetUniformLocation(meshProg, "uModel")
        val uCam = GLES20.glGetUniformLocation(meshProg, "uCamPos")
        val uTint = GLES20.glGetUniformLocation(meshProg, "uTint")
        val uAlpha = GLES20.glGetUniformLocation(meshProg, "uAlpha")
        val uEmissive = GLES20.glGetUniformLocation(meshProg, "uEmissive")
        val uFogColor = GLES20.glGetUniformLocation(meshProg, "uFogColor")
        val uFog = GLES20.glGetUniformLocation(meshProg, "uFog")
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(uMVP, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, model, 0)
        GLES20.glUniform3f(uCam, camPos[0], camPos[1], camPos[2])
        GLES20.glUniform3f(uTint, tint.r, tint.g, tint.b)
        GLES20.glUniform1f(uAlpha, alpha)
        GLES20.glUniform1f(uEmissive, emissive)
        GLES20.glUniform3f(uFogColor, fogColor.r, fogColor.g, fogColor.b)
        GLES20.glUniform2f(uFog, 70f, 285f)
        when (blend) {
            1 -> { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false) }
            2 -> { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE); GLES20.glDepthMask(false) }
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vbo)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 36, 0)
        GLES20.glEnableVertexAttribArray(aNormal)
        GLES20.glVertexAttribPointer(aNormal, 3, GLES20.GL_FLOAT, false, 36, 12)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 36, 24)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNormal)
        GLES20.glDisableVertexAttribArray(aColor)
        if (blend != 0) { GLES20.glDisable(GLES20.GL_BLEND); GLES20.glDepthMask(true) }
    }

    private fun drawEntities(tc: ThemeColors) {
        val fog = tc.fog
        if (bubbleMesh == null) {
            val mb = MeshBuilder(); mb.sphere(1f, Rgb(1f, 1f, 1f), 8, 12)
            bubbleMesh = uploadMesh(mb.build())
            val bb = MeshBuilder(); bb.push(); bb.translate(0f, -0.5f, 0f); bb.cylinder(1f, 1f, 1f, Rgb(1f, 1f, 1f), 12); bb.pop()
            beamMesh = uploadMesh(bb.build())
        }
        // ---- player ----
        if (!sim.playerExploded) {
            val ac = sim.aircraft
            val blink = sim.isInvulnerable && !sim.invincibleActive && ((sim.timeSec * 14f).toInt() % 2 == 0)
            if (!blink) {
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, sim.px, sim.py, sim.pz)
                Matrix.rotateM(model, 0, -sim.heading * 57.2958f, 0f, 1f, 0f)
                Matrix.rotateM(model, 0, -sim.bank * 52f, 0f, 0f, 1f)
                if (!ac.ground) Matrix.rotateM(model, 0, ((sim.altTarget - sim.py) * 1.6f).coerceIn(-16f, 16f), 1f, 0f, 0f)
                Matrix.scaleM(model, 0, ac.scale, ac.scale, ac.scale)
                drawMesh(gpuMesh(ac.modelId, Rgb(0.62f, 0.66f, 0.75f), ac.gunColor), Rgb(1f, 1f, 1f), 1f, 0.05f, fogColor = fog)
            }
            if (sim.invincibleActive) {
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, sim.px, sim.py, sim.pz)
                val s = 3.1f * ac.scale * (1f + 0.05f * sin(sim.timeSec * 6f))
                Matrix.scaleM(model, 0, s, s, s)
                drawMesh(bubbleMesh!!, Rgb(1f, 0.85f, 0.3f), 0.20f, 0.7f, blend = 2, fogColor = fog)
            }
        }
        // ---- enemies ----
        for (e in sim.enemies) {
            if (!e.active) continue
            val def = e.def
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, e.x, e.y, e.z)
            Matrix.rotateM(model, 0, -e.heading * 57.2958f, 0f, 1f, 0f)
            if (!def.ground) Matrix.rotateM(model, 0, sin(e.t * 2.6f + e.seed) * 7f, 0f, 0f, 1f)
            var s = def.scale * (if (e.elite) 1.3f else 1f)
            if (e.def.id == "finalboss" && e.phase >= 2) s *= 1.18f
            Matrix.scaleM(model, 0, s, s, s)
            val frozen = e.frozenTimer > 0f
            val tint = when {
                frozen -> Rgb(0.65f, 0.88f, 1.15f)
                e.def.id == "finalboss" && e.phase >= 2 -> Rgb(1.25f, 0.6f, 0.6f)
                e.elite -> Rgb(1.15f, 1.05f, 0.8f)
                else -> Rgb(1f, 1f, 1f)
            }
            val emissive = (e.hitFlash * 5f).coerceIn(0f, 0.8f)
            drawMesh(gpuMesh(def.modelId, def.body, def.accent), tint, 1f, emissive, fogColor = fog)
            if (e.shieldHp > 0f || frozen) {
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, e.x, e.y, e.z)
                val bs = def.radius * def.scale * 1.5f * (if (e.elite) 1.3f else 1f)
                Matrix.scaleM(model, 0, bs, bs, bs)
                drawMesh(bubbleMesh!!, if (frozen) Rgb(0.6f, 0.85f, 1f) else Rgb(0.35f, 0.8f, 1f),
                    if (frozen) 0.30f else 0.16f, 0.5f, blend = 2, fogColor = fog)
            }
        }
        // ---- bullets ----
        val bulletMesh = gpuMesh("bullet", Rgb(1f, 1f, 1f), Rgb(1f, 1f, 1f))
        for (b in sim.bullets) if (b.active) drawBullet(bulletMesh, b.x, b.y, b.z, b.vx, b.vy, b.vz, b.size, b.color, fog)
        for (b in sim.enemyBullets) if (b.active) drawBullet(bulletMesh, b.x, b.y, b.z, b.vx, b.vy, b.vz, b.size, b.color, fog)
        // ---- pickups ----
        val pickupMesh = gpuMesh("pickup", Rgb(1f, 1f, 1f), Rgb(1f, 1f, 1f))
        val coinMesh = gpuMesh("coin", Rgb(1f, 1f, 1f), Rgb(1f, 1f, 1f))
        for (p in sim.pickups) {
            if (!p.active) continue
            Matrix.setIdentityM(model, 0)
            Matrix.translateM(model, 0, p.x, p.y + sin(p.t * 3f) * 0.35f, p.z)
            Matrix.rotateM(model, 0, p.t * 130f, 0f, 1f, 0f)
            if (p.kind == PickupKind.COIN) {
                val cs = 1.5f
                Matrix.scaleM(model, 0, cs, cs, cs)
                drawMesh(coinMesh, p.kind.color, 1f, 0.9f, fogColor = fog)
            } else {
                drawMesh(pickupMesh, p.kind.color, 1f, 0.85f, fogColor = fog)
            }
        }
    }

    private fun drawBullet(mesh: GpuMesh, x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, size: Float, color: Rgb, fog: Rgb) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        val yaw = atan2(-vx, -vz) * 57.2958f
        val pitch = atan2(vy, sqrt(vx * vx + vz * vz)) * 57.2958f
        Matrix.rotateM(model, 0, yaw, 0f, 1f, 0f)
        Matrix.rotateM(model, 0, pitch, 1f, 0f, 0f)
        Matrix.scaleM(model, 0, size, size, size)
        drawMesh(mesh, color, 1f, 1.5f, fogColor = fog)
    }

    private fun drawEffects() {
        // beams (behind other effects)
        val bm = beamMesh
        if (bm != null) {
            for (b in beams) {
                val a = (1f - b.t / 0.7f) * 0.55f
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, b.x, b.y + 31f, b.z)
                Matrix.scaleM(model, 0, 2.4f, 62f, 2.4f)
                drawMesh(bm, Rgb(1f, 0.92f, 0.6f), a, 1.6f, blend = 2)
            }
        }
        // shockwaves
        val bub = bubbleMesh
        if (bub != null) {
            for (s in shocks) {
                val f = s.t / s.dur
                val r = 1f + (s.maxR - 1f) * f
                Matrix.setIdentityM(model, 0)
                Matrix.translateM(model, 0, s.x, s.y, s.z)
                Matrix.scaleM(model, 0, r, r * 0.45f, r)
                drawMesh(bub, s.color, (1f - f) * 0.4f, 1.1f, blend = 2)
            }
        }
        drawParticles()
        drawBolts()
        drawGlows()
    }

    private fun drawParticles() {
        var count = 0
        val arr = particleArr
        for (i in 0 until maxParticles) {
            if (pLife[i] <= 0f) continue
            val f = (pLife[i] / pMaxLife[i]).coerceIn(0f, 1f)
            val o = count * 8
            arr[o] = pPos[i * 3]; arr[o + 1] = pPos[i * 3 + 1]; arr[o + 2] = pPos[i * 3 + 2]
            arr[o + 3] = pCol[i * 4]; arr[o + 4] = pCol[i * 4 + 1]; arr[o + 5] = pCol[i * 4 + 2]
            arr[o + 6] = pCol[i * 4 + 3] * f
            arr[o + 7] = pSize[i] * (0.5f + 0.5f * f)
            count += 1
        }
        if (count == 0) return
        particleBuf.clear()
        particleBuf.put(arr, 0, count * 8)
        particleBuf.position(0)
        GLES20.glUseProgram(pointProg)
        val aPos = GLES20.glGetAttribLocation(pointProg, "aPos")
        val aColor = GLES20.glGetAttribLocation(pointProg, "aColor")
        val aSize = GLES20.glGetAttribLocation(pointProg, "aSize")
        val uVP = GLES20.glGetUniformLocation(pointProg, "uVP")
        val uPx = GLES20.glGetUniformLocation(pointProg, "uPxScale")
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0)
        GLES20.glUniform1f(uPx, height * 0.9f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        particleBuf.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 32, particleBuf)
        particleBuf.position(3)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, 32, particleBuf)
        particleBuf.position(7)
        GLES20.glEnableVertexAttribArray(aSize)
        GLES20.glVertexAttribPointer(aSize, 1, GLES20.GL_FLOAT, false, 32, particleBuf)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glDisableVertexAttribArray(aSize)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun drawBolts() {
        if (bolts.isEmpty()) return
        val verts = ArrayList<Float>()
        val cols = ArrayList<Float>()
        for (bolt in bolts) {
            for (i in 0 until bolt.pts.size - 1) {
                val a = bolt.pts[i]; val b = bolt.pts[i + 1]
                // jittered midpoint for a jagged arc
                val mx = (a[0] + b[0]) / 2f + (rnd.nextFloat() - 0.5f) * 2.4f
                val my = (a[1] + b[1]) / 2f + (rnd.nextFloat() - 0.5f) * 2.4f
                val mz = (a[2] + b[2]) / 2f + (rnd.nextFloat() - 0.5f) * 2.4f
                verts.add(a[0]); verts.add(a[1]); verts.add(a[2])
                verts.add(mx); verts.add(my); verts.add(mz)
                verts.add(mx); verts.add(my); verts.add(mz)
                verts.add(b[0]); verts.add(b[1]); verts.add(b[2])
                repeat(4) { cols.add(1f); cols.add(0.95f); cols.add(0.6f) }
            }
        }
        if (verts.isEmpty()) return
        val posBuf = GlUtil.floatBuffer(verts.toFloatArray())
        val colBuf = GlUtil.floatBuffer(cols.toFloatArray())
        GLES20.glUseProgram(basicProg)
        val aPos = GLES20.glGetAttribLocation(basicProg, "aPos")
        val aColor = GLES20.glGetAttribLocation(basicProg, "aColor")
        val uVP = GLES20.glGetUniformLocation(basicProg, "uVP")
        val uGradient = GLES20.glGetUniformLocation(basicProg, "uGradient")
        val uAlpha = GLES20.glGetUniformLocation(basicProg, "uAlpha")
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0)
        GLES20.glUniform1f(uGradient, 0f)
        GLES20.glUniform1f(uAlpha, 1f)
        GLES20.glLineWidth(3f)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, posBuf)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 0, colBuf)
        GLES20.glDrawArrays(GLES20.GL_LINES, 0, verts.size / 3)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aColor)
    }

    private fun drawGlows() {
        // collect sprites: effect glows + pickup halos + engine glow
        val sprites = ArrayList<Glow>(glows)
        for (p in sim.pickups) if (p.active) {
            sprites.add(Glow(p.x, p.y, p.z, 4.6f, p.kind.color, 0f, 1f))
        }
        if (sim.playerAlive) {
            if (!sim.aircraft.ground) sprites.add(Glow(sim.px - sim.fwdX * 2.5f, sim.py - 0.1f, sim.pz - sim.fwdZ * 2.5f, 3.4f, Rgb(0.4f, 0.75f, 1f), 0f, 1f))
        }
        if (sprites.isEmpty()) return
        // camera right/up from the view matrix
        val right = floatArrayOf(view[0], view[4], view[8])
        val up = floatArrayOf(view[1], view[5], view[9])
        val posArr = FloatArray(sprites.size * 6 * 3)
        val uvArr = FloatArray(sprites.size * 6 * 2)
        val colArr = FloatArray(sprites.size * 6 * 4)
        var vi = 0; var ui = 0; var ci = 0
        fun corner(g: Glow, sx: Float, sy: Float, u: Float, v: Float, alpha: Float) {
            posArr[vi++] = g.x + (right[0] * sx + up[0] * sy) * g.size / 2f
            posArr[vi++] = g.y + (right[1] * sx + up[1] * sy) * g.size / 2f
            posArr[vi++] = g.z + (right[2] * sx + up[2] * sy) * g.size / 2f
            uvArr[ui++] = u; uvArr[ui++] = v
            colArr[ci++] = g.color.r; colArr[ci++] = g.color.g; colArr[ci++] = g.color.b; colArr[ci++] = alpha
        }
        for (g in sprites) {
            val fade = if (g.dur >= 1f) 0.5f else (1f - g.t / g.dur) * 0.85f
            corner(g, -1f, -1f, 0f, 0f, fade); corner(g, 1f, -1f, 1f, 0f, fade); corner(g, 1f, 1f, 1f, 1f, fade)
            corner(g, -1f, -1f, 0f, 0f, fade); corner(g, 1f, 1f, 1f, 1f, fade); corner(g, -1f, 1f, 0f, 1f, fade)
        }
        GLES20.glUseProgram(spriteProg)
        val aPos = GLES20.glGetAttribLocation(spriteProg, "aPos")
        val aUV = GLES20.glGetAttribLocation(spriteProg, "aUV")
        val uVP = GLES20.glGetUniformLocation(spriteProg, "uVP")
        val uTex = GLES20.glGetUniformLocation(spriteProg, "uTex")
        GLES20.glUniformMatrix4fv(uVP, 1, false, vp, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, glowTex)
        GLES20.glUniform1i(uTex, 0)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        GLES20.glDepthMask(false)
        val posBuf = GlUtil.floatBuffer(posArr)
        val uvBuf = GlUtil.floatBuffer(uvArr)
        val colBuf = GlUtil.floatBuffer(colArr)
        val aColor = GLES20.glGetAttribLocation(spriteProg, "aColor")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, 0, posBuf)
        GLES20.glEnableVertexAttribArray(aUV)
        GLES20.glVertexAttribPointer(aUV, 2, GLES20.GL_FLOAT, false, 0, uvBuf)
        GLES20.glEnableVertexAttribArray(aColor)
        GLES20.glVertexAttribPointer(aColor, 4, GLES20.GL_FLOAT, false, 0, colBuf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, sprites.size * 6)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aUV)
        GLES20.glDisableVertexAttribArray(aColor)
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    companion object {
        /** First GL failure (stack trace), surfaced on screen for diagnosis. */
        @Volatile var lastError: String? = null

        private const val MESH_VS = """
            attribute vec3 aPos; attribute vec3 aNormal; attribute vec3 aColor;
            uniform mat4 uMVP; uniform mat4 uModel; uniform vec3 uCamPos;
            varying vec3 vColor; varying vec3 vNormal; varying float vDist;
            void main() {
                vec4 wp = uModel * vec4(aPos, 1.0);
                vColor = aColor;
                vNormal = uModel[0].xyz * aNormal.x + uModel[1].xyz * aNormal.y + uModel[2].xyz * aNormal.z;
                vDist = distance(wp.xyz, uCamPos);
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """
        private const val MESH_FS = """
            precision mediump float;
            varying vec3 vColor; varying vec3 vNormal; varying float vDist;
            uniform vec3 uTint; uniform float uAlpha; uniform float uEmissive;
            uniform vec3 uFogColor; uniform vec2 uFog;
            void main() {
                vec3 n = normalize(vNormal);
                float li = 0.45 + 0.55 * max(dot(n, normalize(vec3(0.35, 0.75, 0.55))), 0.0);
                vec3 col = vColor * uTint * li + vColor * uTint * uEmissive;
                float f = smoothstep(uFog.x, uFog.y, vDist);
                col = mix(col, uFogColor, f);
                gl_FragColor = vec4(col, uAlpha);
            }
        """
        private const val POINT_VS = """
            attribute vec3 aPos; attribute vec4 aColor; attribute float aSize;
            uniform mat4 uVP; uniform float uPxScale;
            varying vec4 vColor;
            void main() {
                vColor = aColor;
                gl_Position = uVP * vec4(aPos, 1.0);
                float ps = aSize * uPxScale / max(1.0, gl_Position.w);
                gl_PointSize = clamp(ps, 1.0, 64.0);
            }
        """
        private const val POINT_FS = """
            precision mediump float;
            varying vec4 vColor;
            void main() {
                float d = length(gl_PointCoord - vec2(0.5));
                float a = smoothstep(0.5, 0.06, d) * vColor.a;
                if (a < 0.01) discard;
                gl_FragColor = vec4(vColor.rgb, a);
            }
        """
        private const val BASIC_VS = """
            attribute vec3 aPos; attribute vec3 aColor;
            uniform mat4 uVP;
            varying vec3 vColor;
            void main() { vColor = aColor; gl_Position = uVP * vec4(aPos, 1.0); }
        """
        private const val BASIC_FS = """
            precision mediump float;
            varying vec3 vColor;
            uniform vec3 uTop; uniform vec3 uBottom; uniform float uGradient; uniform float uAlpha;
            void main() {
                vec3 c = mix(vColor, mix(uBottom, uTop, vColor.r), uGradient);
                gl_FragColor = vec4(c, uAlpha);
            }
        """
        private const val SPRITE_VS = """
            attribute vec3 aPos; attribute vec2 aUV; attribute vec4 aColor;
            uniform mat4 uVP;
            varying vec2 vUV; varying vec4 vColor;
            void main() { vUV = aUV; vColor = aColor; gl_Position = uVP * vec4(aPos, 1.0); }
        """
        private const val SPRITE_FS = """
            precision mediump float;
            varying vec2 vUV; varying vec4 vColor;
            uniform sampler2D uTex;
            void main() {
                vec4 t = texture2D(uTex, vUV);
                gl_FragColor = vec4(vColor.rgb, vColor.a * t.a);
            }
        """
    }
}
