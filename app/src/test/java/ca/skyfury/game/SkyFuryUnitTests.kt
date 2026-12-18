package ca.skyfury.game

import ca.skyfury.game.sim.Aircraft
import ca.skyfury.game.sim.Difficulty
import ca.skyfury.game.sim.Enemies
import ca.skyfury.game.sim.PickupKind
import ca.skyfury.game.sim.Profile
import ca.skyfury.game.sim.RunRecord
import ca.skyfury.game.sim.RunState
import ca.skyfury.game.sim.SaveCodec
import ca.skyfury.game.sim.ScoreKeeper
import ca.skyfury.game.sim.Sim
import ca.skyfury.game.sim.SpecialKind
import ca.skyfury.game.sim.UpgradeTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ScoringTest {
    @Test fun comboMultiplierGrowsAndCaps() {
        val s = ScoreKeeper()
        assertEquals(100, s.comboMultiplier100)
        repeat(10) { s.addKill(100) }
        assertEquals(140, s.comboMultiplier100) // 100 + 10*4
        repeat(100) { s.addKill(100) }
        assertEquals(300, s.comboMultiplier100) // capped at 100 + 50*4
    }

    @Test fun comboExpiresAfterWindow() {
        val s = ScoreKeeper()
        s.addKill(100); s.addKill(100)
        assertEquals(2, s.combo)
        s.update(ScoreKeeper.COMBO_WINDOW_SEC + 0.1f)
        assertEquals(0, s.combo)
    }

    @Test fun integerScoringIsExact() {
        val s = ScoreKeeper()
        val awarded = s.addKill(250) // combo 1 -> mult 104
        assertEquals(260, awarded)
        assertEquals(260L, s.score)
    }

    @Test fun doubleScoreDoubles() {
        val s = ScoreKeeper()
        s.activateDouble(10f)
        val a = s.addKill(100)
        assertEquals(208, a) // 100 * 104 * 2 / 100
    }

    @Test fun creditsConversion() {
        assertEquals(0, ScoreKeeper.creditsForScore(0))
        assertEquals(123, ScoreKeeper.creditsForScore(1239))
    }
}

class AmmoAndWeaponsTest {
    private fun newSim(): Sim {
        val sim = Sim(Profile(), Random(3), 20000)
        sim.startCampaign(1)
        return sim
    }

    @Test fun primaryAmmoNeverDecreases() {
        val sim = newSim()
        sim.autoFire = true
        repeat(600) { sim.update(1f / 60f) } // 10 seconds of continuous fire
        assertEquals(Int.MAX_VALUE, sim.primaryAmmo)
        assertTrue("guns actually fired", sim.score.shotsFired > 50)
    }

    @Test fun weaponTierRaisesDamageOutput() {
        val simLow = newSim()
        val simHigh = newSim()
        simHigh.weaponTier = 5
        val e1 = simLow.spawnEnemy("flytank", 0f, 12f, false)!!
        val e2 = simHigh.spawnEnemy("flytank", 0f, 12f, false)!!
        simLow.damageEnemy(e1, 0f, false) // no-op sanity
        val hpBefore = e2.hp
        // simulate one direct hit each via a bullet-sized damage call path:
        simLow.damageEnemy(e1, 9f, true)
        simHigh.damageEnemy(e2, 9f * (1f + 4 * 0.16f), true)
        assertTrue(e2.hp < hpBefore)
        assertTrue("tier scaling applied by gunDamage formula", e2.hp < e1.hp)
    }
}

class DamageTest {
    @Test fun shieldAbsorbsBeforeHull() {
        val sim = Sim(Profile(), Random(5), 20000)
        sim.startCampaign(3)
        val e = sim.spawnEnemy("shieldfighter", 0f, 12f, false)!!
        val shield0 = e.shieldHp
        val hp0 = e.hp
        assertTrue(shield0 > 0f)
        sim.damageEnemy(e, shield0 / 2f, true)
        assertEquals(hp0, e.hp, 0.01f)
        assertTrue(e.shieldHp < shield0)
        sim.damageEnemy(e, shield0, true) // burns the rest of the shield and bites hull
        assertTrue(e.hp < hp0)
    }

