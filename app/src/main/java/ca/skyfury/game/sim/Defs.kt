package ca.skyfury.game.sim

/**
 * SKYFURY data definitions.
 *
 * Unity's ScriptableObjects are replaced by immutable Kotlin data objects:
 * every aircraft, enemy, weapon, level and upgrade is declared once here and
 * consumed by the simulation, the renderer (model ids / colours) and the UI.
 * Nothing gameplay-relevant is hard-coded inside the simulation loop.
 */

// ---------------------------------------------------------------------------
// Geometry / palette helpers shared by sim + renderer
// ---------------------------------------------------------------------------

data class Rgb(val r: Float, val g: Float, val b: Float) {
    fun scaled(f: Float) = Rgb(r * f, g * f, b * f)
}

object Palette {
    val CYAN = Rgb(0.25f, 0.9f, 1.0f)
    val PLASMA = Rgb(0.65f, 0.35f, 1.0f)
    val LASER_RED = Rgb(1.0f, 0.25f, 0.3f)
    val LASER_GREEN = Rgb(0.35f, 1.0f, 0.45f)
    val ORANGE = Rgb(1.0f, 0.55f, 0.15f)
    val ICE = Rgb(0.55f, 0.85f, 1.0f)
    val GOLD = Rgb(1.0f, 0.8f, 0.25f)
    val ENEMY_RED = Rgb(0.85f, 0.2f, 0.25f)
    val ENEMY_PURPLE = Rgb(0.55f, 0.25f, 0.8f)
}

// ---------------------------------------------------------------------------
// Player aircraft
// ---------------------------------------------------------------------------

enum class SpecialKind { NITROGEN, PLASMA_BOMB, EMP, HOMING, LIGHTNING, ORBITAL, SIEGE_BARRAGE }

data class SpecialDef(
    val kind: SpecialKind,
    val displayName: String,
    val energyCost: Float,
    val cooldownSec: Float,
    val description: String
)

object Specials {
    val ALL: Map<SpecialKind, SpecialDef> = listOf(
        SpecialDef(SpecialKind.NITROGEN, "Nitrogen Bomb", 45f, 6f,
            "Cryogenic shockwave: heavy damage in a wide radius and freezes survivors solid."),
        SpecialDef(SpecialKind.PLASMA_BOMB, "Plasma Super-Bomb", 70f, 10f,
            "Enormous plasma blast that devastates everything in a huge radius."),
        SpecialDef(SpecialKind.EMP, "EMP Pulse", 40f, 8f,
            "Strips every shield in range and stuns alien systems."),
        SpecialDef(SpecialKind.HOMING, "Homing Missiles", 35f, 5f,
            "Launches a volley of seeker missiles that hunt the nearest hostiles."),
        SpecialDef(SpecialKind.LIGHTNING, "Lightning Chain", 50f, 7f,
            "Arc lightning that chains through up to six enemies."),
        SpecialDef(SpecialKind.ORBITAL, "Orbital Strike", 85f, 14f,
            "Calls down an orbital beam on the densest enemy cluster."),
        SpecialDef(SpecialKind.SIEGE_BARRAGE, "Siege Barrage", 55f, 9f,
            "TANK ONLY: a storm of heavy shells rains down on the densest enemy group — three blasts, ground and air alike.")
    ).associateBy { it.kind }

    fun def(kind: SpecialKind) = ALL.getValue(kind)
}

data class AircraftDef(
    val id: String,
    val displayName: String,
    val tagline: String,
    val modelId: String,
    val hull: Float,               // max HP
    val shield: Float,             // max shield
    val speed: Float,              // lateral handling speed
    val fireRate: Float,           // shots per second (base gun)
    val gunDamage: Float,
    val gunColor: Rgb,
    val special: SpecialKind,      // signature special in slot B
    val unlockCredits: Int,        // lifetime credits required
    val unlockLevel: Int,          // campaign level that must be completed (0 = none)
    val unlockBossKills: Int,      // boss kills required (0 = none)
    val scale: Float = 1f,
    val ground: Boolean = false    // true = ground vehicle (battle tank): no altitude, slower turns
)

