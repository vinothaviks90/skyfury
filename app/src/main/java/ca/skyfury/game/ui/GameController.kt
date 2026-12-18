package ca.skyfury.game.ui

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ca.skyfury.game.audio.AudioEngine
import ca.skyfury.game.gl.GameRenderer
import ca.skyfury.game.sim.Aircraft
import ca.skyfury.game.sim.HudSnapshot
import ca.skyfury.game.sim.Profile
import ca.skyfury.game.sim.RunSummary
import ca.skyfury.game.sim.SaveCodec
import ca.skyfury.game.sim.Sim
import ca.skyfury.game.sim.SimEvent
import ca.skyfury.game.sim.SpecialKind
import ca.skyfury.game.sim.UpgradeTrack
import ca.skyfury.game.sim.Upgrades
import java.io.File
import kotlin.random.Random

enum class Screen { SPLASH, MENU, HANGAR, LEVELS, GAME, PAUSE, GAMEOVER, VICTORY, UPGRADES, STATS, SETTINGS, TUTORIAL }

/**
 * Owns the profile, the simulation, the renderer and the audio engine, and
 * mediates between the GL thread and Compose. All sim mutations from the UI
 * are posted onto the GL thread via queueEvent; HUD state is polled.
 */
class GameController(private val appContext: Context) {
    private val saveFile = File(appContext.filesDir, "skyfury-save.txt")
    val profile: Profile = loadProfile()
    val audio = AudioEngine()
    val sim = Sim(profile, Random.Default, System.currentTimeMillis() / 86_400_000L)

    var glError by mutableStateOf<String?>(null)
    private var glErrorCopied = false

    var screen by mutableStateOf(Screen.SPLASH)
    var hud by mutableStateOf(sim.snapshot())
    var summary by mutableStateOf<RunSummary?>(null)
    var currentLevel by mutableStateOf(1)
    var endlessMode by mutableStateOf(false)
    var hasStartedRun by mutableStateOf(false)

    private var glView: GLSurfaceView? = null
    private var renderer: GameRenderer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastGunSfxMs = 0L

    // joystick state (-1..1), written by the UI
    @Volatile var joyX = 0f
    @Volatile var joyY = 0f

    private fun loadProfile(): Profile {
        return try {
            if (saveFile.exists()) SaveCodec.decode(saveFile.readText()) ?: Profile() else Profile()
        } catch (e: Exception) { Profile() }
    }

    fun save() {
        try { saveFile.writeText(SaveCodec.encode(profile)) } catch (e: Exception) { }
        applySettings()
    }

    fun applySettings() {
        val s = profile.settings
        audio.musicVolume = s.musicVolume
        audio.sfxVolume = s.sfxVolume
        audio.engineVolume = s.engineVolume
        renderer?.quality = s.quality
        renderer?.fpsCap30 = s.fpsCap30
        renderer?.reducedShake = s.reducedShake
    }

    fun attachGl(view: GLSurfaceView) {
        if (glView === view) return
        glView = view
        if (renderer == null) {
            renderer = GameRenderer(sim, ::onSimEvents)
        }
        view.setEGLContextClientVersion(2)
        view.preserveEGLContextOnPause = true
        view.setRenderer(renderer)
        view.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        renderer?.paused = true
        renderer?.attractMode = true
        applySettings()
    }

    private fun queueSim(action: () -> Unit) {
        val v = glView
        if (v != null) v.queueEvent { action() } else action()
    }

    // ------------------------------------------------------------ run control

    fun startCampaign(level: Int) {
        currentLevel = level
        endlessMode = false
        summary = null
        sim.autoFire = profile.settings.autoFire
        queueSim { sim.startCampaign(level) }
        beginRunUi()
    }

    fun startEndless() {
        endlessMode = true
        summary = null
        sim.autoFire = profile.settings.autoFire
        queueSim { sim.startEndless() }
        beginRunUi()
    }

    private fun beginRunUi() {
        hasStartedRun = true
        renderer?.paused = false
        renderer?.attractMode = false
        audio.musicMode = AudioEngine.MODE_GAME
        screen = Screen.GAME
    }

    fun pauseGame() {
        if (screen != Screen.GAME) return
        renderer?.paused = true
        screen = Screen.PAUSE
        save()
    }

    fun resumeGame() {
        renderer?.paused = false
        screen = Screen.GAME
    }

    fun quitToMenu() {
        queueSim { sim.abortRun() }
        renderer?.paused = true
        renderer?.attractMode = true
        audio.musicMode = AudioEngine.MODE_MENU
        screen = Screen.MENU
        save()
    }

    fun restartRun() {
        if (endlessMode) startEndless() else startCampaign(currentLevel)
    }

    fun nextLevel() {
        startCampaign(currentLevel + 1)
    }

    // ------------------------------------------------------------ input

    @Volatile private var steerSign = 1f
    fun steerSign(): Float = steerSign

    /** Drag steering for the free-roam arena: horizontal drag turns the
     *  vehicle, vertical drag climbs/dives (jets) — the tank ignores climb. */
    fun dragSteer(dxWorld: Float, dyWorld: Float) {
        val sens = profile.settings.sensitivity
        if (dxWorld > 0.5f) steerSign = 1f else if (dxWorld < -0.5f) steerSign = -1f
        sim.headingTarget += dxWorld * 0.08f * sens
        sim.altTarget = (sim.altTarget + dyWorld * 1.25f * sens).coerceIn(Sim.ALT_MIN, Sim.ALT_MAX)
    }

