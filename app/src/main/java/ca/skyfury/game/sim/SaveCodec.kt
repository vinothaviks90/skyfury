package ca.skyfury.game.sim

import java.security.MessageDigest

/** Persistent profile: progression, records, settings. All local, no account. */
data class Settings(
    var musicVolume: Float = 0.7f,
    var sfxVolume: Float = 0.9f,
    var engineVolume: Float = 0.5f,
    var autoFire: Boolean = true,
    var virtualJoystick: Boolean = false,
    var sensitivity: Float = 1.0f,
    var quality: Int = 1,          // 0 low, 1 medium, 2 high
    var fpsCap30: Boolean = false,
    var reducedShake: Boolean = false
)

data class RunRecord(val score: Long, val wave: Int, val level: Int, val endless: Boolean, val dateEpochDay: Long)

data class Profile(
    var lifetimeCredits: Int = 0,
    var credits: Int = 0,                       // spendable balance (unlock checks use lifetime)
    var tokens: Int = 0,
    var highestLevelCompleted: Int = 0,
    var bossKills: Int = 0,
    var totalKills: Int = 0,
    var totalRuns: Int = 0,
    var highScore: Long = 0,
    var bestEndlessWave: Int = 0,
    var bestComboEver: Int = 0,
    var selectedAircraft: String = "falcon",
    var selectedSpecial: String = SpecialKind.HOMING.name,
    var upgrades: MutableMap<UpgradeTrack, Int> = mutableMapOf(),
    var leaderboard: MutableList<RunRecord> = mutableListOf(),
    var achievements: MutableSet<String> = mutableSetOf(),
    var ownedVehicles: MutableSet<String> = mutableSetOf(),
    var tutorialSeen: Boolean = false,
    var settings: Settings = Settings()
) {
    fun upgradeLevel(track: UpgradeTrack): Int = upgrades[track] ?: 0

    fun isUnlocked(def: AircraftDef): Boolean =
        def.id in ownedVehicles ||
            (lifetimeCredits >= def.unlockCredits &&
                highestLevelCompleted >= def.unlockLevel &&
                bossKills >= def.unlockBossKills)

    /** Buys a vehicle outright with the spendable credit balance (the coins
     *  collected in runs pay out as credits). Price = its listed unlock cost. */
    fun tryBuy(def: AircraftDef): Boolean {
        if (isUnlocked(def)) return false
        val price = def.unlockCredits
        if (price <= 0 || credits < price) return false
        credits -= price
        ownedVehicles.add(def.id)
        return true
    }

    fun unlockedAircraft(): List<AircraftDef> = Aircraft.ALL.filter { isUnlocked(it) }

    /** Records a finished run; returns newly unlocked aircraft + achievements. */
    fun recordRun(rec: RunRecord, creditsEarned: Int, tokensEarned: Int, runBossKills: Int, runKills: Int, runBestCombo: Int): List<String> {
        val before = unlockedAircraft().map { it.id }.toSet()
        credits += creditsEarned
        lifetimeCredits += creditsEarned
        tokens += tokensEarned
        bossKills += runBossKills
        totalKills += runKills
        totalRuns += 1
        if (rec.score > highScore) highScore = rec.score
        if (rec.endless && rec.wave > bestEndlessWave) bestEndlessWave = rec.wave
        if (!rec.endless && rec.wave >= (Levels.def(rec.level).waves)) {
            if (rec.level > highestLevelCompleted) highestLevelCompleted = rec.level
        }
        if (runBestCombo > bestComboEver) bestComboEver = runBestCombo
        leaderboard.add(rec)
        leaderboard.sortByDescending { it.score }
        while (leaderboard.size > 10) leaderboard.removeAt(leaderboard.size - 1)
        val news = mutableListOf<String>()
        for (a in unlockedAircraft()) if (a.id !in before) news.add("Aircraft unlocked: ${a.displayName}")
        checkAchievement("first_flight", totalRuns >= 1, "First Flight", news)
        checkAchievement("ace_100", totalKills >= 100, "Century Ace — 100 kills", news)
        checkAchievement("ace_1000", totalKills >= 1000, "Sky Legend — 1,000 kills", news)
        checkAchievement("boss_slayer", bossKills >= 1, "Boss Slayer", news)
        checkAchievement("boss_hunter", bossKills >= 5, "Boss Hunter — 5 boss kills", news)
        checkAchievement("endless_10", bestEndlessWave >= 10, "Endless Ten — wave 10 survived", news)
        checkAchievement("combo_25", bestComboEver >= 25, "Combo Master — 25x chain", news)
        checkAchievement("rich", lifetimeCredits >= 20000, "War Chest — 20,000 lifetime credits", news)
        return news
    }

    private fun checkAchievement(id: String, cond: Boolean, label: String, news: MutableList<String>) {
        if (cond && achievements.add(id)) news.add("Achievement: $label")
    }
}

/**
 * Versioned, checksummed save format (plain text so it is inspectable):
 *
 *   SKYFURY_SAVE
 *   version=1
 *   <key=value lines>
 *   sha256=<hex of everything above>
 *
 * Any corruption, unknown version or checksum mismatch is rejected and the
 * caller falls back to a fresh profile — a damaged save never bricks the game.
 */
object SaveCodec {
    const val MAGIC = "SKYFURY_SAVE"
    const val VERSION = 1

