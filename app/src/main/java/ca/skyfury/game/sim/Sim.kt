package ca.skyfury.game.sim

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * SKYFURY simulation core.
 *
 * Pure Kotlin (no Android imports) so every gameplay rule is unit-testable on
 * the JVM. The renderer reads entity state each frame; the UI reads
 * [HudSnapshot]. All frequently spawned objects (enemies, bullets, pickups)
 * live in fixed pools — nothing is allocated per shot.
 *
 * Free-roam arena: the player has a position (px, py, pz) and a heading
 * (0 = facing -Z; forward = (sin h, -cos h)) inside a circular arena of
 * radius [ARENA_R]. Enemies spawn around the player and steer toward them
 * in full 3D. The player picks a jet (flies, altitude 3..42) or the battle
 * tank (ground-bound) in the hangar — same sim, different handling.
 */

class V3(var x: Float = 0f, var y: Float = 0f, var z: Float = 0f) {
    fun set(nx: Float, ny: Float, nz: Float) { x = nx; y = ny; z = nz }
}

enum class SimMode { CAMPAIGN, ENDLESS }
enum class RunState { RUNNING, VICTORY, DEFEAT }

sealed class SimEvent {
    data class Explosion(val x: Float, val y: Float, val z: Float, val big: Boolean, val color: Rgb) : SimEvent()
    data class Muzzle(val x: Float, val y: Float, val z: Float, val color: Rgb) : SimEvent()
    data class Spark(val x: Float, val y: Float, val z: Float, val color: Rgb) : SimEvent()
    data class Shockwave(val x: Float, val y: Float, val z: Float, val radius: Float, val color: Rgb) : SimEvent()
    data class Lightning(val points: List<V3>) : SimEvent()
    data class Beam(val x: Float, val y: Float, val z: Float) : SimEvent()
    object PlayerHit : SimEvent()
    object PlayerDeath : SimEvent()
    object Dash : SimEvent()
    data class PickupCollected(val kind: PickupKind, val x: Float, val y: Float, val z: Float) : SimEvent()
    data class SpecialFired(val kind: SpecialKind) : SimEvent()
    data class BossSpawned(val name: String) : SimEvent()
    data class BossPhase(val phase: Int, val name: String) : SimEvent()
    object BossDefeated : SimEvent()
    data class WaveStarted(val wave: Int) : SimEvent()
    data class Announce(val text: String) : SimEvent()
}

class Enemy {
    var def: EnemyDef = Enemies.ALL[0]
    var active = false
    var x = 0f; var y = 0f; var z = 0f
    var evx = 0f; var evy = 0f; var evz = 0f // tracked velocity (aim-assist lead)
    var hp = 0f; var maxHp = 0f
    var shieldHp = 0f; var maxShield = 0f
    var state = 0 // 0 ENTER, 1 ENGAGE, 2 EVADE
    var heading = 0f // facing; forward = (sin h, -cos h)
    var t = 0f
    var seed = 0f
    var baseX = 0f; var baseY = 0f
    var fireTimer = 0f
    var spawnTimer = 0f
    var frozenTimer = 0f; var stunTimer = 0f
    var elite = false
    var phase = 0
    var hitFlash = 0f
    var entered = false
    val isBoss get() = def.tier == EnemyTier.BOSS
}

class Bullet {
    var active = false
    var friendly = true
    var x = 0f; var y = 0f; var z = 0f
    var vx = 0f; var vy = 0f; var vz = 0f
    var damage = 0f
    var homing = false
    var radius = 0.55f
    var life = 0f
    var size = 1f
    var chill = false
    var color: Rgb = Palette.CYAN
    var target: Enemy? = null
}

class Pickup {
    var active = false
    var kind: PickupKind = PickupKind.REPAIR
    var x = 0f; var y = 0f; var z = 0f
    var t = 0f
}

data class RunSummary(
    val score: Long, val wave: Int, val level: Int, val endless: Boolean,
    val kills: Int, val creditsEarned: Int, val tokensEarned: Int,
    val bossKills: Int, val bestCombo: Int, val accuracy: Int,
    val victory: Boolean, val news: List<String>, val coinsCollected: Int = 0
)

data class HudSnapshot(
    val state: RunState, val score: Long, val combo: Int, val multiplier100: Int,
    val hpFrac: Float, val shieldFrac: Float, val energy: Float,
    val wave: Int, val wavesTotal: Int, val endless: Boolean,
    val bossName: String?, val bossHpFrac: Float,
    val nitroCdFrac: Float, val specialKind: SpecialKind, val specialCdFrac: Float,
    val dashCdFrac: Float, val weaponTier: Int, val announce: String, val enemiesLeft: Int,
    val coins: Int = 0
)