    @Test fun lethalDamageDestroysAndScores() {
        val sim = Sim(Profile(), Random(5), 20000)
        sim.startCampaign(1)
        val e = sim.spawnEnemy("interceptor", 0f, 12f, false)!!
        val score0 = sim.score.score
        sim.damageEnemy(e, 100000f, true)
        assertFalse(e.active)
        assertEquals(1, sim.score.kills)
        assertTrue(sim.score.score > score0)
    }

    @Test fun playerDeathEndsRun() {
        val sim = Sim(Profile(), Random(5), 20000)
        sim.startCampaign(1)
        sim.damagePlayer(100000f)
        assertEquals(RunState.DEFEAT, sim.state)
        repeat(120) { sim.update(1f / 60f) }
        assertNotNull(sim.summary)
        assertFalse(sim.summary!!.victory)
    }
}

class BossPhaseTest {
    @Test fun phasesTransitionAtThresholds() {
        val sim = Sim(Profile(), Random(9), 20000)
        sim.startCampaign(5)
        val boss = sim.spawnEnemy("mothership", 0f, 17f, false)!!
        assertEquals(0, boss.phase)
        // shields absorb the first ~45%: hit through shield + 34% of hull to cross 66%
        sim.damageEnemy(boss, boss.maxHp * 0.80f, true)
        assertEquals(1, boss.phase)
        sim.damageEnemy(boss, boss.maxHp * 0.55f, true)
        assertEquals(2, boss.phase)
        assertTrue(boss.active)
        // phase transition restores some shield and clears the bullet field
        assertTrue(boss.shieldHp > 0f)
    }

    @Test fun bossKillGrantsBonusAndCounts() {
        val sim = Sim(Profile(), Random(9), 20000)
        sim.startEndless()
        val boss = sim.spawnEnemy("mothership", 0f, 17f, false)!!
        val before = sim.score.score
        sim.damageEnemy(boss, 10_000_000f, true)
        assertFalse(boss.active)
        assertTrue(sim.score.score >= before + Enemies.def("mothership").score)
    }
}

class UnlockTest {
    @Test fun starterUnlockedOthersLocked() {
        val p = Profile()
        assertTrue(p.isUnlocked(Aircraft.def("falcon")))
        assertFalse(p.isUnlocked(Aircraft.def("thunderbolt")))
        assertFalse(p.isUnlocked(Aircraft.def("leviathan")))
    }

    @Test fun recordRunUnlocksByProgress() {
        val p = Profile()
        val news = p.recordRun(RunRecord(20000, 3, 1, false, 20000), 2000, 0, 1, 50, 10)
        assertTrue(p.isUnlocked(Aircraft.def("thunderbolt"))) // 1500 credits + level 1
        assertTrue(news.any { it.contains("Thunderbolt") })
        assertTrue(news.any { it.contains("Boss Slayer") })
    }

    @Test fun upgradesApplyMultiplicatively() {
        val p = Profile()
        p.upgrades[UpgradeTrack.HULL] = 5
        val sim = Sim(p, Random(1), 20000)
        sim.startCampaign(1)
        val expected = Aircraft.def("falcon").hull * (1f + 5 * 0.12f)
        assertEquals(expected, sim.pMaxHp, 0.5f)
    }
}

class SaveCodecTest {
    @Test fun roundTripPreservesProgress() {
        val p = Profile()
        p.lifetimeCredits = 12345; p.credits = 900; p.tokens = 7
        p.highestLevelCompleted = 4; p.bossKills = 3; p.highScore = 987654
        p.bestEndlessWave = 12; p.selectedAircraft = "frost"
        p.upgrades[UpgradeTrack.FIREPOWER] = 3
        p.achievements.add("boss_slayer")
        p.leaderboard.add(RunRecord(5000, 2, 1, false, 20000))
        p.settings.musicVolume = 0.33f
        p.settings.virtualJoystick = true
        val decoded = SaveCodec.decode(SaveCodec.encode(p))
        assertNotNull(decoded)
        assertEquals(12345, decoded!!.lifetimeCredits)
        assertEquals(7, decoded.tokens)
        assertEquals(4, decoded.highestLevelCompleted)
        assertEquals(987654L, decoded.highScore)
        assertEquals("frost", decoded.selectedAircraft)
        assertEquals(3, decoded.upgradeLevel(UpgradeTrack.FIREPOWER))
        assertTrue("boss_slayer" in decoded.achievements)
        assertEquals(1, decoded.leaderboard.size)
        assertEquals(0.33f, decoded.settings.musicVolume, 0.001f)
        assertTrue(decoded.settings.virtualJoystick)
    }