object Aircraft {
    val ALL: List<AircraftDef> = listOf(
        AircraftDef("falcon", "Falcon-X", "Starter fighter. Reliable, forgiving, free.",
            "jet_falcon", 120f, 50f, 26f, 7f, 9f, Palette.CYAN, SpecialKind.HOMING, 0, 0, 0),
        AircraftDef("thunderbolt", "Thunderbolt", "Rapid-fire interceptor with twin plasma repeaters.",
            "jet_thunder", 135f, 60f, 27f, 11f, 8f, Palette.PLASMA, SpecialKind.LIGHTNING, 1500, 1, 0),
        AircraftDef("phantom", "Phantom Viper", "Stealth space jet. Fragile, blindingly quick.",
            "jet_phantom", 110f, 80f, 34f, 9f, 11f, Palette.LASER_GREEN, SpecialKind.EMP, 4000, 2, 1),
        AircraftDef("frost", "Frost Reaper", "Cryogenic specialist. Its chill slows everything it touches.",
            "jet_frost", 160f, 70f, 25f, 8f, 12f, Palette.ICE, SpecialKind.NITROGEN, 8000, 3, 2, 1.1f),
        AircraftDef("titan", "Titan Dragon", "Enormous armored fighter with draconic wings.",
            "jet_titan", 260f, 90f, 22f, 8f, 15f, Palette.ORANGE, SpecialKind.PLASMA_BOMB, 14000, 4, 3, 1.45f),
        AircraftDef("void", "Void Destroyer", "Heavy alien-tech interceptor rebuilt from a captured destroyer.",
            "jet_void", 220f, 130f, 28f, 10f, 16f, Palette.ENEMY_PURPLE, SpecialKind.ORBITAL, 22000, 5, 4, 1.35f),
        AircraftDef("leviathan", "Cosmic Leviathan", "Gigantic endgame warship. A flying fortress with a heartbeat.",
            "jet_leviathan", 380f, 160f, 24f, 11f, 18f, Palette.GOLD, SpecialKind.ORBITAL, 35000, 6, 6, 1.8f),
        AircraftDef("tank", "Battle Tank", "Ground armour with its own abilities: Siege Barrage shells, ram plate (65% less ram damage) and field repair. Fast tracks, huge cannon.",
            "player_tank", hull = 340f, shield = 70f, speed = 19f, fireRate = 3.5f, gunDamage = 30f,
            gunColor = Palette.GOLD, special = SpecialKind.SIEGE_BARRAGE, unlockCredits = 0, unlockLevel = 0,
            unlockBossKills = 0, scale = 1.5f, ground = true)
    )
    private val byId = ALL.associateBy { it.id }
    fun def(id: String) = byId[id] ?: ALL[0]
    fun indexOf(id: String) = ALL.indexOfFirst { it.id == id }.coerceAtLeast(0)
}

// ---------------------------------------------------------------------------
// Enemies
// ---------------------------------------------------------------------------

enum class Behavior { STRAIGHT, WEAVE, CHASE, DIVE, HOVER, ORBIT, CARRIER, BOSS, GROUND }
enum class EnemyTier { T1, T2, T3, BOSS }

data class EnemyDef(
    val id: String,
    val displayName: String,
    val modelId: String,
    val tier: EnemyTier,
    val hp: Float,
    val speed: Float,              // forward (toward player) speed
    val radius: Float,             // collision radius
    val score: Int,
    val behavior: Behavior,
    val fireInterval: Float = 0f,  // 0 = does not shoot
    val bulletDamage: Float = 6f,
    val bulletSpeed: Float = 26f,
    val shielded: Boolean = false,
    val scale: Float = 1f,
    val body: Rgb,
    val accent: Rgb,
    val touchDamage: Float = 18f,
    val ground: Boolean = false    // true = ground vehicle: drives on the arena floor at TANK_Y, turret fires up/down at any altitude
)

object Enemies {
    private fun e(
        id: String, name: String, model: String, tier: EnemyTier, hp: Float, speed: Float,
        radius: Float, score: Int, behavior: Behavior, fire: Float = 0f, bulletDmg: Float = 6f,
        shielded: Boolean = false, scale: Float = 1f, body: Rgb, accent: Rgb, touch: Float = 18f,
        ground: Boolean = false
    ) = EnemyDef(id, name, model, tier, hp, speed, radius, score, behavior, fire, bulletDmg,
        26f, shielded, scale, body, accent, touch, ground)