class Sim(
    val profile: Profile,
    private val random: Random = Random.Default,
    private val todayEpochDay: Long = 0L
) {
    companion object {
        const val WORLD_SCROLL = 12f
        const val MAX_ENERGY = 100f
        /** Primary ammunition is unlimited by design; this value never changes. */
        const val PRIMARY_AMMO = Int.MAX_VALUE
        const val PLAYER_RADIUS = 1.5f
        const val BOUND_X = 24f
        const val BOUND_Y_MIN = 3f
        const val BOUND_Y_MAX = 28f
        const val ARENA_R = 340f
        const val ALT_MIN = 3f
        const val ALT_MAX = 42f
        const val TANK_Y = 2.2f
        const val COIN_VALUE = 10 // credits paid per collected sky coin
    }

    var mode: SimMode = SimMode.CAMPAIGN
        private set
    var levelNumber: Int = 1
        private set
    var state: RunState = RunState.RUNNING
        private set
    val score = ScoreKeeper()

    // --- player ---
    var aircraft: AircraftDef = Aircraft.def(profile.selectedAircraft)
        private set
    var px = 0f; var py = 12f; var pz = 0f
    var heading = 0f          // facing; forward = (sin h, -cos h)
    var headingTarget = 0f
    var altTarget = 12f
    var pvx = 0f; var pvz = 0f // velocity (for enemy aim lead)
    var bank = 0f
    val fwdX get() = sin(heading)
    val fwdZ get() = -cos(heading)
    val rightX get() = cos(heading)
    val rightZ get() = sin(heading)
    var pMaxHp = 1f; var pHp = 1f
    var pMaxShield = 1f; var pShield = 1f
    private var shieldRegenTimer = 0f
    private var invulnTimer = 0f
    private var invincibleTimer = 0f
    private var deathTimer = -1f
    var energy = 40f
    var fireHeld = false
    var autoFire = true
    private var fireTimer = 0f
    var weaponTier = 1
    private var rapidTimer = 0f
    private var dashTimer = 0f
    private var dashCooldown = 0f
    private var dashDir = 0f
    var boostHeld = false
    var scrollZ = 0f
    var timeSec = 0f
    var shake = 0f

    // specials
    var specialB: SpecialKind = SpecialKind.HOMING
    private val cooldowns = mutableMapOf<SpecialKind, Float>()
    private var pendingOrbital: Float = -1f
    private var orbitalX = 0f; private var orbitalY = 0f; private var orbitalZ = 0f

    // --- entities (pools) ---
    val enemies = Array(150) { Enemy() }
    val bullets = Array(420) { Bullet() }
    val enemyBullets = Array(320) { Bullet() }
    val pickups = Array(64) { Pickup() }
    val events = ArrayList<SimEvent>(64)

    // --- director ---
    var wave = 0
        private set
    var wavesTotal = 0
        private set
    /** x/y are formation offsets around a spawn centre placed at [bearing]/[dist] from the player. */
    private data class SpawnItem(var atTime: Float, val defId: String, val bearing: Float, val dist: Float, val x: Float, val y: Float, val elite: Boolean)
    private val spawnQueue = ArrayList<SpawnItem>()
    private var waveTime = 0f
    private var betweenWaves = 0f
    private var bossSpawnedThisLevel = false
    var boss: Enemy? = null
        private set
    private var runBossKills = 0
    private var tokensEarned = 0
    var runCoins = 0
        private set
    private var finalized = false
    var summary: RunSummary? = null
        private set
    private var announceText = ""
    private var announceTimer = 0f
    private var endlessBossIdx = 0

    val primaryAmmo: Int get() = PRIMARY_AMMO
    val playerAlive get() = deathTimer < 0f && state == RunState.RUNNING
    val playerExploded: Boolean get() = deathTimer >= 0f
    val invincibleActive: Boolean get() = invincibleTimer > 0f
    val isInvulnerable get() = invulnTimer > 0f || invincibleTimer > 0f || dashTimer > 0f

    // ------------------------------------------------------------------ setup

    fun startCampaign(level: Int) {
        mode = SimMode.CAMPAIGN
        levelNumber = level
        val def = Levels.def(level)
        wavesTotal = def.waves
        resetRun()
        announce(def.name + " — " + def.intro, 4f)
        betweenWaves = 1.2f
    }

    fun startEndless() {
        mode = SimMode.ENDLESS
        levelNumber = 0
        wavesTotal = Int.MAX_VALUE
        resetRun()
        announce("ENDLESS INVASION — survive!", 3.5f)
        betweenWaves = 1.2f
    }

    private fun resetRun() {
        state = RunState.RUNNING
        score.reset()
        aircraft = Aircraft.def(profile.selectedAircraft)
        if (!profile.isUnlocked(aircraft)) aircraft = Aircraft.ALL[0]
        specialB = runCatching { SpecialKind.valueOf(profile.selectedSpecial) }.getOrDefault(aircraft.special)
        if (aircraft.ground) specialB = aircraft.special // the tank always carries its own Siege Barrage
        val hullMul = 1f + profile.upgradeLevel(UpgradeTrack.HULL) * Upgrades.step(UpgradeTrack.HULL)
        val shieldMul = 1f + profile.upgradeLevel(UpgradeTrack.SHIELD) * Upgrades.step(UpgradeTrack.SHIELD)
        pMaxHp = aircraft.hull * hullMul; pHp = pMaxHp
        pMaxShield = aircraft.shield * shieldMul; pShield = pMaxShield
        px = 0f; pz = 0f; heading = 0f; headingTarget = 0f
        py = if (aircraft.ground) TANK_Y else 12f
        altTarget = py
        pvx = 0f; pvz = 0f; bank = 0f
        energy = 40f; weaponTier = 1; rapidTimer = 0f
        fireTimer = 0f; dashTimer = 0f; dashCooldown = 0f
        invulnTimer = 0f; invincibleTimer = 0f; deathTimer = -1f
        shieldRegenTimer = 0f; shake = 0f; timeSec = 0f; scrollZ = 0f
        wave = 0; waveTime = 0f; betweenWaves = 0f
        spawnQueue.clear(); boss = null; bossSpawnedThisLevel = false
        runBossKills = 0; tokensEarned = 0; runCoins = 0; finalized = false; summary = null
        cooldowns.clear(); pendingOrbital = -1f; endlessBossIdx = 0
        for (e in enemies) e.active = false
        for (b in bullets) b.active = false
        for (b in enemyBullets) b.active = false
        for (p in pickups) p.active = false
        events.clear()
    }

    fun pause() { /* state machine is driven by the controller; sim simply is not updated */ }

    // ------------------------------------------------------------------ update

    fun update(dtRaw: Float) {
        if (state != RunState.RUNNING && deathTimer < 0f) return
        val dt = dtRaw.coerceIn(0f, 0.05f)
        timeSec += dt
        score.update(dt)
        if (announceTimer > 0f) { announceTimer -= dt; if (announceTimer <= 0f) announceText = "" }
        if (shake > 0f) shake = maxOf(0f, shake - dt * 2.2f)

        // death cinematic: world keeps moving briefly, then the run finalizes
        if (deathTimer >= 0f) {
            deathTimer += dt
            updateEnemies(dt, passive = true)
            updateBullets(dt)
            if (deathTimer > 1.4f && !finalized) finalizeRun(victory = false)
            return
        }

        updatePlayer(dt)
        director(dt)
        updateEnemies(dt, passive = false)
        updatePlayerFire(dt)
        updateBullets(dt)
        updatePickups(dt)
        updateSpecialTimers(dt)
        checkCollisions()
    }

    /** Wraps an angle to [-PI, PI] for shortest-arc turning. */
    private fun wrapAngle(a: Float): Float {
        var r = a % 6.2831855f
        if (r > 3.1415927f) r -= 6.2831855f
        if (r < -3.1415927f) r += 6.2831855f
        return r
    }

    private fun updatePlayer(dt: Float) {
        val engineMul = 1f + profile.upgradeLevel(UpgradeTrack.ENGINE) * Upgrades.step(UpgradeTrack.ENGINE)
        val ground = aircraft.ground

        // --- steering: turn toward the target heading on the shortest arc
        val turnRate = if (ground) 2.5f else 3.7f
        val dh = wrapAngle(headingTarget - heading)
        val turn = dh.coerceIn(-turnRate * dt, turnRate * dt)
        heading += turn
        val turnPerSec = if (dt > 0f) turn / dt else 0f
        bank += ((turnPerSec * 0.32f).coerceIn(-0.95f, 0.95f) - bank) * minOf(1f, dt * 7f)

        // --- altitude (jets) / ground ride (tank)
        if (ground) {
            altTarget = TANK_Y
            py = TANK_Y
        } else {
            altTarget = altTarget.coerceIn(ALT_MIN, ALT_MAX)
            val climb = 25f * dt
            py += (altTarget - py).coerceIn(-climb, climb)
            py = py.coerceIn(ALT_MIN, ALT_MAX)
        }

        // --- tank field repair: the crew patches the hull back up to 60%
        if (ground && pHp > 0f && pHp < pMaxHp * 0.6f) {
            pHp = minOf(pMaxHp * 0.6f, pHp + 1.4f * dt)
        }

        // --- forward motion (always cruising; BOOST is a throttle burst)
        val boosting = boostHeld && energy > 0.5f
        if (boosting) energy = maxOf(0f, energy - 13f * dt)
        val cruise = aircraft.speed * 1.32f * engineMul * (if (boosting) 1.95f else 1f)
        pvx = fwdX * cruise; pvz = fwdZ * cruise
        px += pvx * dt
        pz += pvz * dt

        // dash: quick sideways burst (along the vehicle's right vector)
        if (dashTimer > 0f) {
            dashTimer -= dt
            px += rightX * dashDir * 110f * dt
            pz += rightZ * dashDir * 110f * dt
        }
        if (dashCooldown > 0f) dashCooldown -= dt

        // arena wall: slide along the boundary circle
        val rr = sqrt(px * px + pz * pz)
        if (rr > ARENA_R) {
            px *= ARENA_R / rr
            pz *= ARENA_R / rr
        }
        scrollZ = -pz // kept for any legacy reader; the world no longer scrolls

        if (invulnTimer > 0f) invulnTimer -= dt
        if (invincibleTimer > 0f) invincibleTimer -= dt
        if (rapidTimer > 0f) rapidTimer -= dt
        energy = minOf(MAX_ENERGY, energy + 2.0f * dt)

        // shield regeneration after 4s without damage
        if (shieldRegenTimer > 0f) shieldRegenTimer -= dt
        else if (pShield < pMaxShield) pShield = minOf(pMaxShield, pShield + pMaxShield * 0.09f * dt)
    }

    fun tryDash(direction: Float) {
        if (!playerAlive || dashCooldown > 0f || direction == 0f) return
        dashTimer = 0.22f
        dashCooldown = 1.6f
        dashDir = if (direction > 0f) 1f else -1f
        headingTarget = heading // cancel turn input so the dash is not fought
        events.add(SimEvent.Dash)
    }

    // ------------------------------------------------------------------ firing

    private fun gunDamage(): Float {
        val upMul = 1f + profile.upgradeLevel(UpgradeTrack.FIREPOWER) * Upgrades.step(UpgradeTrack.FIREPOWER)
        return aircraft.gunDamage * upMul * (1f + (weaponTier - 1) * 0.16f)
    }

    private fun updatePlayerFire(dt: Float) {
        fireTimer -= dt
        val firing = (autoFire || fireHeld) && playerAlive
        if (!firing) { if (fireTimer < 0f) fireTimer = 0f; return }
        val rapidMul = if (rapidTimer > 0f) 1.6f else 1f
        val interval = 1f / (aircraft.fireRate * rapidMul * (1f + (weaponTier - 1) * 0.06f))
        while (fireTimer <= 0f) {
            fireTimer += interval
            fireGuns()
        }
    }

    private fun fireGuns() {
        val dmg = gunDamage()
        val tier = weaponTier
        val shots: List<Pair<Float, Float>> = when (tier) {
            1 -> listOf(0f to 0f)
            2 -> listOf(-0.85f to 0f, 0.85f to 0f)
            3 -> listOf(-0.9f to 0f, 0f to 0f, 0.9f to 0f)
            4 -> listOf(-1.2f to -0.10f, -0.4f to -0.03f, 0.4f to 0.03f, 1.2f to 0.10f)
            else -> listOf(-1.3f to -0.12f, -0.45f to -0.04f, 0f to 0f, 0.45f to 0.04f, 1.3f to 0.12f)
        }
        val noseX = px + fwdX * 2.4f
        val noseZ = pz + fwdZ * 2.4f
        // Aim assist: pitch the guns onto the best target inside the front
        // cone — jets can now shoot DOWN at ground tanks, and the tank's
        // cannon aims UP at aircraft. Without a target, fire flies level.
        var aim: Enemy? = null
        var aimScore = Float.MAX_VALUE
        for (e in enemies) {
            if (!e.active) continue
            val dx = e.x - noseX; val dz = e.z - noseZ
            val f = dx * fwdX + dz * fwdZ
            if (f < 6f || f > 185f) continue
            val perp = abs(dx * rightX + dz * rightZ)
            if (perp > 6f + f * 0.20f) continue
            val s = f + perp * 4f
            if (s < aimScore) { aimScore = s; aim = e }
        }
        for ((ox, ang) in shots) {
            val b = nextBullet(bullets) ?: return
            b.active = true; b.friendly = true
            b.x = noseX + rightX * ox * aircraft.scale; b.y = py - 0.2f; b.z = noseZ + rightZ * ox * aircraft.scale
            val a = aim
            if (a != null) {
                // lead the target by its tracked velocity over the flight time
                val ddx = a.x - b.x; val ddy = a.y - b.y; val ddz = a.z - b.z
                val tof = sqrt(ddx * ddx + ddy * ddy + ddz * ddz) / 95f
                val dx = a.x + a.evx * tof - b.x; val dy = a.y + a.evy * tof - b.y; val dz = a.z + a.evz * tof - b.z
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
                b.vx = dx / len * 95f; b.vy = dy / len * 95f; b.vz = dz / len * 95f
            } else {
                val sa = sin(heading + ang); val ca = -cos(heading + ang)
                b.vx = sa * 95f; b.vy = 0f; b.vz = ca * 95f
            }
            b.damage = dmg; b.homing = false; b.target = null
            b.radius = 0.55f; b.life = 3.2f; b.size = if (tier >= 5 && ox == 0f) 1.5f else 1f
            b.chill = aircraft.id == "frost"
            b.color = aircraft.gunColor
            score.shotsFired += 1
        }
        events.add(SimEvent.Muzzle(noseX, py - 0.4f, noseZ, aircraft.gunColor))
    }

    private fun nextBullet(pool: Array<Bullet>): Bullet? {
        for (b in pool) if (!b.active) return b
        return null
    }

    private fun nextEnemy(): Enemy? {
        for (e in enemies) if (!e.active) return e
        return null
    }

    // ------------------------------------------------------------------ specials

    fun cooldownOf(kind: SpecialKind): Float = cooldowns[kind] ?: 0f
    fun cooldownFrac(kind: SpecialKind): Float {
        val def = Specials.def(kind)
        return (cooldownOf(kind) / def.cooldownSec).coerceIn(0f, 1f)
    }

    fun trySpecial(slotBKind: Boolean): Boolean {
        val kind = if (slotBKind) specialB else SpecialKind.NITROGEN
        if (!playerAlive) return false
        if (kind == SpecialKind.SIEGE_BARRAGE && !aircraft.ground) return false // tank-only ability
        val def = Specials.def(kind)
        if (cooldownOf(kind) > 0f || energy < def.energyCost) return false
        energy -= def.energyCost
        cooldowns[kind] = def.cooldownSec
        events.add(SimEvent.SpecialFired(kind))
        val dmgMul = 1f + profile.upgradeLevel(UpgradeTrack.FIREPOWER) * Upgrades.step(UpgradeTrack.FIREPOWER)
        when (kind) {
            SpecialKind.NITROGEN -> {
                val c = densestCluster()
                aoe(c.x, c.y, c.z, 42f, 135f * dmgMul, freezeSec = 3.5f)
                events.add(SimEvent.Shockwave(c.x, c.y, c.z, 42f, Palette.ICE))
                shake = maxOf(shake, 0.55f)
            }
            SpecialKind.PLASMA_BOMB -> {
                val c = densestCluster()
                aoe(c.x, c.y, c.z, 58f, 330f * dmgMul, freezeSec = 0f)
                events.add(SimEvent.Shockwave(c.x, c.y, c.z, 58f, Palette.PLASMA))
                shake = maxOf(shake, 0.9f)
            }
            SpecialKind.EMP -> {
                for (e in enemies) {
                    if (!e.active) continue
                    val d = dist(e.x, e.y, e.z, px, py, pz)
                    if (d < 85f) {
                        e.shieldHp = 0f
                        e.stunTimer = maxOf(e.stunTimer, 2.5f)
                        damageEnemy(e, 25f * dmgMul, awardScore = true)
                        events.add(SimEvent.Spark(e.x, e.y, e.z, Palette.CYAN))
                    }
                }
                events.add(SimEvent.Shockwave(px, py, pz, 80f, Palette.CYAN))
            }
            SpecialKind.HOMING -> {
                repeat(8) { i ->
                    val b = nextBullet(bullets) ?: return@repeat
                    b.active = true; b.friendly = true; b.homing = true
                    b.x = px + fwdX * 1.5f + rightX * (i - 3.5f) * 0.7f; b.y = py - 0.5f; b.z = pz + fwdZ * 1.5f + rightZ * (i - 3.5f) * 0.7f
                    b.vx = fwdX * 55f + rightX * (i - 3.5f) * 6f; b.vy = -4f; b.vz = fwdZ * 55f + rightZ * (i - 3.5f) * 6f
                    b.damage = 48f * dmgMul; b.radius = 0.7f; b.life = 4.5f; b.size = 1.2f
                    b.chill = false; b.color = Palette.ORANGE; b.target = null
                }
            }
            SpecialKind.LIGHTNING -> {
                val hitSet = HashSet<Enemy>()
                var from = V3(px, py, pz)
                var current: Enemy? = nearestEnemy(px, py, pz, 170f, hitSet)
                val pts = ArrayList<V3>()
                pts.add(V3(px + fwdX * 1.5f, py, pz + fwdZ * 1.5f))
                var dmg = 95f * dmgMul
                var hops = 0
                while (current != null && hops < 6) {
                    hitSet.add(current)
                    pts.add(V3(current.x, current.y, current.z))
                    damageEnemy(current, dmg, awardScore = true)
                    events.add(SimEvent.Spark(current.x, current.y, current.z, Palette.GOLD))
                    from = V3(current.x, current.y, current.z)
                    dmg *= 0.85f; hops += 1
                    current = nearestEnemy(from.x, from.y, from.z, 34f, hitSet)
                }
                if (pts.size > 1) events.add(SimEvent.Lightning(pts))
            }
            SpecialKind.ORBITAL -> {
                val c = densestCluster()
                orbitalX = c.x; orbitalY = c.y; orbitalZ = c.z
                pendingOrbital = 0.6f
            }
            SpecialKind.SIEGE_BARRAGE -> {
                // tank-only: three heavy shell strikes walk across the densest group
                val c = densestCluster()
                aoe(c.x, c.y, c.z, 26f, 190f * dmgMul, freezeSec = 0f)
                aoe(c.x + 14f, c.y, c.z + 10f, 20f, 150f * dmgMul, freezeSec = 0f)
                aoe(c.x - 12f, c.y, c.z - 12f, 20f, 150f * dmgMul, freezeSec = 0f)
                events.add(SimEvent.Shockwave(c.x, c.y, c.z, 30f, Palette.ORANGE))
                events.add(SimEvent.Beam(c.x, c.y, c.z))
                shake = maxOf(shake, 0.8f)
            }
        }
        return true
    }

    private fun updateSpecialTimers(dt: Float) {
        val it = cooldowns.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val v = e.value - dt
            if (v <= 0f) it.remove() else e.setValue(v)
        }
        if (pendingOrbital >= 0f) {
            pendingOrbital -= dt
            if (pendingOrbital < 0f) {
                val dmgMul = 1f + profile.upgradeLevel(UpgradeTrack.FIREPOWER) * Upgrades.step(UpgradeTrack.FIREPOWER)
                aoe(orbitalX, orbitalY, orbitalZ, 21f, 560f * dmgMul, freezeSec = 0f)
                events.add(SimEvent.Beam(orbitalX, orbitalY, orbitalZ))
                events.add(SimEvent.Shockwave(orbitalX, orbitalY, orbitalZ, 21f, Palette.GOLD))
                shake = maxOf(shake, 1f)
            }
        }
    }

    /** Applies area damage; returns how many enemies were hit. */
    fun aoe(x: Float, y: Float, z: Float, radius: Float, damage: Float, freezeSec: Float): Int {
        var hits = 0
        for (e in enemies) {
            if (!e.active) continue
            if (dist(e.x, e.y, e.z, x, y, z) <= radius + e.def.radius) {
                hits += 1
                if (freezeSec > 0f) e.frozenTimer = maxOf(e.frozenTimer, freezeSec)
                damageEnemy(e, damage, awardScore = true)
                events.add(SimEvent.Explosion(e.x, e.y, e.z, false, Palette.ICE))
            }
        }
        return hits
    }

    private fun densestCluster(): V3 {
        var best: Enemy? = null
        var bestCount = -1
        for (e in enemies) {
            if (!e.active) continue
            var count = 0
            for (o in enemies) {
                if (o.active && dist(o.x, o.y, o.z, e.x, e.y, e.z) < 30f) count += 1
            }
            if (count > bestCount) { bestCount = count; best = e }
        }
        val b = best
        return if (b != null) V3(b.x, b.y, b.z) else V3(px + fwdX * 70f, py, pz + fwdZ * 70f)
    }

    private fun nearestEnemy(x: Float, y: Float, z: Float, maxDist: Float, exclude: Set<Enemy>): Enemy? {
        var best: Enemy? = null
        var bd = maxDist
        for (e in enemies) {
            if (!e.active || e in exclude) continue
            val d = dist(e.x, e.y, e.z, x, y, z)
            if (d < bd) { bd = d; best = e }
        }
        return best
    }

    private fun dist(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float): Float {
        val dx = x1 - x2; val dy = y1 - y2; val dz = (z1 - z2) * 0.45f // depth counts less for gameplay ranges
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    // ------------------------------------------------------------------ director

    private fun director(dt: Float) {
        if (betweenWaves > 0f) {
            betweenWaves -= dt
            if (betweenWaves <= 0f) startNextWave()
            return
        }
        waveTime += dt
        val it = spawnQueue.iterator()
        while (it.hasNext()) {
            val s = it.next()
            if (waveTime >= s.atTime) {
                // place the formation centre around the player, then offset in its local frame
                val cxp = px + sin(s.bearing) * s.dist
                val czp = pz - cos(s.bearing) * s.dist
                var wx = cxp + cos(s.bearing) * s.x
                var wz = czp + sin(s.bearing) * s.x
                val rr = sqrt(wx * wx + wz * wz)
                if (rr > 330f) { wx *= 330f / rr; wz *= 330f / rr }
                val wy = if (Enemies.def(s.defId).ground) TANK_Y else (py + s.y).coerceIn(4f, 44f)
                spawnEnemyAt(s.defId, wx, wy, wz, s.elite)
                it.remove()
            }
        }
        if (spawnQueue.isEmpty() && aliveEnemies() == 0 && state == RunState.RUNNING) {
            onWaveCleared()
        }
    }

    private fun aliveEnemies(): Int {
        var n = 0
        for (e in enemies) if (e.active) n += 1
        return n
    }

    private fun startNextWave() {
        wave += 1
        waveTime = 0f
        spawnQueue.clear()
        val isBossWave = if (mode == SimMode.ENDLESS) wave % 5 == 0
            else Levels.def(levelNumber).bossId != null && wave == wavesTotal
        if (isBossWave) {
            val bossId = if (mode == SimMode.ENDLESS) {
                val id = Enemies.BOSSES[endlessBossIdx % Enemies.BOSSES.size].id
                endlessBossIdx += 1
                id
            } else Levels.def(levelNumber).bossId!!
            spawnQueue.add(SpawnItem(0.5f, bossId, headingTarget, 215f, 0f, 6f, false))
            // light escort trickle
            repeat(3) { i -> spawnQueue.add(SpawnItem(6f + i * 7f, "interceptor", headingTarget, 195f, -14f + i * 14f, 6f, false)) }
            announce("⚠ CAPITAL SIGNATURE DETECTED ⚠", 3f)
        } else {
            buildWaveComposition(wave)
            events.add(SimEvent.WaveStarted(wave))
            announce(if (mode == SimMode.ENDLESS) "WAVE $wave" else "WAVE $wave / $wavesTotal", 2f)
        }
    }

    private fun buildWaveComposition(w: Int) {
        val level = if (mode == SimMode.ENDLESS) 3 + w / 3 else levelNumber
        val budget = 4 + w * 2 + level
        val pool = ArrayList<String>()
        pool.add("interceptor"); pool.add("swarm"); pool.add("drone")
        pool.add("groundtank") // ground armour rolls in from the very first wave
        if (level >= 2 || w >= 2) { pool.add("bomber"); pool.add("flytank") }
        if (level >= 3 || w >= 3) { pool.add("spacejet"); pool.add("shieldfighter") }
        if (level >= 4 || w >= 4) { pool.add("gunship"); pool.add("robotank"); pool.add("heavytank") }
        if (level >= 5 || w >= 6) { pool.add("carrier") }
        if (level >= 6 || w >= 9) { pool.add("dragon"); pool.add("predator"); pool.add("siegetank") }
        if (level >= 8 || w >= 13) { pool.add("destroyer"); pool.add("biomech"); pool.add("fortress") }
        if (aircraft.ground) {
            // playing as the tank: weight the mix toward ground-vs-ground fights
            pool.add("groundtank"); pool.add("groundtank")
            if (level >= 4 || w >= 4) pool.add("heavytank")
            if (level >= 6 || w >= 9) pool.add("siegetank")
        }
        var t = 0.4f
        var spent = 0
        var guard = 0
        while (spent < budget && guard < 90) {
            guard += 1
            val id = pool[random.nextInt(pool.size)]
            val cost = when (Enemies.def(id).tier) {
                EnemyTier.T1 -> 1; EnemyTier.T2 -> 2; EnemyTier.T3 -> 4; EnemyTier.BOSS -> 99
            }
            if (spent + cost > budget + 2) continue
            spent += cost
            val formation = random.nextInt(3)
            val bearing = headingTarget + (random.nextFloat() - 0.5f) * 1.8f
            val gdist = 185f + random.nextFloat() * 45f
            val cx = random.nextFloat() * 20f - 10f
            val cy = random.nextFloat() * 12f - 6f
            val groupSize = when (id) {
                "swarm" -> 4; "drone" -> 3; "interceptor" -> 3; "groundtank" -> 2; else -> 1
            }
            for (i in 0 until groupSize) {
                val (ox, oy) = when (formation) {
                    0 -> (i - groupSize / 2) * 4.2f to 0f               // line
                    1 -> (i - groupSize / 2) * 3.6f to abs(i - groupSize / 2) * -2.2f // V
                    else -> 0f to i * -3.4f                              // column
                }
                val eliteChance = if (mode == SimMode.ENDLESS) minOf(0.04f + w * 0.012f, 0.30f) else 0.03f
                val elite = random.nextFloat() < eliteChance && Enemies.def(id).tier != EnemyTier.T3
                spawnQueue.add(SpawnItem(t + i * 0.45f, id, bearing, gdist, cx + ox, cy + oy, elite))
            }
            t += 2.2f + random.nextFloat() * 2.4f
        }
    }

    private fun onWaveCleared() {
        score.addBonus(250 + wave * 50)
        if (mode == SimMode.CAMPAIGN && wave >= wavesTotal) {
            val hpBonus = (pHp / pMaxHp * 1000f).toInt()
            score.addBonus(1000 * levelNumber + hpBonus)
            finalizeRun(victory = true)
        } else {
            betweenWaves = 3f
            announce("WAVE CLEARED  +${250 + wave * 50}", 2f)
        }
    }

    /** Compatibility spawn: ahead of the player at the classic approach distance. */
    fun spawnEnemy(defId: String, x: Float, y: Float, elite: Boolean): Enemy? =
        spawnEnemyAt(defId, x, y, pz - 235f, elite)

    fun spawnEnemyAt(defId: String, wx: Float, wy: Float, wz: Float, elite: Boolean): Enemy? {
        val e = nextEnemy() ?: return null
        val def = Enemies.def(defId)
        val hpScale: Float
        val dmgScale: Float
        val spdScale: Float
        if (mode == SimMode.ENDLESS) {
            hpScale = Difficulty.hpScale(wave); dmgScale = Difficulty.damageScale(wave); spdScale = Difficulty.speedScale(wave)
        } else {
            hpScale = Difficulty.campaignHpScale(levelNumber); dmgScale = Difficulty.campaignDamageScale(levelNumber); spdScale = 1f
        }
        e.def = def
        e.active = true
        e.x = wx; e.y = if (def.ground) TANK_Y else wy.coerceIn(3.5f, 46f); e.z = wz
        e.baseX = e.x; e.baseY = e.y
        e.heading = atan2(px - wx, -(pz - wz)) // start facing the player
        e.maxHp = def.hp * hpScale * (if (elite) 2.6f else 1f)
        e.hp = e.maxHp
        e.maxShield = if (def.shielded) e.maxHp * 0.45f else 0f
        e.shieldHp = e.maxShield
        e.state = 0; e.t = 0f; e.seed = random.nextFloat() * 6.28f
        e.fireTimer = 1.5f + random.nextFloat() * 1.5f
        e.spawnTimer = 4f + random.nextFloat() * 3f
        e.frozenTimer = 0f; e.stunTimer = 0f; e.hitFlash = 0f
        e.elite = elite; e.phase = 0; e.entered = false
        if (def.tier == EnemyTier.BOSS) {
            boss = e
            bossSpawnedThisLevel = true
            events.add(SimEvent.BossSpawned(def.displayName))
            announce(def.displayName.uppercase(), 3.5f)
        }
        return e
    }

    // ------------------------------------------------------------------ enemies

    /** Steers one enemy for a frame: turn toward a target point at a capped
     *  rate, advance along the facing, and ease altitude toward the target's. */
    private fun steerEnemy(e: Enemy, dt: Float, speedMul: Float, tx: Float, ty: Float, tz: Float, speed: Float, turnRate: Float) {
        val ox = e.x; val oy = e.y; val oz = e.z
        val want = atan2(tx - e.x, -(tz - e.z))
        val dh = wrapAngle(want - e.heading)
        e.heading += dh.coerceIn(-turnRate * speedMul * dt, turnRate * speedMul * dt)
        e.x += sin(e.heading) * speed * speedMul * dt
        e.z += -cos(e.heading) * speed * speedMul * dt
        val climb = 7f * speedMul * dt
        e.y += (ty - e.y).coerceIn(-climb, climb)
        e.y = e.y.coerceIn(3.5f, 46f)
        if (dt > 0f) { e.evx = (e.x - ox) / dt; e.evy = (e.y - oy) / dt; e.evz = (e.z - oz) / dt }
    }

    /** Ground steering: turn toward a ground target at a capped rate and roll
     *  toward it, staying locked to the arena floor. */
    private fun steerGround(e: Enemy, dt: Float, speedMul: Float, tx: Float, tz: Float, speed: Float, turnRate: Float) {
        val ox = e.x; val oz = e.z
        val want = atan2(tx - e.x, -(tz - e.z))
        val dh = wrapAngle(want - e.heading)
        e.heading += dh.coerceIn(-turnRate * speedMul * dt, turnRate * speedMul * dt)
        e.x += sin(e.heading) * speed * speedMul * dt
        e.z += -cos(e.heading) * speed * speedMul * dt
        e.y = TANK_Y
        val rr = sqrt(e.x * e.x + e.z * e.z)
        if (rr > 332f) { e.x *= 332f / rr; e.z *= 332f / rr }
        if (dt > 0f) { e.evx = (e.x - ox) / dt; e.evy = 0f; e.evz = (e.z - oz) / dt }
    }

    private fun updateEnemies(dt: Float, passive: Boolean) {
        for (e in enemies) {
            if (!e.active) continue
            e.t += dt
            if (e.hitFlash > 0f) e.hitFlash -= dt
            if (e.frozenTimer > 0f) e.frozenTimer -= dt
            if (e.stunTimer > 0f) e.stunTimer -= dt
            val frozen = e.frozenTimer > 0f
            val stunned = e.stunTimer > 0f
            val speedMul = when { frozen -> 0.12f; stunned -> 0f; else -> 1f }
            val def = e.def

            if (e.isBoss) { updateBoss(e, dt, speedMul, frozen, stunned, passive); continue }

            val dxp = px - e.x; val dzp = pz - e.z
            val distP = sqrt(dxp * dxp + dzp * dzp)
            if (e.state == 0 && distP < 205f) { e.state = 1; e.entered = true }
            if (distP > 470f) { e.active = false; continue } // lost the trail

            val spdScale = if (mode == SimMode.ENDLESS) Difficulty.speedScale(wave) else 1f
            val baseSpeed = (def.speed * 1.9f + 6f) * spdScale
            val lowHp = e.hp < e.maxHp * 0.3f
            val inv = 1f / maxOf(distP, 0.01f)
            val perX = -dzp * inv; val perZ = dxp * inv // perpendicular to the player direction
            if (def.ground) {
                // ground armour: roll in, then hold a firing ring and circle —
                // it fights with its turret instead of endlessly ramming
                e.y = TANK_Y
                val gSpeed = (def.speed * 1.6f + 2f) * spdScale
                if (distP > 42f) {
                    steerGround(e, dt, speedMul, px, pz, gSpeed, 1.35f)
                } else {
                    val a = e.seed + e.t * 0.30f
                    steerGround(e, dt, speedMul, px + cos(a) * 36f, pz + sin(a) * 36f, gSpeed * 0.7f, 1.6f)
                }
            } else when (def.behavior) {
                Behavior.STRAIGHT -> steerEnemy(e, dt, speedMul, px, py, pz, baseSpeed, 1.25f)
                Behavior.WEAVE -> {
                    val sway = sin(e.t * 2.1f + e.seed) * (if (lowHp) 17f else 11f)
                    steerEnemy(e, dt, speedMul, px + perX * sway, py + cos(e.t * 1.6f + e.seed) * 3f, pz + perZ * sway, baseSpeed, 1.7f)
                }
                Behavior.CHASE -> steerEnemy(e, dt, speedMul, px, py, pz, baseSpeed * 1.05f, 2.7f)
                Behavior.DIVE -> {
                    val burst = if (e.state == 1 && distP > 55f) 1.55f else 0.92f
                    steerEnemy(e, dt, speedMul, px, py, pz, baseSpeed * burst, 2.0f)
                }
                Behavior.HOVER -> {
                    if (distP > 62f) steerEnemy(e, dt, speedMul, px, py, pz, baseSpeed, 1.5f)
                    else {
                        val a = e.seed + e.t * 0.45f
                        steerEnemy(e, dt, speedMul, px + cos(a) * 58f, py + sin(e.t * 0.9f + e.seed) * 3f, pz + sin(a) * 58f, baseSpeed * 0.85f, 2.2f)
                    }
                }
                Behavior.ORBIT -> {
                    val a = e.seed + e.t * 0.35f
                    steerEnemy(e, dt, speedMul, px + cos(a) * 74f, py + sin(e.t * 1.1f + e.seed) * 5f, pz + sin(a) * 74f, baseSpeed, 2.0f)
                }
                Behavior.CARRIER -> {
                    // hold a firing stand-off ring around the player
                    val ring = 96f
                    steerEnemy(e, dt, speedMul, px - dxp * inv * ring, py, pz - dzp * inv * ring, baseSpeed * 0.7f, 1.2f)
                }
                Behavior.GROUND -> steerGround(e, dt, speedMul, px, pz, (def.speed * 1.6f + 2f) * spdScale, 1.35f)
                Behavior.BOSS -> steerEnemy(e, dt, speedMul, px, py, pz, baseSpeed, 1f)
            }
            // carriers birth drones
            if (def.id == "carrier" && e.state == 1 && !passive && !frozen && !stunned) {
                e.spawnTimer -= dt
                if (e.spawnTimer <= 0f) {
                    e.spawnTimer = 7f
                    if (aliveEnemies() < 90) {
                        spawnEnemyAt("drone", e.x + 3f, e.y, e.z + 3f, false)?.let { it.state = 1 }
                    }
                }
            }
            // firing: in range and roughly facing the player
            val facing = abs(wrapAngle(atan2(dxp, -dzp) - e.heading)) < 0.85f
            if (!passive && e.state == 1 && !frozen && !stunned && def.fireInterval > 0f && distP in 18f..190f && facing) {
                e.fireTimer -= dt
                if (e.fireTimer <= 0f) {
                    e.fireTimer = def.fireInterval * (0.85f + random.nextFloat() * 0.4f)
                    enemyShoot(e, aimed = true)
                }
            }
        }
    }

    private fun updateBoss(e: Enemy, dt: Float, speedMul: Float, frozen: Boolean, stunned: Boolean, passive: Boolean) {
        // anchor: a point slowly orbiting the player at capital-ship range
        val a = e.seed + e.t * (0.10f + e.phase * 0.03f)
        val ax = px + sin(a) * 82f
        val az = pz - cos(a) * 82f
        val ay = (py + 5f).coerceIn(10f, 40f)
        steerEnemy(e, dt, speedMul, ax, ay, az, 15f, 0.55f)
        // keep the guns facing the player while strafing
        val want = atan2(px - e.x, -(pz - e.z))
        e.heading += wrapAngle(want - e.heading).coerceIn(-0.8f * dt, 0.8f * dt)
        e.state = 1
        if (passive || frozen || stunned) return
        e.fireTimer -= dt
        val interval = e.def.fireInterval * (1f - e.phase * 0.18f)
        if (e.fireTimer <= 0f) {
            e.fireTimer = interval
            when (e.phase) {
                0 -> { repeat(3) { enemyShoot(e, aimed = true) } }
                1 -> {
                    radialBurst(e, 12)
                    enemyShoot(e, aimed = true)
                }
                else -> {
                    radialBurst(e, 16)
                    repeat(2) { homingShot(e) }
                    enemyShoot(e, aimed = true)
                }
            }
        }
        e.spawnTimer -= dt
        if (e.spawnTimer <= 0f) {
            e.spawnTimer = if (e.phase >= 2) 6f else 9f
            if (aliveEnemies() < 80) {
                spawnEnemyAt(if (random.nextBoolean()) "interceptor" else "drone", e.x - 10f, e.y - 2f, e.z + 6f, false)
                    ?.let { it.state = 1 }
                spawnEnemyAt("drone", e.x + 10f, e.y - 2f, e.z + 6f, false)
                    ?.let { it.state = 1 }
            }
        }
    }

    /** Unit vector from an enemy toward the player + the distance. */
    private fun toPlayer(e: Enemy): FloatArray {
        val dx = px - e.x; val dy = py - e.y; val dz = pz - e.z
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
        return floatArrayOf(dx / len, dy / len, dz / len, len)
    }

    private fun radialBurst(e: Enemy, count: Int) {
        val tp = toPlayer(e)
        for (i in 0 until count) {
            val b = nextBullet(enemyBullets) ?: return
            val a = (i.toFloat() / count) * 6.28318f + e.t
            b.active = true; b.friendly = false; b.homing = false; b.target = null
            b.x = e.x + tp[0] * (e.def.radius + 1f); b.y = e.y + tp[1] * (e.def.radius + 1f); b.z = e.z + tp[2] * (e.def.radius + 1f)
            b.vx = cos(a) * 11f + tp[0] * 15f; b.vy = sin(a) * 11f + tp[1] * 6f; b.vz = sin(a) * 0f + tp[2] * 15f
            b.damage = e.def.bulletDamage; b.radius = 0.6f; b.life = 6f; b.size = 1f
            b.color = Palette.LASER_RED; b.chill = false
        }
    }

    private fun homingShot(e: Enemy) {
        val b = nextBullet(enemyBullets) ?: return
        val tp = toPlayer(e)
        b.active = true; b.friendly = false; b.homing = true; b.target = null
        b.x = e.x + tp[0] * (e.def.radius + 1f); b.y = e.y - 2f; b.z = e.z + tp[2] * (e.def.radius + 1f)
        b.vx = tp[0] * 23f; b.vy = tp[1] * 23f; b.vz = tp[2] * 23f
        b.damage = e.def.bulletDamage + 2f; b.radius = 0.75f; b.life = 7f; b.size = 1.35f
        b.color = Palette.ORANGE; b.chill = false
    }

    private fun enemyShoot(e: Enemy, aimed: Boolean) {
        val b = nextBullet(enemyBullets) ?: return
        b.active = true; b.friendly = false; b.homing = false; b.target = null
        b.x = e.x + sin(e.heading) * (e.def.radius + 1f); b.y = e.y; b.z = e.z - cos(e.heading) * (e.def.radius + 1f)
        if (aimed) {
            val dx = px - b.x; val dy = py - b.y; val dz = pz - b.z
            val distB = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1f)
            val t = distB / e.def.bulletSpeed
            // lead the player a little, using their current velocity
            val tx = px + pvx * t * 0.55f
            val ty = py
            val tz = pz + pvz * t * 0.55f
            b.vx = ((tx - b.x) / t).coerceIn(-42f, 42f)
            b.vy = ((ty - b.y) / t).coerceIn(-42f, 42f)
            b.vz = ((tz - b.z) / t).coerceIn(-42f, 42f)
        } else {
            b.vx = sin(e.heading) * e.def.bulletSpeed; b.vy = 0f; b.vz = -cos(e.heading) * e.def.bulletSpeed
        }
        val dmgScale = if (mode == SimMode.ENDLESS) Difficulty.damageScale(wave) else Difficulty.campaignDamageScale(levelNumber)
        b.damage = e.def.bulletDamage * dmgScale
        b.radius = 0.6f; b.life = 8f; b.size = 1f
        b.color = Palette.LASER_RED; b.chill = false
    }

    // ------------------------------------------------------------------ bullets / pickups

    private fun updateBullets(dt: Float) {
        for (b in bullets) {
            if (!b.active) continue
            b.life -= dt
            if (b.life <= 0f) { b.active = false; continue }
            if (b.homing) {
                if (b.target == null || b.target?.active != true) {
                    b.target = nearestEnemy(b.x, b.y, b.z, 220f, emptySet())
                }
                val t = b.target
                if (t != null) {
                    val dx = t.x - b.x; val dy = t.y - b.y; val dz = t.z - b.z
                    val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
                    val turn = 5.2f * dt
                    b.vx += (dx / len * 62f - b.vx) * minOf(1f, turn)
                    b.vy += (dy / len * 62f - b.vy) * minOf(1f, turn)
                    b.vz += (dz / len * 62f - b.vz) * minOf(1f, turn)
                }
            }
            b.x += b.vx * dt; b.y += b.vy * dt; b.z += b.vz * dt
            if (bulletOutOfWorld(b)) b.active = false
        }
        for (b in enemyBullets) {
            if (!b.active) continue
            b.life -= dt
            if (b.life <= 0f) { b.active = false; continue }
            if (b.homing) {
                val dx = px - b.x; val dy = py - b.y; val dz = pz - b.z
                val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.01f)
                val turn = 1.9f * dt
                b.vx += (dx / len * 23f - b.vx) * minOf(1f, turn)
                b.vy += (dy / len * 23f - b.vy) * minOf(1f, turn)
                b.vz += (dz / len * 23f - b.vz) * minOf(1f, turn)
            }
            b.x += b.vx * dt; b.y += b.vy * dt; b.z += b.vz * dt
            if (bulletOutOfWorld(b)) b.active = false
        }
    }

    private fun bulletOutOfWorld(b: Bullet): Boolean {
        val dx = b.x - px; val dz = b.z - pz
        return dx * dx + dz * dz > 380f * 380f || b.y < -14f || b.y > 90f ||
            abs(b.x) > ARENA_R + 160f || abs(b.z) > ARENA_R + 160f
    }

    private fun updatePickups(dt: Float) {
        for (p in pickups) {
            if (!p.active) continue
            p.t += dt
            val d = dist(p.x, p.y, p.z, px, py, pz)
            if (d < 11f) { // magnet
                val pull = (1f - d / 11f) * 30f * dt
                p.x += (px - p.x).coerceIn(-pull, pull)
                p.y += (py - p.y).coerceIn(-pull, pull)
                p.z += (pz - p.z).coerceIn(-pull, pull)
            }
            if (d > 420f) p.active = false // left behind in the arena
        }
    }

    private fun spawnPickup(x: Float, y: Float, z: Float) {
        val totalWeight = PickupKind.values().sumOf { it.dropWeight }
        var roll = random.nextInt(totalWeight)
        var kind = PickupKind.REPAIR
        for (k in PickupKind.values()) {
            if (roll < k.dropWeight) { kind = k; break }
            roll -= k.dropWeight
        }
        for (p in pickups) {
            if (!p.active) {
                p.active = true; p.kind = kind
                p.x = x; p.y = y; p.z = z; p.t = 0f
                return
            }
        }
    }

    private fun applyPickup(kind: PickupKind) {
        when (kind) {
            PickupKind.REPAIR -> pHp = minOf(pMaxHp, pHp + pMaxHp * 0.28f)
            PickupKind.SHIELD_CELL -> pShield = minOf(pMaxShield, pShield + pMaxShield * 0.45f)
            PickupKind.POWER -> weaponTier = minOf(5, weaponTier + 1)
            PickupKind.RAPID -> rapidTimer = 12f
            PickupKind.DOUBLE -> score.activateDouble(20f)
            PickupKind.INVINCIBLE -> invincibleTimer = 8f
            PickupKind.ENERGY -> energy = minOf(MAX_ENERGY, energy + 45f)
            PickupKind.TOKEN -> tokensEarned += 1
            PickupKind.COIN -> runCoins += 1
        }
    }

    // ------------------------------------------------------------------ collisions & damage

    private fun checkCollisions() {
        // friendly bullets vs enemies
        for (b in bullets) {
            if (!b.active) continue
            for (e in enemies) {
                if (!e.active) continue
                val rr = e.def.radius * e.def.scale + b.radius
                val dx = e.x - b.x; val dy = e.y - b.y; val dz = e.z - b.z
                if (dx * dx + dy * dy + dz * dz < rr * rr) {
                    b.active = false
                    score.shotsHit += 1
                    if (b.chill) e.frozenTimer = maxOf(e.frozenTimer, 0.35f)
                    damageEnemy(e, b.damage, awardScore = true)
                    events.add(SimEvent.Spark(b.x, b.y, b.z, b.color))
                    break
                }
            }
        }
        if (!playerAlive) return
        // enemy bullets vs player
        for (b in enemyBullets) {
            if (!b.active) continue
            val rr = PLAYER_RADIUS + b.radius
            val dx = px - b.x; val dy = py - b.y; val dz = pz - b.z
            if (dx * dx + dy * dy + dz * dz < rr * rr) {
                b.active = false
                damagePlayer(b.damage)
            }
        }
        // enemies vs player (ramming)
        for (e in enemies) {
            if (!e.active) continue
            val rr = PLAYER_RADIUS + e.def.radius * e.def.scale * 0.8f
            val dx = px - e.x; val dy = py - e.y; val dz = pz - e.z
            if (dx * dx + dy * dy + dz * dz < rr * rr) {
                // the tank's ram plate shrugs off most collision damage
                val touch = if (aircraft.ground) e.def.touchDamage * 0.35f else e.def.touchDamage
                killEnemy(e, awardScore = true)
                damagePlayer(touch)
            }
        }
        // pickups vs player
        for (p in pickups) {
            if (!p.active) continue
            val dx = px - p.x; val dy = py - p.y; val dz = pz - p.z
            if (dx * dx + dy * dy + dz * dz < 3.1f * 3.1f) {
                p.active = false
                applyPickup(p.kind)
                events.add(SimEvent.PickupCollected(p.kind, p.x, p.y, p.z))
            }
        }
    }

    fun damageEnemy(e: Enemy, dmg: Float, awardScore: Boolean) {
        if (!e.active) return
        var remaining = dmg
        if (e.shieldHp > 0f) {
            val absorbed = minOf(e.shieldHp, remaining)
            e.shieldHp -= absorbed
            remaining -= absorbed
            events.add(SimEvent.Spark(e.x, e.y, e.z, Palette.ICE))
            if (remaining <= 0f) return
        }
        e.hp -= remaining
        e.hitFlash = 0.09f
        if (e.isBoss) checkBossPhase(e)
        if (e.hp <= 0f) killEnemy(e, awardScore)
    }

    private fun checkBossPhase(e: Enemy) {
        val frac = e.hp / e.maxHp
        val newPhase = when {
            frac <= 0.33f -> 2
            frac <= 0.66f -> 1
            else -> 0
        }
        if (newPhase > e.phase) {
            e.phase = newPhase
            // phase transition: shields re-energize, bullet field clears
            if (e.def.shielded) e.shieldHp = e.maxShield * 0.4f
            for (b in enemyBullets) if (b.active) {
                events.add(SimEvent.Spark(b.x, b.y, b.z, Palette.GOLD))
                b.active = false
            }
            if (e.def.id == "finalboss" && newPhase == 2) {
                e.maxHp *= 1.0f // transformation is visual (scale) + pattern change
                events.add(SimEvent.Shockwave(e.x, e.y, e.z, 30f, Palette.GOLD))
            }
            events.add(SimEvent.BossPhase(newPhase, e.def.displayName))
            announce("BOSS PHASE ${newPhase + 1}", 2.5f)
            shake = maxOf(shake, 0.7f)
        }
    }

    fun killEnemy(e: Enemy, awardScore: Boolean) {
        if (!e.active) return
        e.active = false
        events.add(SimEvent.Explosion(e.x, e.y, e.z, e.isBoss || e.def.tier == EnemyTier.T3, e.def.accent))
        if (e.isBoss) {
            boss = null
            runBossKills += 1
            score.addBonus(e.def.score)
            score.addKill(0) // counts the kill/combo without double-paying base
            events.add(SimEvent.BossDefeated)
            shake = maxOf(shake, 1f)
            repeat(3) { spawnPickup(e.x + (it - 1) * 4f, e.y, e.z) }
        } else if (awardScore) {
            score.addKill(e.def.score * (if (e.elite) 2 else 1), elite = e.elite)
        }
        energy = minOf(MAX_ENERGY, energy + 2.5f)
        // drops
        val dropChance = when (e.def.tier) {
            EnemyTier.T1 -> 0.13f; EnemyTier.T2 -> 0.20f; EnemyTier.T3 -> 0.38f; EnemyTier.BOSS -> 0f
        }
        if (!e.isBoss && random.nextFloat() < dropChance) spawnPickup(e.x, e.y, e.z)
        // sky coins burst from every wreck — fly/drive over them to collect
        val coinCount = when (e.def.tier) {
            EnemyTier.T1 -> 2 + random.nextInt(2)
            EnemyTier.T2 -> 4 + random.nextInt(3)
            EnemyTier.T3 -> 8 + random.nextInt(5)
            EnemyTier.BOSS -> 24
        }
        repeat(coinCount) {
            spawnCoin(
                e.x + (random.nextFloat() - 0.5f) * 11f,
                (e.y + (random.nextFloat() - 0.5f) * 4f).coerceIn(3.5f, 44f),
                e.z + (random.nextFloat() - 0.5f) * 11f
            )
        }
    }

    private fun spawnCoin(x: Float, y: Float, z: Float) {
        for (p in pickups) {
            if (!p.active) {
                p.active = true; p.kind = PickupKind.COIN
                p.x = x; p.y = y; p.z = z; p.t = 0f
                return
            }
        }
    }

    fun damagePlayer(dmg: Float) {
        if (!playerAlive || isInvulnerable) return
        var remaining = dmg
        if (pShield > 0f) {
            val absorbed = minOf(pShield, remaining)
            pShield -= absorbed
            remaining -= absorbed
        }
        if (remaining > 0f) pHp -= remaining
        shieldRegenTimer = 4f
        invulnTimer = 0.8f
        shake = maxOf(shake, 0.45f)
        events.add(SimEvent.PlayerHit)
        if (pHp <= 0f) {
            pHp = 0f
            deathTimer = 0f
            state = RunState.DEFEAT
            events.add(SimEvent.Explosion(px, py, pz, true, Palette.ORANGE))
            events.add(SimEvent.PlayerDeath)
            shake = 1.2f
        }
    }

    // ------------------------------------------------------------------ run end / HUD

    private fun finalizeRun(victory: Boolean) {
        if (finalized) return
        finalized = true
        if (victory) state = RunState.VICTORY
        val creditsEarned = ScoreKeeper.creditsForScore(score.score) + tokensEarned * 25 +
            runCoins * COIN_VALUE +
            (if (victory) 150 * maxOf(1, levelNumber) else 0)
        val rec = RunRecord(
            score = score.score,
            wave = if (mode == SimMode.ENDLESS) wave else if (victory) wavesTotal else maxOf(0, wave - 1),
            level = if (mode == SimMode.ENDLESS) 0 else levelNumber,
            endless = mode == SimMode.ENDLESS,
            dateEpochDay = todayEpochDay
        )
        val news = profile.recordRun(rec, creditsEarned, tokensEarned, runBossKills, score.kills, score.bestCombo)
        summary = RunSummary(
            score = score.score, wave = rec.wave, level = levelNumber, endless = mode == SimMode.ENDLESS,
            kills = score.kills, creditsEarned = creditsEarned, tokensEarned = tokensEarned,
            bossKills = runBossKills, bestCombo = score.bestCombo, accuracy = score.accuracyPercent,
            victory = victory, news = news, coinsCollected = runCoins
        )
    }

    /** Player chose to exit from pause: bank the run as a defeat-summary. */
    fun abortRun() {
        if (!finalized && state == RunState.RUNNING) finalizeRun(victory = false)
    }

    fun announce(text: String, seconds: Float) {
        announceText = text
        announceTimer = seconds
        events.add(SimEvent.Announce(text))
    }

    fun snapshot(): HudSnapshot {
        val b = boss
        return HudSnapshot(
            state = state,
            score = score.score,
            combo = score.combo,
            multiplier100 = score.comboMultiplier100,
            hpFrac = if (pMaxHp > 0f) (pHp / pMaxHp).coerceIn(0f, 1f) else 0f,
            shieldFrac = if (pMaxShield > 0f) (pShield / pMaxShield).coerceIn(0f, 1f) else 0f,
            energy = energy,
            wave = maxOf(1, wave),
            wavesTotal = if (mode == SimMode.ENDLESS) -1 else wavesTotal,
            endless = mode == SimMode.ENDLESS,
            bossName = b?.def?.displayName,
            bossHpFrac = if (b != null && b.maxHp > 0f) ((b.hp + b.shieldHp) / (b.maxHp + b.maxShield)).coerceIn(0f, 1f) else 0f,
            nitroCdFrac = cooldownFrac(SpecialKind.NITROGEN),
            specialKind = specialB,
            specialCdFrac = cooldownFrac(specialB),
            dashCdFrac = (dashCooldown / 1.6f).coerceIn(0f, 1f),
            weaponTier = weaponTier,
            announce = announceText,
            enemiesLeft = aliveEnemies() + spawnQueue.size,
            coins = runCoins
        )
    }
}