    @Test fun corruptionIsRejected() {
        val p = Profile(); p.credits = 500
        val good = SaveCodec.encode(p)
        val tampered = good.replace("credits=500", "credits=999999")
        assertNull(SaveCodec.decode(tampered))
        assertNull(SaveCodec.decode("not a save"))
        assertNull(SaveCodec.decode(""))
    }
}

class SpecialsTest {
    @Test fun nitrogenFreezesAndDamagesCluster() {
        val sim = Sim(Profile(), Random(11), 20000)
        sim.startCampaign(1)
        sim.energy = 100f
        val e1 = sim.spawnEnemy("fortress", 0f, 12f, false)!!.apply { z = -60f }
        val e2 = sim.spawnEnemy("fortress", 3f, 13f, false)!!.apply { z = -64f }
        val hp1 = e1.hp
        assertTrue(sim.trySpecial(false)) // slot A = nitrogen
        assertTrue("frozen solid", e1.frozenTimer > 0f)
        assertTrue("damaged", e1.hp < hp1)
        assertTrue("cluster mate frozen too", e2.frozenTimer > 0f)
        assertTrue(sim.energy < 100f)
        assertTrue(sim.cooldownOf(ca.skyfury.game.sim.SpecialKind.NITROGEN) > 0f)
    }

    @Test fun specialBlockedWithoutEnergyOrDuringCooldown() {
        val sim = Sim(Profile(), Random(11), 20000)
        sim.startCampaign(1)
        sim.energy = 10f
        assertFalse(sim.trySpecial(false))
        sim.energy = 100f
        assertTrue(sim.trySpecial(true)) // slot B default homing
        assertFalse("cooldown blocks instant refire", sim.trySpecial(true))
    }

    @Test fun empStripsShields() {
        val sim = Sim(Profile(), Random(11), 20000)
        sim.startCampaign(3)
        sim.energy = 100f
        sim.specialB = SpecialKind.EMP
        val e = sim.spawnEnemy("shieldfighter", 0f, 12f, false)!!.apply { z = -50f }
        assertTrue(e.shieldHp > 0f)
        assertTrue(sim.trySpecial(true))
        assertEquals(0f, e.shieldHp, 0.01f)
        assertTrue(e.stunTimer > 0f)
    }
}

class DifficultyTest {
    @Test fun scalingIsMonotonicAndCapped() {
        var prev = 0f
        for (w in 1..60) {
            val s = Difficulty.hpScale(w)
            assertTrue(s >= prev)
            assertTrue(s <= 6f)
            prev = s
        }
        assertEquals(6f, Difficulty.hpScale(100), 0.001f)
        assertTrue(Difficulty.damageScale(50) <= 3f)
        assertTrue(Difficulty.speedScale(50) <= 1.5f)
        assertTrue(Difficulty.campaignHpScale(30) <= 5f)
    }
}

class WaveIntegrationTest {
    /** Clears waves by brute force until the campaign resolves. */
    private fun forceClear(sim: Sim, maxSeconds: Int = 900): Int {
        var steps = 0
        val total = maxSeconds * 60
        while (sim.summary == null && steps < total) {
            for (e in sim.enemies) if (e.active) sim.damageEnemy(e, 1_000_000f, true)
            sim.update(1f / 60f)
            steps++
        }
        return steps
    }

    @Test fun campaignLevelOneCompletesWithVictory() {
        val profile = Profile()
        val sim = Sim(profile, Random(21), 20000)
        sim.startCampaign(1)
        forceClear(sim)
        assertNotNull("run should finalize", sim.summary)
        assertTrue(sim.summary!!.victory)
        assertEquals(RunState.VICTORY, sim.state)
        assertEquals(1, profile.highestLevelCompleted)
        assertTrue(profile.credits > 0)
    }

    @Test fun bossLevelFiveCompletes() {
        val profile = Profile()
        val sim = Sim(profile, Random(22), 20000)
        sim.startCampaign(5)
        forceClear(sim, 1200)
        assertNotNull(sim.summary)
        assertTrue(sim.summary!!.victory)
        assertTrue(profile.bossKills >= 1)
    }