    val ALL: List<EnemyDef> = listOf(
        // Tier 1 — Sky Raiders
        e("interceptor", "Sky Raider Interceptor", "enemy_interceptor", EnemyTier.T1, 22f, 15f, 1.5f, 100, Behavior.WEAVE, 2.9f, 6f, body = Palette.ENEMY_RED, accent = Palette.ORANGE),
        e("drone", "Fast Attack Drone", "enemy_drone", EnemyTier.T1, 12f, 21f, 1.1f, 80, Behavior.CHASE, 4.2f, 5f, body = Rgb(0.7f, 0.3f, 0.3f), accent = Palette.CYAN, touch = 12f),
        e("flytank", "Armored Flying Tank", "enemy_flytank", EnemyTier.T1, 90f, 8f, 2.6f, 250, Behavior.STRAIGHT, 2.6f, 8f, body = Rgb(0.45f, 0.5f, 0.35f), accent = Palette.GOLD, touch = 26f),
        e("bomber", "Raider Bomber", "enemy_bomber", EnemyTier.T1, 55f, 10f, 2.4f, 200, Behavior.STRAIGHT, 2.0f, 10f, body = Rgb(0.6f, 0.35f, 0.2f), accent = Palette.LASER_RED, touch = 22f),
        e("swarm", "Swarm Fighter", "enemy_swarm", EnemyTier.T1, 9f, 18f, 0.9f, 60, Behavior.WEAVE, 3.6f, 5f, body = Rgb(0.8f, 0.45f, 0.2f), accent = Palette.GOLD, touch = 10f),
        e("groundtank", "Alien Ground Tank", "enemy_groundtank", EnemyTier.T1, 85f, 7f, 2.6f, 250, Behavior.GROUND, 2.4f, 8f, body = Rgb(0.38f, 0.44f, 0.30f), accent = Palette.GOLD, touch = 26f, ground = true),
        // Tier 2 — Alien Assault Fleet
        e("gunship", "Heavy Alien Gunship", "enemy_gunship", EnemyTier.T2, 150f, 8f, 3.0f, 400, Behavior.HOVER, 1.6f, 9f, body = Palette.ENEMY_PURPLE, accent = Palette.PLASMA, touch = 30f),
        e("spacejet", "Armored Space Jet", "enemy_spacejet", EnemyTier.T2, 65f, 14f, 1.7f, 300, Behavior.DIVE, 2.4f, 8f, body = Rgb(0.35f, 0.4f, 0.75f), accent = Palette.CYAN, touch = 20f),
        e("shieldfighter", "Shielded Fighter", "enemy_shieldfighter", EnemyTier.T2, 48f, 13f, 1.6f, 350, Behavior.WEAVE, 2.8f, 8f, shielded = true, body = Rgb(0.3f, 0.6f, 0.7f), accent = Palette.ICE, touch = 20f),
        e("carrier", "Missile Carrier", "enemy_carrier", EnemyTier.T2, 220f, 6f, 3.6f, 600, Behavior.HOVER, 3.2f, 12f, body = Rgb(0.5f, 0.3f, 0.55f), accent = Palette.LASER_RED, touch = 34f),
        e("robotank", "Flying Robotic Tank", "enemy_robotank", EnemyTier.T2, 170f, 7f, 3.0f, 500, Behavior.STRAIGHT, 2.2f, 10f, body = Rgb(0.4f, 0.42f, 0.48f), accent = Palette.ORANGE, touch = 30f),
        e("heavytank", "Alien Heavy Tank", "enemy_heavytank", EnemyTier.T2, 210f, 5.5f, 3.2f, 550, Behavior.GROUND, 1.9f, 11f, scale = 1.3f, body = Rgb(0.42f, 0.36f, 0.30f), accent = Palette.LASER_RED, touch = 34f, ground = true),
        // Tier 3 — Monstrous War Machines
        e("dragon", "Mechanical Dragon", "enemy_dragon", EnemyTier.T3, 420f, 9f, 3.4f, 1200, Behavior.ORBIT, 1.8f, 11f, scale = 1.6f, body = Rgb(0.55f, 0.2f, 0.2f), accent = Palette.GOLD, touch = 40f),
        e("destroyer", "Multi-Wing Destroyer", "enemy_destroyer", EnemyTier.T3, 650f, 5f, 5.2f, 1800, Behavior.HOVER, 1.4f, 12f, shielded = true, scale = 1.8f, body = Rgb(0.35f, 0.3f, 0.6f), accent = Palette.PLASMA, touch = 48f),
        e("fortress", "Flying Fortress", "enemy_fortress", EnemyTier.T3, 900f, 4f, 6.0f, 2500, Behavior.HOVER, 1.2f, 13f, scale = 2.0f, body = Rgb(0.42f, 0.38f, 0.3f), accent = Palette.LASER_RED, touch = 55f),
        e("predator", "Tentacled Cosmic Predator", "enemy_predator", EnemyTier.T3, 520f, 8f, 3.8f, 1500, Behavior.CHASE, 2.0f, 11f, scale = 1.7f, body = Rgb(0.3f, 0.55f, 0.4f), accent = Palette.LASER_GREEN, touch = 42f),
        e("biomech", "Biomechanical Warship", "enemy_biomech", EnemyTier.T3, 760f, 6f, 5.0f, 2000, Behavior.ORBIT, 1.5f, 12f, shielded = true, scale = 1.9f, body = Rgb(0.45f, 0.25f, 0.5f), accent = Palette.ICE, touch = 50f),
        e("siegetank", "Alien Siege Tank", "enemy_siegetank", EnemyTier.T3, 480f, 4.5f, 3.8f, 1300, Behavior.GROUND, 1.6f, 12f, scale = 1.55f, body = Rgb(0.35f, 0.32f, 0.38f), accent = Palette.PLASMA, touch = 44f, ground = true),
        // Tier 4 — Cosmic Bosses
        e("mothership", "Alien Mothership", "boss_mothership", EnemyTier.BOSS, 2600f, 3f, 9.0f, 10000, Behavior.BOSS, 1.0f, 12f, shielded = true, scale = 3.2f, body = Rgb(0.4f, 0.35f, 0.65f), accent = Palette.PLASMA, touch = 60f),
        e("planetkiller", "Planet-Destroyer Warship", "boss_planetkiller", EnemyTier.BOSS, 4200f, 3f, 10.5f, 16000, Behavior.BOSS, 0.9f, 14f, shielded = true, scale = 3.8f, body = Rgb(0.5f, 0.25f, 0.3f), accent = Palette.LASER_RED, touch = 70f),
        e("mechmonster", "Multi-Phase Mech Monster", "boss_mech", EnemyTier.BOSS, 5200f, 3f, 9.5f, 20000, Behavior.BOSS, 0.85f, 14f, shielded = true, scale = 3.6f, body = Rgb(0.45f, 0.45f, 0.5f), accent = Palette.ORANGE, touch = 70f),
        e("leviathanboss", "Giant Space Leviathan", "boss_leviathan", EnemyTier.BOSS, 6800f, 3f, 11.0f, 26000, Behavior.BOSS, 0.8f, 15f, shielded = true, scale = 4.2f, body = Rgb(0.3f, 0.5f, 0.55f), accent = Palette.LASER_GREEN, touch = 80f),
        e("finalboss", "The Devourer — Final Form", "boss_final", EnemyTier.BOSS, 9500f, 3f, 12.0f, 40000, Behavior.BOSS, 0.75f, 16f, shielded = true, scale = 4.6f, body = Rgb(0.55f, 0.2f, 0.55f), accent = Palette.GOLD, touch = 90f)
    )
    private val byId = ALL.associateBy { it.id }
    fun def(id: String) = byId[id] ?: ALL[0]
    val BOSSES = ALL.filter { it.tier == EnemyTier.BOSS }
}

