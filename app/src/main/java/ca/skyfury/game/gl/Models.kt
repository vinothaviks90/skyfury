package ca.skyfury.game.gl

import ca.skyfury.game.sim.Rgb
import kotlin.random.Random

/**
 * Procedural 3D model factory. Every aircraft, enemy, boss and prop is an
 * original design assembled from primitives at load time — forward is -Z,
 * up is +Y, models are sized roughly to their collision radius x2.
 */
object Models {

    private val WHITE = Rgb(1f, 1f, 1f)
    private val GLASS = Rgb(0.35f, 0.85f, 1.0f)
    private val DARK = Rgb(0.16f, 0.17f, 0.22f)
    private val STEEL = Rgb(0.55f, 0.58f, 0.65f)

    fun build(modelId: String, body: Rgb, accent: Rgb): MeshData {
        val b = MeshBuilder()
        when (modelId) {
            // ---------------- player jets ----------------
            "jet_falcon" -> jet(b, body, accent, wingSpan = 4.4f, engines = 1, tailFins = 2, sweep = 18f)
            "jet_thunder" -> jet(b, body, accent, wingSpan = 4.8f, engines = 2, tailFins = 2, sweep = 26f, gunPods = true)
            "jet_phantom" -> jet(b, body, accent, wingSpan = 5.4f, engines = 2, tailFins = 0, sweep = 38f, sleek = true)
            "jet_frost" -> jet(b, body, accent, wingSpan = 5.0f, engines = 2, tailFins = 2, sweep = 22f, crystals = true)
            "jet_titan" -> jet(b, body, accent, wingSpan = 6.4f, engines = 3, tailFins = 2, sweep = 20f, extraWings = true, horns = true)
            "jet_void" -> jet(b, body, accent, wingSpan = 5.8f, engines = 2, tailFins = 3, sweep = 30f, sleek = true, spikes = true)
            "jet_leviathan" -> jet(b, body, accent, wingSpan = 7.6f, engines = 4, tailFins = 2, sweep = 16f, extraWings = true, horns = true, spikes = true)
            "player_tank" -> {
                // battle tank: treads, armoured hull, turret, cannon toward -Z
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 1.7f, 0.55f, 0f); b.box(1.1f, 1.1f, 5.2f, DARK); b.pop()
                    b.push(); b.translate(sx * 1.7f, 0.55f, -2.2f); b.scale(0.55f, 0.55f, 0.55f); b.sphere(1f, STEEL); b.pop()
                    b.push(); b.translate(sx * 1.7f, 0.55f, 2.2f); b.scale(0.55f, 0.55f, 0.55f); b.sphere(1f, STEEL); b.pop()
                }
                b.push(); b.translate(0f, 1.15f, 0f); b.box(3.6f, 1.1f, 5.4f, body); b.pop()
                b.push(); b.translate(0f, 1.45f, -2.3f); b.rotate(16f, 1f, 0f, 0f); b.box(3.2f, 0.9f, 1.5f, body); b.pop()
                b.push(); b.translate(0f, 1.9f, 0.5f); b.cylinder(1.15f, 1.35f, 0.8f, accent); b.pop()
                b.push(); b.translate(0f, 2.35f, 0.4f); b.scale(0.6f, 0.35f, 0.6f); b.sphere(1f, GLASS); b.pop()
                b.push(); b.translate(0f, 2.05f, -1.2f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.16f, 0.20f, 3.4f, DARK); b.pop()
                b.push(); b.translate(0f, 2.05f, -3.1f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.25f, 0.25f, 0.5f, STEEL); b.pop()
                b.push(); b.translate(0f, 1.75f, 2.4f); b.box(2.6f, 0.7f, 0.9f, accent); b.pop()
            }
            // ---------------- tier 1 ----------------
            "enemy_interceptor" -> {
                dart(b, body, accent, 1.5f)
            }
            "enemy_drone" -> {
                b.push(); b.scale(1f, 0.55f, 1f); b.sphere(1.1f, body); b.pop()
                b.push(); b.translate(0f, 0.1f, 0f); b.scale(0.5f, 0.3f, 0.5f); b.sphere(1f, accent); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 1.3f, 0f, 0f); b.rotate(90f, 0f, 0f, 1f); b.cone(0.32f, 0.8f, DARK, 6); b.pop()
                }
            }
            "enemy_swarm" -> dart(b, body, accent, 0.95f)
            "enemy_bomber" -> {
                b.push(); b.scale(1.1f, 0.8f, 2.2f); b.sphere(1.15f, body); b.pop()
                b.box(5.2f, 0.28f, 1.5f, body)
                b.push(); b.translate(0f, 0.2f, -0.6f); b.scale(0.45f, 0.35f, 0.7f); b.sphere(1f, GLASS); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 1.9f, -0.5f, 0.6f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.34f, 0.34f, 1.6f, DARK); b.pop()
                }
                b.push(); b.translate(0f, 0.5f, 2.2f); b.box(2.6f, 1.1f, 0.25f, accent); b.pop()
            }
            "enemy_flytank" -> tank(b, body, accent, fly = true)
            "enemy_groundtank" -> groundTank(b, body, accent, heavy = false)
            "enemy_heavytank" -> groundTank(b, body, accent, heavy = true)
            "enemy_siegetank" -> groundTank(b, body, accent, heavy = true)
            // ---------------- tier 2 ----------------
            "enemy_gunship" -> {
                b.push(); b.scale(1.25f, 0.9f, 2.4f); b.sphere(1.5f, body); b.pop()
                b.box(6.4f, 0.4f, 2.0f, body)
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 2.6f, -0.4f, -0.8f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.3f, 0.36f, 2.2f, DARK); b.pop()
                    b.push(); b.translate(sx * 1.1f, 0.75f, 0.4f); b.sphere(0.42f, accent); b.pop()
                }
                b.push(); b.translate(0f, -0.7f, -1.2f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.22f, 0.28f, 1.8f, STEEL); b.pop()
                b.push(); b.translate(0f, 0.3f, -0.9f); b.scale(0.5f, 0.35f, 0.8f); b.sphere(1f, GLASS); b.pop()
            }
            "enemy_spacejet" -> jet(b, body, accent, wingSpan = 4.6f, engines = 2, tailFins = 2, sweep = 30f, enemy = true)
            "enemy_shieldfighter" -> {
                dart(b, body, accent, 1.6f)
                b.push(); b.translate(0f, 0f, -0.4f); b.scale(1.5f, 1.1f, 1.5f); b.sphere(1.35f, Rgb(0.4f, 0.8f, 1.0f)); b.pop()
            }
            "enemy_carrier" -> {
                b.box(3.4f, 1.6f, 7.2f, body)
                b.push(); b.translate(0f, 1.1f, 0f); b.box(2.0f, 0.7f, 4.6f, DARK); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 2.3f, 0f, 0.8f); b.box(1.1f, 1.1f, 4.2f, body); b.pop()
                    b.push(); b.translate(sx * 2.3f, 0f, -2.4f); b.sphere(0.5f, accent); b.pop()
                }
                b.push(); b.translate(0f, 0f, -3.9f); b.rotate(-90f, 1f, 0f, 0f); b.cone(0.9f, 1.2f, accent); b.pop()
            }
            "enemy_robotank" -> tank(b, body, accent, fly = false, robot = true)
            // ---------------- tier 3 ----------------
            "enemy_dragon" -> dragon(b, body, accent)
            "enemy_destroyer" -> {
                b.push(); b.scale(1.4f, 0.8f, 2.6f); b.sphere(2.2f, body); b.pop()
                for (i in 0..2) {
                    val z = -2.6f + i * 2.4f
                    val span = 9.5f - i * 1.6f
                    b.push(); b.translate(0f, 0.2f - i * 0.15f, z); b.box(span, 0.35f, 1.7f, body); b.pop()
                }
                b.push(); b.translate(0f, 0.6f, -1.4f); b.scale(0.6f, 0.4f, 1f); b.sphere(1.2f, GLASS); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 3.6f, -0.5f, 1.8f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.4f, 0.5f, 2.6f, DARK); b.pop()
                }
                b.push(); b.translate(0f, -0.4f, -2.2f); b.sphere(0.8f, accent); b.pop()
            }
            "enemy_fortress" -> {
                b.box(7.5f, 2.6f, 6.5f, body)
                b.push(); b.translate(0f, 1.9f, 0f); b.box(5.2f, 1.3f, 4.4f, DARK); b.pop()
                for (sx in intArrayOf(-1, 1)) for (sz in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 3.1f, 1.5f, sz * 2.4f); b.cylinder(0.55f, 0.7f, 1.1f, STEEL); b.pop()
                    b.push(); b.translate(sx * 3.1f, 2.2f, sz * 2.4f - 0.5f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.16f, 0.16f, 1.6f, DARK); b.pop()
                }
                b.push(); b.translate(0f, 0f, -3.4f); b.sphere(1.0f, accent); b.pop()
                b.box(10.5f, 0.5f, 2.4f, body)
            }
            "enemy_predator" -> {
                b.push(); b.scale(1.2f, 1f, 1.5f); b.sphere(2.0f, body); b.pop()
                b.push(); b.translate(0f, 0.4f, -1.8f); b.sphere(0.55f, accent); b.pop()
                b.push(); b.translate(0.8f, 0.3f, -1.6f); b.sphere(0.3f, Rgb(1f, 0.3f, 0.3f)); b.pop()
                b.push(); b.translate(-0.8f, 0.3f, -1.6f); b.sphere(0.3f, Rgb(1f, 0.3f, 0.3f)); b.pop()
                // tentacles: chained cones trailing behind
                for (k in 0 until 5) {
                    val ang = (k - 2) * 0.5f
                    var x = kotlin.math.sin(ang) * 1.2f
                    var y = -0.6f + (k % 2) * 0.5f
                    var z = 1.6f
                    for (s in 0 until 3) {
                        b.push(); b.translate(x, y, z); b.rotate(90f + s * 14f, 1f, 0f, 0f)
                        b.cone(0.34f - s * 0.08f, 1.5f, if (s == 2) accent else body, 6); b.pop()
                        x += kotlin.math.sin(ang) * 0.5f; z += 1.3f; y -= 0.25f
                    }
                }
            }
            "enemy_biomech" -> {
                b.push(); b.scale(1.5f, 1f, 2.2f); b.sphere(2.3f, body); b.pop()
                b.push(); b.translate(0f, 0.2f, -3.4f); b.rotate(-90f, 1f, 0f, 0f); b.cone(1.1f, 2.6f, DARK); b.pop()
                b.push(); b.translate(0f, 0.5f, -1.6f); b.sphere(0.9f, accent); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 3.4f, 0f, 0.4f); b.rotate(0f, 0f, 0f, 1f); b.box(2.6f, 0.4f, 3.4f, body); b.pop()
                    b.push(); b.translate(sx * 4.4f, -0.3f, -0.6f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.34f, 0.44f, 2.2f, DARK); b.pop()
                    // claw arms
                    b.push(); b.translate(sx * 2.8f, -0.8f, -2.4f); b.rotate(-60f, 1f, 0f, 0f); b.cone(0.3f, 1.8f, STEEL, 6); b.pop()
                }
            }
            // ---------------- bosses ----------------
            "boss_mothership" -> {
                b.push(); b.scale(1f, 0.32f, 1f); b.sphere(9f, body, 9, 18); b.pop()
                b.push(); b.translate(0f, 1.6f, 0f); b.scale(1f, 0.6f, 1f); b.sphere(4.2f, DARK, 8, 14); b.pop()
                b.push(); b.translate(0f, -1.2f, 0f); b.sphere(2.2f, accent); b.pop()
                for (i in 0 until 6) {
                    val a = i * 60f
                    b.push(); b.rotate(a, 0f, 1f, 0f); b.translate(7.6f, -0.6f, 0f); b.sphere(0.85f, accent); b.pop()
                }
                b.push(); b.translate(0f, 0f, -8.6f); b.rotate(-90f, 1f, 0f, 0f); b.cone(1.6f, 2.4f, DARK); b.pop()
            }
            "boss_planetkiller" -> {
                b.box(6.5f, 3.4f, 13f, body)
                b.push(); b.translate(0f, 0f, -8.2f); b.rotate(-90f, 1f, 0f, 0f); b.cone(2.6f, 4.4f, DARK); b.pop()
                b.push(); b.translate(0f, -0.6f, -4.5f); b.sphere(2.0f, accent); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 5.4f, 0f, 1.5f); b.box(4.4f, 0.7f, 7.5f, body); b.pop()
                    b.push(); b.translate(sx * 5.4f, -0.8f, -2.2f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.5f, 0.6f, 3.2f, DARK); b.pop()
                }
                b.push(); b.translate(0f, 2.4f, 2.5f); b.box(3.4f, 1.6f, 3.4f, DARK); b.pop()
                b.push(); b.translate(0f, 2.4f, 0.6f); b.sphere(0.8f, accent); b.pop()
            }
            "boss_mech" -> {
                b.push(); b.scale(1.3f, 1.1f, 1.6f); b.sphere(3.6f, body); b.pop()
                b.push(); b.translate(0f, 1.2f, -3.4f); b.box(3.4f, 2.2f, 2.6f, DARK); b.pop()
                b.push(); b.translate(0.9f, 1.4f, -4.6f); b.sphere(0.55f, Rgb(1f, 0.25f, 0.25f)); b.pop()
                b.push(); b.translate(-0.9f, 1.4f, -4.6f); b.sphere(0.55f, Rgb(1f, 0.25f, 0.25f)); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    // segmented arms with cannon hands
                    b.push(); b.translate(sx * 4.6f, 0.6f, -1f); b.rotate(90f, 0f, 0f, 1f); b.cylinder(0.8f, 1f, 3.4f, STEEL); b.pop()
                    b.push(); b.translate(sx * 6.6f, 0.2f, -1.6f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.55f, 0.7f, 3.4f, DARK); b.pop()
                    b.push(); b.translate(sx * 3.4f, -1.6f, 1.8f); b.rotate(50f, 1f, 0f, 0f); b.cone(0.5f, 3.2f, STEEL, 6); b.pop()
                }
                b.push(); b.translate(0f, -0.4f, -2.4f); b.sphere(1.5f, accent); b.pop()
            }
            "boss_leviathan" -> {
                var z = -6f
                for (i in 0 until 5) {
                    val r = 3.4f - i * 0.35f
                    b.push(); b.translate(0f, kotlin.math.sin(i * 1.2f) * 0.7f, z); b.scale(1.15f, 0.95f, 1.25f); b.sphere(r, if (i == 0) DARK else body); b.pop()
                    z += 3.1f
                }
                b.push(); b.translate(0f, 0.6f, -7.6f); b.sphere(0.7f, Rgb(1f, 0.3f, 0.3f)); b.pop()
                b.push(); b.translate(1.4f, 0.9f, -7.2f); b.sphere(0.45f, Rgb(1f, 0.3f, 0.3f)); b.pop()
                b.push(); b.translate(-1.4f, 0.9f, -7.2f); b.sphere(0.45f, Rgb(1f, 0.3f, 0.3f)); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 3.8f, 0.8f, -2f); b.rotate(sx * -24f, 0f, 0f, 1f); b.box(3.6f, 0.35f, 2.2f, accent); b.pop()
                    b.push(); b.translate(sx * 3.2f, 0.4f, 4.5f); b.rotate(sx * -18f, 0f, 0f, 1f); b.box(3f, 0.3f, 1.8f, body); b.pop()
                }
                b.push(); b.translate(0f, 0f, 9.6f); b.rotate(90f, 1f, 0f, 0f); b.cone(1.4f, 3.6f, accent, 7); b.pop()
            }
            "boss_final" -> {
                b.push(); b.scale(1f, 0.4f, 1f); b.sphere(10.5f, body, 9, 18); b.pop()
                b.push(); b.translate(0f, 2.2f, 0f); b.scale(1f, 0.65f, 1f); b.sphere(5f, DARK, 8, 14); b.pop()
                b.push(); b.translate(0f, 0f, -6.5f); b.sphere(2.6f, accent); b.pop()
                for (i in 0 until 8) {
                    val a = i * 45f
                    b.push(); b.rotate(a, 0f, 1f, 0f); b.translate(9.2f, -0.8f, 0f); b.rotate(90f, 0f, 0f, 1f); b.cone(0.8f, 3.4f, STEEL, 6); b.pop()
                }
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 6.5f, 1.8f, 2.5f); b.rotate(-90f, 1f, 0f, 0f); b.cone(1.2f, 4.5f, accent, 7); b.pop()
                }
            }
            // ---------------- props ----------------
            "pickup" -> {
                b.push(); b.rotate(45f, 0f, 1f, 0f); b.box(0.95f, 0.95f, 0.95f, WHITE); b.pop()
                b.sphere(0.34f, WHITE, 6, 8)
            }
            "mountain" -> {
                // rocky peak cluster with a snow cap (base at y=0, apex up)
                b.cone(17f, 40f, Rgb(0.36f, 0.38f, 0.45f), 9)
                b.push(); b.translate(13f, 0f, 5f); b.cone(10f, 24f, Rgb(0.32f, 0.34f, 0.42f), 8); b.pop()
                b.push(); b.translate(-12f, 0f, -4f); b.cone(9f, 20f, Rgb(0.40f, 0.42f, 0.50f), 8); b.pop()
                b.push(); b.translate(0f, 29f, 0f); b.cone(6.2f, 11f, Rgb(0.95f, 0.97f, 1f), 9); b.pop()
            }
            "hill" -> {
                b.push(); b.scale(1f, 0.26f, 1f); b.sphere(11f, Rgb(0.30f, 0.52f, 0.28f), 6, 10); b.pop()
            }
            "coin" -> {
                // standing gold disc (spun around Y by the pickup draw)
                b.push(); b.rotate(90f, 1f, 0f, 0f); b.cylinder(0.85f, 0.85f, 0.18f, WHITE, 14); b.pop()
                b.push(); b.rotate(90f, 1f, 0f, 0f); b.cylinder(0.5f, 0.5f, 0.24f, Rgb(1f, 0.8f, 0.25f), 10); b.pop()
            }
            "bullet" -> {
                b.push(); b.scale(0.16f, 0.16f, 0.62f); b.sphere(1f, WHITE, 5, 7); b.pop()
            }
            "cloud" -> {
                val rnd = Random(7)
                for (i in 0 until 5) {
                    b.push()
                    b.translate((rnd.nextFloat() - 0.5f) * 7f, (rnd.nextFloat() - 0.5f) * 1.6f, (rnd.nextFloat() - 0.5f) * 4f)
                    b.scale(1.4f, 0.55f, 1f)
                    b.sphere(2.2f + rnd.nextFloat() * 1.6f, WHITE, 6, 8)
                    b.pop()
                }
            }
            "asteroid" -> {
                b.push(); b.scale(1.2f, 0.9f, 1f); b.sphere(2.4f, Rgb(0.42f, 0.38f, 0.36f), 4, 6); b.pop()
                b.push(); b.translate(1.2f, 0.8f, 0.6f); b.sphere(0.9f, Rgb(0.35f, 0.32f, 0.3f), 4, 6); b.pop()
            }
            "iceshard" -> {
                b.push(); b.rotate(180f, 1f, 0f, 0f); b.cone(1.5f, 6.5f, Rgb(0.65f, 0.85f, 1f), 6); b.pop()
                b.push(); b.translate(2.6f, 0f, 1f); b.rotate(160f, 1f, 0f, 0f); b.cone(1f, 4.2f, Rgb(0.55f, 0.78f, 0.95f), 6); b.pop()
            }
            "planet_a" -> b.sphere(26f, Rgb(0.2f, 0.55f, 0.6f), 10, 14)
            "planet_b" -> {
                b.sphere(19f, Rgb(0.75f, 0.45f, 0.25f), 10, 14)
                b.push(); b.rotate(90f, 1f, 0f, 0f); b.scale(1f, 1f, 0.12f); b.cylinder(30f, 30f, 1.2f, Rgb(0.85f, 0.65f, 0.4f), 24); b.pop()
            }
            "building" -> building(b, 3)
            "building2" -> building(b, 11)
            "building3" -> building(b, 27)
            else -> dart(b, body, accent, 1.4f)
        }
        return b.build()
    }

    private fun building(b: MeshBuilder, seed: Int) {
        val rnd = Random(seed)
        val h = 16f + rnd.nextFloat() * 16f
        b.push(); b.translate(0f, h / 2f, 0f); b.box(7f, h, 7f, Rgb(0.13f, 0.14f, 0.2f)); b.pop()
        b.push(); b.translate(0f, h + 0.5f, 0f); b.box(4.5f, 1f, 4.5f, Rgb(0.2f, 0.21f, 0.28f)); b.pop()
        // lit windows: thin bright boxes proud of the -Z and +X faces
        val winCols = arrayOf(Rgb(1f, 0.78f, 0.42f), Rgb(0.65f, 0.85f, 1f), Rgb(1f, 0.95f, 0.8f))
        for (row in 0 until (h / 2.2f).toInt()) {
            for (col in 0 until 3) {
                if (rnd.nextFloat() < 0.45f) {
                    val c = winCols[rnd.nextInt(winCols.size)]
                    b.push(); b.translate(-2.1f + col * 2.1f, 2f + row * 2.2f, -3.56f); b.box(1.1f, 1.2f, 0.1f, c); b.pop()
                }
                if (rnd.nextFloat() < 0.35f) {
                    val c = winCols[rnd.nextInt(winCols.size)]
                    b.push(); b.translate(3.56f, 2f + row * 2.2f, -2.1f + col * 2.1f); b.box(0.1f, 1.2f, 1.1f, c); b.pop()
                }
            }
        }
    }

    private fun dart(b: MeshBuilder, body: Rgb, accent: Rgb, s: Float) {
        b.push(); b.scale(0.62f * s, 0.5f * s, 1.5f * s); b.sphere(1.1f, body); b.pop()
        b.push(); b.translate(0f, 0f, -1.8f * s); b.rotate(-90f, 1f, 0f, 0f); b.cone(0.5f * s, 1.1f * s, accent); b.pop()
        b.push(); b.rotate(14f, 0f, 0f, 1f); b.box(2.9f * s, 0.16f * s, 1f * s, body); b.pop()
        b.push(); b.translate(0f, 0.3f * s, 1.2f * s); b.box(0.18f * s, 0.8f * s, 0.7f * s, accent); b.pop()
        b.push(); b.translate(0f, 0.1f * s, -0.4f * s); b.scale(0.4f, 0.3f, 0.5f); b.sphere(s, GLASS); b.pop()
    }

    /** Ground tank: treads on the floor, armoured hull and turret above —
     *  built at the same ride height as the player's battle tank. */
    private fun groundTank(b: MeshBuilder, body: Rgb, accent: Rgb, heavy: Boolean) {
        for (sx in intArrayOf(-1, 1)) {
            b.push(); b.translate(sx * 1.7f, 0.55f, 0f); b.box(1.1f, 1.1f, 5.2f, DARK); b.pop()
            b.push(); b.translate(sx * 1.7f, 0.55f, -2.2f); b.scale(0.55f, 0.55f, 0.55f); b.sphere(1f, STEEL); b.pop()
            b.push(); b.translate(sx * 1.7f, 0.55f, 2.2f); b.scale(0.55f, 0.55f, 0.55f); b.sphere(1f, STEEL); b.pop()
        }
        b.push(); b.translate(0f, 1.3f, 0f); tank(b, body, accent, fly = false); b.pop()
        if (heavy) {
            for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * 2.15f, 1.3f, 0f); b.box(0.5f, 1.4f, 4.6f, STEEL); b.pop()
                b.push(); b.translate(sx * 0.55f, 2.6f, -1.1f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.13f, 0.13f, 2f, STEEL); b.pop()
            }
        }
    }

    private fun tank(b: MeshBuilder, body: Rgb, accent: Rgb, fly: Boolean, robot: Boolean = false) {
        b.box(3.4f, 1.1f, 4.4f, body)
        b.push(); b.translate(0f, 0.8f, 0.2f); b.cylinder(0.85f, 1.05f, 0.8f, DARK); b.pop()
        b.push(); b.translate(0f, 0.95f, -1.1f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.17f, 0.17f, 2.3f, STEEL); b.pop()
        b.push(); b.translate(0.5f, 0.95f, -1.1f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.13f, 0.13f, 2f, STEEL); b.pop()
        if (robot) {
            for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * 2f, -0.5f, 0.6f); b.rotate(35f, 1f, 0f, 0f); b.box(0.5f, 0.5f, 2.6f, STEEL); b.pop()
                b.push(); b.translate(sx * 2f, -0.5f, -1.4f); b.rotate(-35f, 1f, 0f, 0f); b.box(0.5f, 0.5f, 2.6f, STEEL); b.pop()
            }
        }
        if (fly) {
            b.box(6.6f, 0.3f, 1.8f, body)
            for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * 3f, -0.3f, 0.8f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.3f, 0.3f, 1.1f, DARK); b.pop()
            }
        }
        b.push(); b.translate(0f, 0.2f, -2.3f); b.sphere(0.42f, accent); b.pop()
    }

    private fun dragon(b: MeshBuilder, body: Rgb, accent: Rgb) {
        // segmented body curling back, horned head forward
        var z = -2.6f
        for (i in 0 until 4) {
            val r = 1.25f - i * 0.16f
            b.push(); b.translate(kotlin.math.sin(i * 0.9f) * 0.8f, kotlin.math.cos(i * 0.7f) * 0.4f, z)
            b.scale(1f, 0.85f, 1.3f); b.sphere(r, body); b.pop()
            z += 1.7f
        }
        b.push(); b.translate(0f, 0.3f, -3.4f); b.box(1.5f, 1.1f, 2.2f, DARK); b.pop()
        b.push(); b.translate(0.45f, 0.75f, -3.2f); b.sphere(0.24f, Rgb(1f, 0.85f, 0.2f)); b.pop()
        b.push(); b.translate(-0.45f, 0.75f, -3.2f); b.sphere(0.24f, Rgb(1f, 0.85f, 0.2f)); b.pop()
        for (sx in intArrayOf(-1, 1)) {
            b.push(); b.translate(sx * 0.7f, 1.1f, -2.8f); b.rotate(sx * -30f, 0f, 0f, 1f); b.cone(0.26f, 1.7f, accent, 6); b.pop()
            // bat wings
            b.push(); b.translate(sx * 2.6f, 0.7f, -0.6f); b.rotate(sx * 10f, 0f, 0f, 1f); b.box(4.6f, 0.16f, 2.4f, accent); b.pop()
            b.push(); b.translate(sx * 2.2f, 0.5f, 1.6f); b.box(3.4f, 0.14f, 1.6f, body); b.pop()
        }
        b.push(); b.translate(0f, 0f, 4.6f); b.rotate(90f, 1f, 0f, 0f); b.cone(0.5f, 2.2f, accent, 6); b.pop()
    }

    private fun jet(
        b: MeshBuilder, body: Rgb, accent: Rgb,
        wingSpan: Float, engines: Int, tailFins: Int, sweep: Float,
        enemy: Boolean = false, sleek: Boolean = false, gunPods: Boolean = false,
        crystals: Boolean = false, extraWings: Boolean = false, horns: Boolean = false,
        spikes: Boolean = false
    ) {
        val dir = if (enemy) 1f else 1f // models all face -Z; renderer rotates enemies 180°
        // fuselage: tapered body + nose cone
        b.push(); b.scale(0.58f, 0.5f, 1.9f); b.sphere(1.15f, body); b.pop()
        b.push(); b.translate(0f, 0f, -2.15f); b.rotate(-90f, 1f, 0f, 0f); b.cone(if (sleek) 0.42f else 0.55f, 1.5f, body); b.pop()
        // canopy
        b.push(); b.translate(0f, 0.42f, -0.7f); b.scale(0.42f, 0.3f, 0.85f); b.sphere(1f, GLASS); b.pop()
        // main wings (swept)
        for (sx in intArrayOf(-1, 1)) {
            b.push(); b.translate(sx * wingSpan / 4f, -0.08f, 0.55f); b.rotate(sx * sweep * 0.35f, 0f, 1f, 0f)
            b.box(wingSpan / 2f, 0.14f, 1.5f, body); b.pop()
            b.push(); b.translate(sx * (wingSpan / 2f - 0.1f), 0.12f, 0.55f + sweep * 0.02f); b.box(0.16f, 0.55f, 0.9f, accent); b.pop()
            if (gunPods) {
                b.push(); b.translate(sx * wingSpan / 3.4f, -0.2f, -0.5f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.13f, 0.16f, 1.5f, DARK); b.pop()
            }
            if (spikes) {
                b.push(); b.translate(sx * wingSpan / 3f, 0.3f, 1.1f); b.cone(0.2f, 1.2f, accent, 6); b.pop()
            }
        }
        if (extraWings) {
            for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * wingSpan / 5f, 0.15f, 1.6f); b.rotate(sx * 12f, 0f, 1f, 0f)
                b.box(wingSpan / 2.6f, 0.12f, 1.1f, accent); b.pop()
            }
        }
        if (crystals) {
            for (i in -1..1) {
                b.push(); b.translate(i * 0.55f, 0.65f, 0.9f - kotlin.math.abs(i) * 0.3f); b.cone(0.22f, 1.1f - kotlin.math.abs(i) * 0.25f, Rgb(0.6f, 0.88f, 1f), 5); b.pop()
            }
        }
        if (horns) {
            for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * 0.8f, 0.55f, 1.7f); b.rotate(sx * -18f, 0f, 0f, 1f); b.cone(0.18f, 1.5f, accent, 6); b.pop()
            }
        }
        // tail fins
        when (tailFins) {
            2 -> for (sx in intArrayOf(-1, 1)) {
                b.push(); b.translate(sx * 0.62f, 0.5f, 1.85f); b.rotate(sx * 14f, 0f, 0f, 1f); b.box(0.14f, 1f, 1f, accent); b.pop()
            }
            3 -> {
                b.push(); b.translate(0f, 0.6f, 1.85f); b.box(0.14f, 1.15f, 1f, accent); b.pop()
                for (sx in intArrayOf(-1, 1)) {
                    b.push(); b.translate(sx * 0.85f, 0.1f, 1.9f); b.box(1f, 0.13f, 0.9f, body); b.pop()
                }
            }
        }
        // engines: cylinders at the rear with glowing exhaust discs
        val engineXs = when (engines) {
            1 -> listOf(0f)
            2 -> listOf(-0.55f, 0.55f)
            3 -> listOf(-0.8f, 0f, 0.8f)
            else -> listOf(-1.15f, -0.4f, 0.4f, 1.15f)
        }
        for (ex in engineXs) {
            b.push(); b.translate(ex, 0f, 1.95f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.3f, 0.36f, 0.8f, DARK); b.pop()
            b.push(); b.translate(ex, 0f, 2.38f); b.rotate(90f, 1f, 0f, 0f); b.cylinder(0.24f, 0.24f, 0.06f, accent, 8); b.pop()
        }
        // nose guns
        for (sx in intArrayOf(-1, 1)) {
            b.push(); b.translate(sx * 0.42f, -0.18f, -1.9f); b.rotate(-90f, 1f, 0f, 0f); b.cylinder(0.07f, 0.07f, 0.9f, STEEL); b.pop()
        }
    }
}