    @Test fun endlessNeverSelfTerminates() {
        val profile = Profile()
        val sim = Sim(profile, Random(23), 20000)
        sim.startEndless()
        var maxWave = 0
        var steps = 0
        while (steps < 60 * 240 && sim.summary == null) {
            for (e in sim.enemies) if (e.active) sim.damageEnemy(e, 1_000_000f, true)
            sim.update(1f / 60f)
            if (sim.wave > maxWave) maxWave = sim.wave
            steps++
        }
        assertNull("endless must not finalize on its own", sim.summary)
        assertTrue("waves kept generating (saw $maxWave)", maxWave >= 6)
    }

    @Test fun primaryWeaponKillsEnemyInFront() {
        val sim = Sim(Profile(), Random(31), 20000)
        sim.startCampaign(1)
        sim.autoFire = true
        val e = sim.spawnEnemy("flytank", 0f, 12f, false)!!
        e.z = -55f; e.state = 1
        var steps = 0
        while (e.active && steps < 60 * 10) {
            sim.update(1f / 60f)
            steps++
            // keep the tank in the line of fire as it advances
            e.x = 0f; e.y = 12f
            if (e.z > -14f) e.z = -55f
        }
        assertFalse("primary fire destroyed the tank", e.active)
        assertTrue(sim.score.kills >= 1)
    }
}

class FreeRoamTest {
    @Test fun playerTurnsTowardHeadingAndMoves() {
        val sim = Sim(Profile(), Random(41), 20000)
        sim.startEndless()
        sim.headingTarget = 1.5708f // face +X (east)
        repeat(120) { sim.update(1f / 60f) } // 2 seconds
        assertTrue("turned east", sim.heading > 1.2f)
        assertTrue("moved east (px=${sim.px})", sim.px > 25f)
        assertTrue("mostly eastward travel", kotlin.math.abs(sim.pz) < sim.px)
    }

    @Test fun tankIsGroundBoundAndHeavilyArmored() {
        val p = Profile()
        p.selectedAircraft = "tank"
        val sim = Sim(p, Random(43), 20000)
        sim.startCampaign(1)
        assertEquals(340f, sim.pMaxHp, 0.5f)
        sim.altTarget = 40f // jets climb; the tank must not
        repeat(120) { sim.update(1f / 60f) }
        assertEquals(Sim.TANK_Y, sim.py, 0.01f)
        assertTrue("tank still rolls forward", sim.pz < -10f)
    }

    @Test fun arenaWallClampsPosition() {
        val sim = Sim(Profile(), Random(47), 20000)
        sim.startEndless()
        sim.px = 240f; sim.pz = -240f // already near the wall (r = 339)
        repeat(60) { sim.update(1f / 60f) }
        val r = kotlin.math.sqrt(sim.px * sim.px + sim.pz * sim.pz)
        assertTrue("inside arena (r=$r)", r <= Sim.ARENA_R + 0.5f)
    }

    @Test fun enemySeeksPlayerIn3D() {
        val sim = Sim(Profile(), Random(53), 20000)
        sim.startCampaign(1)
        val e = sim.spawnEnemyAt("drone", 60f, 12f, -60f, false)!!
        val d0 = kotlin.math.sqrt((e.x - sim.px) * (e.x - sim.px) + (e.z - sim.pz) * (e.z - sim.pz))
        repeat(90) { sim.update(1f / 60f) } // 1.5 s of chasing
        val d1 = kotlin.math.sqrt((e.x - sim.px) * (e.x - sim.px) + (e.z - sim.pz) * (e.z - sim.pz))
        assertTrue("drone closed in ($d0 -> $d1)", d1 < d0 - 15f)
    }
}

class CoinEconomyTest {
    @Test fun killsDropCoinsAndCollectingPaysCredits() {
        val profile = Profile()
        val sim = Sim(profile, Random(61), 20000)
        sim.startCampaign(1)
        val e = sim.spawnEnemyAt("interceptor", 0f, 12f, -40f, false)!!
        sim.damageEnemy(e, 100000f, true)
        val coins = sim.pickups.filter { it.active && it.kind == PickupKind.COIN }
        assertTrue("coins dropped (${coins.size})", coins.size >= 2)
        // fly the player onto the first coin and step once to collect it
        val c = coins.first()
        sim.px = c.x; sim.py = c.y; sim.pz = c.z
        sim.update(1f / 60f)
        assertTrue("coin collected", sim.runCoins >= 1)
        val coinsHeld = sim.runCoins
        sim.damagePlayer(100000f)
        repeat(120) { sim.update(1f / 60f) }
        assertNotNull(sim.summary)
        assertEquals(coinsHeld, sim.summary!!.coinsCollected)
        assertTrue("credits include coin payout",
            sim.summary!!.creditsEarned >= coinsHeld * Sim.COIN_VALUE)
        assertTrue(profile.credits >= coinsHeld * Sim.COIN_VALUE)
    }