// ---------------------------------------------------------------------------
// Pickups
// ---------------------------------------------------------------------------

enum class PickupKind(val displayName: String, val color: Rgb, val dropWeight: Int) {
    REPAIR("Repair Kit", Palette.LASER_GREEN, 18),
    SHIELD_CELL("Shield Cell", Palette.CYAN, 16),
    POWER("Weapon Power", Palette.ORANGE, 14),
    RAPID("Rapid Fire", Palette.GOLD, 12),
    DOUBLE("Double Score", Palette.PLASMA, 8),
    INVINCIBLE("Aegis Field", Rgb(1f, 1f, 1f), 5),
    ENERGY("Energy Cell", Palette.ICE, 16),
    TOKEN("Upgrade Token", Palette.GOLD, 11),
    COIN("Sky Coin", Palette.GOLD, 0) // weight 0: never rolled, spawned explicitly by kills
}

// ---------------------------------------------------------------------------
// Levels / environments
// ---------------------------------------------------------------------------

enum class EnvTheme { SKY, CITY, ATMOSPHERE, FROZEN, SPACE, NEBULA }

data class LevelDef(
    val number: Int,
    val name: String,
    val theme: EnvTheme,
    val waves: Int,
    val bossId: String?,          // null = no boss
    val intro: String
)

