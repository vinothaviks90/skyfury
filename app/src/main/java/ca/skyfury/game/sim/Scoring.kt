package ca.skyfury.game.sim

/**
 * Integer-only scoring with a combo multiplier.
 *
 * Rules (all unit-tested):
 *  - Each kill adds base points x combo multiplier x double-score factor.
 *  - Combo increments on every kill and resets when no kill happens for
 *    [COMBO_WINDOW_SEC]. Multiplier = 1 + min(combo, 50) * 0.04, kept as
 *    integer hundredths to avoid float drift: mult100 = 100 + min(combo,50)*4.
 *  - Points for a kill = base * mult100 * doubleFactor / 100 (integer math,
 *    with a Long intermediate so totals can never overflow Int in a run).
 */
class ScoreKeeper {
    var score: Long = 0L
        private set
    var combo: Int = 0
        private set
    var bestCombo: Int = 0
        private set
    var kills: Int = 0
        private set
    var shotsFired: Int = 0
    var shotsHit: Int = 0
    private var comboTimer: Float = 0f
    private var doubleTimer: Float = 0f

    val comboMultiplier100: Int get() = 100 + minOf(combo, MAX_COMBO_BONUS) * 4
    val doubleActive: Boolean get() = doubleTimer > 0f
    val accuracyPercent: Int get() = if (shotsFired == 0) 100 else (shotsHit * 100 / shotsFired)

    fun update(dt: Float) {
        if (comboTimer > 0f) {
            comboTimer -= dt
            if (comboTimer <= 0f) combo = 0
        }
        if (doubleTimer > 0f) doubleTimer -= dt
    }

    /** Registers a kill; returns the points awarded. */
    fun addKill(basePoints: Int, elite: Boolean = false): Int {
        combo += 1
        if (combo > bestCombo) bestCombo = combo
        comboTimer = COMBO_WINDOW_SEC
        kills += 1
        val eliteBonus = if (elite) basePoints / 2 else 0
        val raw = (basePoints + eliteBonus).toLong() * comboMultiplier100 * (if (doubleActive) 2 else 1) / 100L
        val awarded = raw.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        score += awarded
        return awarded
    }

    fun addBonus(points: Int) {
        score += points.toLong() * (if (doubleActive) 2 else 1)
    }

    fun activateDouble(durationSec: Float) {
        doubleTimer = maxOf(doubleTimer, durationSec)
    }

    fun reset() {
        score = 0; combo = 0; bestCombo = 0; kills = 0
        shotsFired = 0; shotsHit = 0; comboTimer = 0f; doubleTimer = 0f
    }

    companion object {
        const val COMBO_WINDOW_SEC = 3.5f
        const val MAX_COMBO_BONUS = 50
        /** Credits earned from a run's score: score / 10, minimum 0. */
        fun creditsForScore(score: Long): Int = (score / 10L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }
}