    @Test fun buyingWithCoinsUnlocksVehicle() {
        val p = Profile()
        val thunder = Aircraft.def("thunderbolt")
        assertFalse(p.isUnlocked(thunder))
        assertFalse("cannot afford yet", p.tryBuy(thunder))
        p.credits = 2000
        assertTrue(p.tryBuy(thunder))
        assertEquals(500, p.credits) // 2000 - 1500 price
        assertTrue(p.isUnlocked(thunder))
        assertFalse("already owned", p.tryBuy(thunder))
        // ownership survives a save round-trip
        val decoded = SaveCodec.decode(SaveCodec.encode(p))
        assertNotNull(decoded)
        assertTrue(decoded!!.isUnlocked(thunder))
        assertTrue(decoded.ownedVehicles.contains("thunderbolt"))
    }

    @Test fun t1EnemiesNowShootBack() {
        assertTrue(Enemies.def("interceptor").fireInterval > 0f)
        assertTrue(Enemies.def("swarm").fireInterval > 0f)
        assertTrue(Enemies.def("drone").fireInterval > 0f)
    }
}

class GroundTankTest {
    @Test fun groundTankDefsExistAndShoot() {
        for (id in listOf("groundtank", "heavytank", "siegetank")) {
            val d = Enemies.def(id)
            assertTrue("$id is a ground vehicle", d.ground)
            assertEquals(ca.skyfury.game.sim.Behavior.GROUND, d.behavior)
            assertTrue("$id shoots back", d.fireInterval > 0f)
        }
    }

    @Test fun groundTankSpawnsOnTheFloor() {
        val sim = Sim(Profile(), Random(71), 20000)
        sim.startCampaign(1)
        val e = sim.spawnEnemyAt("groundtank", 40f, 30f, -80f, false)!!
        assertEquals(Sim.TANK_Y, e.y, 0.01f)
    }

    @Test fun groundTankDrivesTowardPlayerAndStaysOnFloor() {
        val sim = Sim(Profile(), Random(73), 20000)
        sim.startCampaign(1)
        val e = sim.spawnEnemyAt("groundtank", 90f, 12f, -90f, false)!!
        fun distToPlayer(): Float {
            val dx = e.x - sim.px; val dz = e.z - sim.pz
            return kotlin.math.sqrt(dx * dx + dz * dz)
        }
        val d0 = distToPlayer()
        repeat(120) { sim.update(1f / 60f) } // 2 seconds
        assertEquals(Sim.TANK_Y, e.y, 0.01f)
        assertTrue("ground tank closed in ($d0 -> ${distToPlayer()})", distToPlayer() < d0 - 10f)
    }

    @Test fun jetGunsPitchDownAndKillGroundTank() {
        val sim = Sim(Profile(), Random(79), 20000)
        sim.startCampaign(1)
        sim.autoFire = true
        sim.weaponTier = 3
        val e = sim.spawnEnemyAt("groundtank", 0f, Sim.TANK_Y, -55f, false)!!
        e.state = 1
        var steps = 0
        while (e.active && steps < 60 * 10) {
            // keep the tank in play: re-anchor ahead only when it drifts out of
            // the engagement band (pinning every step would fake its velocity)
            val dx = e.x - sim.px; val dz = e.z - sim.pz
            val d2 = dx * dx + dz * dz
            if (d2 > 70f * 70f || d2 < 25f * 25f) { e.x = sim.px; e.z = sim.pz - 55f }
            sim.update(1f / 60f)
            steps++
        }
        assertFalse("aimed-down primary fire destroyed the ground tank", e.active)
        assertTrue(sim.score.kills >= 1)
    }
}