object Levels {
    fun def(number: Int): LevelDef = when (number) {
        1 -> LevelDef(1, "First Contact", EnvTheme.SKY, 3, null,
            "Alien raiders over the cloud sea. Show them the sky is ours.")
        2 -> LevelDef(2, "Alien Squadron", EnvTheme.CITY, 4, null,
            "The fleet dives on the skyline. Hold the city.")
        3 -> LevelDef(3, "Armored Sky", EnvTheme.ATMOSPHERE, 4, null,
            "Armored tanks in the upper atmosphere. Bring heavier fire.")
        4 -> LevelDef(4, "The Frozen Armada", EnvTheme.FROZEN, 5, null,
            "A frozen armada drifts through the ice clouds. Crack it open.")
        5 -> LevelDef(5, "Giant Mothership", EnvTheme.SPACE, 4, "mothership",
            "The mothership has arrived. End this.")
        else -> {
            val bossCycle = listOf("mothership", "planetkiller", "mechmonster", "leviathanboss", "finalboss")
            val boss = if (number % 2 == 0 || number >= 9) bossCycle[(number / 2 - 1).coerceIn(0, bossCycle.size - 1)] else null
            val themes = EnvTheme.values()
            LevelDef(number, "Invasion ${number - 5}", themes[number % themes.size],
                4 + (number % 3), boss,
                "The invasion deepens. Wave strength is rising.")
        }
    }
}

// ---------------------------------------------------------------------------
// Upgrades (permanent, bought with tokens)
// ---------------------------------------------------------------------------

enum class UpgradeTrack { HULL, FIREPOWER, ENGINE, SHIELD }

object Upgrades {
    const val MAX_LEVEL = 5
    fun cost(track: UpgradeTrack, currentLevel: Int): Int = when (track) {
        UpgradeTrack.HULL -> 2 + currentLevel * 2
        UpgradeTrack.FIREPOWER -> 3 + currentLevel * 2
        UpgradeTrack.ENGINE -> 2 + currentLevel
        UpgradeTrack.SHIELD -> 2 + currentLevel * 2
    }
    /** Fractional bonus per level, applied multiplicatively: 1 + level*step. */
    fun step(track: UpgradeTrack): Float = when (track) {
        UpgradeTrack.HULL -> 0.12f
        UpgradeTrack.FIREPOWER -> 0.10f
        UpgradeTrack.ENGINE -> 0.07f
        UpgradeTrack.SHIELD -> 0.12f
    }
}

// ---------------------------------------------------------------------------
// Difficulty scaling (shared by campaign tail + endless; unit-tested bounds)
// ---------------------------------------------------------------------------

object Difficulty {
    /** Enemy HP multiplier for a given endless wave / campaign level. Hard-capped. */
    fun hpScale(wave: Int): Float = (1f + 0.16f * (wave - 1)).coerceAtMost(6f)
    fun damageScale(wave: Int): Float = (1f + 0.07f * (wave - 1)).coerceAtMost(3f)
    fun speedScale(wave: Int): Float = (1f + 0.02f * (wave - 1)).coerceAtMost(1.5f)
    fun campaignHpScale(level: Int): Float = (1f + 0.22f * (level - 1)).coerceAtMost(5f)
    fun campaignDamageScale(level: Int): Float = (1f + 0.09f * (level - 1)).coerceAtMost(2.6f)
}