    fun dash(dir: Float) { queueSim { sim.tryDash(dir) } }
    fun fireNitrogen() { queueSim { sim.trySpecial(false) } }
    fun fireSpecial() { queueSim { sim.trySpecial(true) } }
    fun setFireHeld(held: Boolean) { sim.fireHeld = held }
    fun setBoostHeld(held: Boolean) { sim.boostHeld = held }

    // control-bar steering (hold-to-turn / hold-to-climb), applied in tick()
    @Volatile var turnHeld = 0f
        private set
    @Volatile var pitchHeld = 0f
        private set
    fun setTurnHeld(dir: Float, held: Boolean) {
        turnHeld = if (held) dir else if (turnHeld == dir) 0f else turnHeld
    }
    fun setPitchHeld(dir: Float, held: Boolean) {
        pitchHeld = if (held) dir else if (pitchHeld == dir) 0f else pitchHeld
    }

    // ------------------------------------------------------------ meta actions

    fun selectAircraft(id: String) {
        profile.selectedAircraft = id
        audio.playSfx("ui")
        save()
    }

    /** Buys the vehicle with collected-coin credits and selects it. */
    fun buyAircraft(id: String): Boolean {
        if (!profile.tryBuy(Aircraft.def(id))) { audio.playSfx("ui"); return false }
        selectAircraft(id)
        return true
    }

    fun selectSpecial(kind: SpecialKind) {
        profile.selectedSpecial = kind.name
        audio.playSfx("ui")
        save()
    }

    fun buyUpgrade(track: UpgradeTrack): Boolean {
        val level = profile.upgradeLevel(track)
        if (level >= Upgrades.MAX_LEVEL) return false
        val cost = Upgrades.cost(track, level)
        if (profile.tokens < cost) return false
        profile.tokens -= cost
        profile.upgrades[track] = level + 1
        audio.playSfx("pickup")
        save()
        return true
    }

    // ------------------------------------------------------------ per-frame tick (main thread)

    /** Called ~12x/sec from the UI loop: HUD refresh, joystick, end-of-run. */
    fun tick() {
        if (!glErrorCopied) {
            GameRenderer.lastError?.let {
                glErrorCopied = true
                glError = it
                try {
                    appContext.getSharedPreferences("skyfury-diag", Context.MODE_PRIVATE)
                        .edit().putString("gl_error", it).commit()
                } catch (e: Exception) { }
            }
        }
        if (screen == Screen.GAME || screen == Screen.PAUSE || screen == Screen.GAMEOVER || screen == Screen.VICTORY) {
            hud = sim.snapshot()
            if (screen == Screen.GAME) {
                // the circle stick is always live on the game screen
                sim.headingTarget += joyX * 0.38f
                sim.altTarget = (sim.altTarget + joyY * 3.2f).coerceIn(Sim.ALT_MIN, Sim.ALT_MAX)
            }
            if (screen == Screen.GAME && (turnHeld != 0f || pitchHeld != 0f)) {
                sim.headingTarget += turnHeld * 0.23f
                sim.altTarget = (sim.altTarget + pitchHeld * 3.4f).coerceIn(Sim.ALT_MIN, Sim.ALT_MAX)
            }
            val s = sim.summary
            if (s != null && summary !== s && (screen == Screen.GAME || screen == Screen.PAUSE)) {
                summary = s
                renderer?.paused = false // let the world keep drifting behind the summary
                audio.musicMode = AudioEngine.MODE_MENU
                audio.playSfx(if (s.victory) "victory" else "defeat")
                screen = if (s.victory) Screen.VICTORY else Screen.GAMEOVER
                save()
            }
        }
    }

    // ------------------------------------------------------------ audio event mapping (GL thread)

    private fun onSimEvents(events: List<SimEvent>) {
        for (e in events) {
            when (e) {
                is SimEvent.Explosion -> audio.playSfx(if (e.big) "explosion_big" else "explosion")
                is SimEvent.Muzzle -> {
                    val now = System.currentTimeMillis()
                    if (now - lastGunSfxMs > 115) {
                        lastGunSfxMs = now
                        audio.playSfx(if (sim.weaponTier >= 4) "plasma" else "laser")
                    }
                }
                is SimEvent.SpecialFired -> audio.playSfx(
                    when (e.kind) {
                        SpecialKind.NITROGEN -> "freeze"
                        SpecialKind.PLASMA_BOMB -> "explosion_big"
                        SpecialKind.EMP -> "emp"
                        SpecialKind.HOMING -> "plasma"
                        SpecialKind.LIGHTNING -> "lightning"
                        SpecialKind.ORBITAL -> "alarm"
                        SpecialKind.SIEGE_BARRAGE -> "explosion_big"
                    }
                )
                is SimEvent.Beam -> audio.playSfx("explosion_big")
                is SimEvent.PlayerHit -> audio.playSfx("hit")
                is SimEvent.PlayerDeath -> audio.playSfx("explosion_big")
                is SimEvent.Dash -> audio.playSfx("dash")
                is SimEvent.PickupCollected -> audio.playSfx("pickup")
                is SimEvent.BossSpawned -> { audio.playSfx("alarm"); audio.musicMode = AudioEngine.MODE_BOSS }
                is SimEvent.BossPhase -> audio.playSfx("alarm")
                is SimEvent.BossDefeated -> audio.musicMode = AudioEngine.MODE_GAME
                else -> { }
            }
        }
    }
}