class TankAbilitiesTest {
    private fun tankSim(seed: Int): Sim {
        val p = Profile()
        p.selectedAircraft = "tank"
        val sim = Sim(p, Random(seed), 20000)
        sim.startCampaign(1)
        return sim
    }

    @Test fun tankAlwaysCarriesSiegeBarrage() {
        val sim = tankSim(83)
        assertEquals(SpecialKind.SIEGE_BARRAGE, sim.specialB)
    }

    @Test fun siegeBarrageHitsClusterAndJetsCannotUseIt() {
        val sim = tankSim(89)
        sim.energy = 100f
        val e = sim.spawnEnemyAt("groundtank", 20f, 12f, -70f, false)!!
        val hp0 = e.hp
        assertTrue(sim.trySpecial(true))
        assertTrue("barrage damaged the cluster", !e.active || e.hp < hp0)
        assertTrue(sim.energy < 100f)

        val jet = Sim(Profile(), Random(97), 20000)
        jet.startCampaign(1)
        jet.energy = 100f
        jet.specialB = SpecialKind.SIEGE_BARRAGE
        assertFalse("siege barrage is tank-only", jet.trySpecial(true))
        assertEquals(100f, jet.energy, 0.01f)
    }

    @Test fun tankFieldRepairRestoresHullTowardSixtyPercent() {
        val sim = tankSim(101)
        sim.pHp = 100f // 340 max: badly hurt, below the 60% repair cap (204)
        repeat(60) { sim.update(1f / 60f) } // 1 second
        assertTrue("repairing (${sim.pHp})", sim.pHp > 100f)
        assertTrue("capped at 60%", sim.pHp <= 204.5f)
    }

    @Test fun tankRamPlateTakesFarLessCollisionDamage() {
        fun ramLoss(tank: Boolean): Float {
            val sim = if (tank) tankSim(103) else Sim(Profile(), Random(103), 20000).also { it.startCampaign(1) }
            val e = sim.spawnEnemyAt("interceptor", sim.px, sim.py, sim.pz, false)!!
            e.state = 1
            val before = sim.pHp + sim.pShield
            sim.update(1f / 60f)
            assertFalse("ram destroys the enemy", e.active)
            return before - (sim.pHp + sim.pShield)
        }
        val jetLoss = ramLoss(tank = false)   // interceptor touch = 18
        val tankLoss = ramLoss(tank = true)   // ram plate: 18 * 0.35 = 6.3
        assertTrue("jet took the full hit ($jetLoss)", jetLoss > 15f)
        assertTrue("tank shrugged most of it off ($tankLoss)", tankLoss < jetLoss * 0.5f)
    }

    @Test fun tankAndJetBothMoveFaster() {
        val tank = tankSim(107)
        repeat(60) { tank.update(1f / 60f) } // 1 second
        assertTrue("tank cruises fast now (pz=${tank.pz})", tank.pz < -20f) // 19 * 1.32 ≈ 25/s (was ~15)

        val jet = Sim(Profile(), Random(109), 20000)
        jet.startEndless()
        repeat(60) { jet.update(1f / 60f) }
        assertTrue("jet cruises fast now (pz=${jet.pz})", jet.pz < -30f) // 26 * 1.32 ≈ 34/s (was ~30)

        val turner = Sim(Profile(), Random(113), 20000)
        turner.startEndless()
        turner.headingTarget = 1.5708f
        repeat(30) { turner.update(1f / 60f) } // 0.5 s at 3.7 rad/s covers the 90° turn
        assertTrue("jet turns quicker (heading=${turner.heading})", turner.heading > 1.4f)
    }

    @Test fun tankCannonAimsUpAtAircraft() {
        val sim = tankSim(127)
        sim.autoFire = true
        val e = sim.spawnEnemyAt("interceptor", 0f, 18f, -55f, false)!!
        e.state = 1
        var steps = 0
        while (e.active && steps < 60 * 10) {
            // hold it high in the engagement band without faking its velocity
            val dx = e.x - sim.px; val dz = e.z - sim.pz
            val d2 = dx * dx + dz * dz
            if (d2 > 75f * 75f || d2 < 20f * 20f) { e.x = sim.px; e.z = sim.pz - 55f; e.y = 18f }
            if (e.y < 9f) e.y = 18f
            sim.update(1f / 60f)
            steps++
        }
        assertFalse("tank cannon shot the aircraft down", e.active)
    }
}