    fun encode(p: Profile): String {
        val sb = StringBuilder()
        sb.append(MAGIC).append('\n')
        sb.append("version=").append(VERSION).append('\n')
        fun kv(k: String, v: Any) { sb.append(k).append('=').append(v).append('\n') }
        kv("lifetimeCredits", p.lifetimeCredits); kv("credits", p.credits); kv("tokens", p.tokens)
        kv("highestLevelCompleted", p.highestLevelCompleted); kv("bossKills", p.bossKills)
        kv("totalKills", p.totalKills); kv("totalRuns", p.totalRuns)
        kv("highScore", p.highScore); kv("bestEndlessWave", p.bestEndlessWave); kv("bestComboEver", p.bestComboEver)
        kv("selectedAircraft", p.selectedAircraft); kv("selectedSpecial", p.selectedSpecial)
        kv("tutorialSeen", p.tutorialSeen)
        for (t in UpgradeTrack.values()) kv("upgrade_${t.name}", p.upgradeLevel(t))
        kv("achievements", p.achievements.joinToString(","))
        kv("ownedVehicles", p.ownedVehicles.joinToString(","))
        kv("leaderboard", p.leaderboard.joinToString(";") { "${it.score},${it.wave},${it.level},${if (it.endless) 1 else 0},${it.dateEpochDay}" })
        val s = p.settings
        kv("set_music", s.musicVolume); kv("set_sfx", s.sfxVolume); kv("set_engine", s.engineVolume)
        kv("set_autoFire", s.autoFire); kv("set_joystick", s.virtualJoystick); kv("set_sensitivity", s.sensitivity)
        kv("set_quality", s.quality); kv("set_fps30", s.fpsCap30); kv("set_reducedShake", s.reducedShake)
        val body = sb.toString()
        return body + "sha256=" + sha256Hex(body) + "\n"
    }

    fun decode(text: String): Profile? {
        val lines = text.split('\n').filter { it.isNotEmpty() }
        if (lines.size < 3 || lines[0] != MAGIC) return null
        val sumLine = lines.last()
        if (!sumLine.startsWith("sha256=")) return null
        val body = text.substring(0, text.lastIndexOf("sha256="))
        if (sha256Hex(body) != sumLine.removePrefix("sha256=").trim()) return null
        val map = HashMap<String, String>()
        for (i in 1 until lines.size - 1) {
            val eq = lines[i].indexOf('=')
            if (eq > 0) map[lines[i].substring(0, eq)] = lines[i].substring(eq + 1)
        }
        if ((map["version"]?.toIntOrNull() ?: return null) != VERSION) return null
        fun gi(k: String, d: Int) = map[k]?.toIntOrNull() ?: d
        fun gl(k: String, d: Long) = map[k]?.toLongOrNull() ?: d
        fun gf(k: String, d: Float) = map[k]?.toFloatOrNull() ?: d
        fun gb(k: String, d: Boolean) = map[k]?.toBooleanStrictOrNull() ?: d
        val p = Profile(
            lifetimeCredits = gi("lifetimeCredits", 0), credits = gi("credits", 0), tokens = gi("tokens", 0),
            highestLevelCompleted = gi("highestLevelCompleted", 0), bossKills = gi("bossKills", 0),
            totalKills = gi("totalKills", 0), totalRuns = gi("totalRuns", 0),
            highScore = gl("highScore", 0), bestEndlessWave = gi("bestEndlessWave", 0),
            bestComboEver = gi("bestComboEver", 0),
            selectedAircraft = map["selectedAircraft"] ?: "falcon",
            selectedSpecial = map["selectedSpecial"] ?: SpecialKind.HOMING.name,
            tutorialSeen = gb("tutorialSeen", false)
        )
        for (t in UpgradeTrack.values()) p.upgrades[t] = gi("upgrade_${t.name}", 0).coerceIn(0, Upgrades.MAX_LEVEL)
        map["achievements"]?.split(',')?.filter { it.isNotBlank() }?.forEach { p.achievements.add(it) }
        map["ownedVehicles"]?.split(',')?.filter { it.isNotBlank() }?.forEach { p.ownedVehicles.add(it) }
        map["leaderboard"]?.split(';')?.filter { it.isNotBlank() }?.forEach { entry ->
            val f = entry.split(',')
            if (f.size == 5) {
                val s = f[0].toLongOrNull(); val w = f[1].toIntOrNull(); val l = f[2].toIntOrNull()
                val e = f[3].toIntOrNull(); val d = f[4].toLongOrNull()
                if (s != null && w != null && l != null && e != null && d != null) {
                    p.leaderboard.add(RunRecord(s, w, l, e == 1, d))
                }
            }
        }
        val st = p.settings
        st.musicVolume = gf("set_music", 0.7f); st.sfxVolume = gf("set_sfx", 0.9f); st.engineVolume = gf("set_engine", 0.5f)
        st.autoFire = gb("set_autoFire", true); st.virtualJoystick = gb("set_joystick", false)
        st.sensitivity = gf("set_sensitivity", 1f); st.quality = gi("set_quality", 1)
        st.fpsCap30 = gb("set_fps30", false); st.reducedShake = gb("set_reducedShake", false)
        if (Aircraft.ALL.none { it.id == p.selectedAircraft }) p.selectedAircraft = "falcon"
        return p
    }

    private fun sha256Hex(s: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
