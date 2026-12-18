package ca.skyfury.game.ui

import android.opengl.GLSurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import ca.skyfury.game.audio.AudioEngine
import ca.skyfury.game.sim.Aircraft
import ca.skyfury.game.sim.Levels
import ca.skyfury.game.sim.SpecialKind
import ca.skyfury.game.sim.Specials
import ca.skyfury.game.sim.UpgradeTrack
import ca.skyfury.game.sim.Upgrades
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

val INK = Color(0xFF05070F)
val PANEL = Color(0xD90B1226)
val PANEL_LIGHT = Color(0xFF16213D)
val CYAN = Color(0xFF37D5F5)
val GOLD = Color(0xFFFFC44D)
val DANGER = Color(0xFFFF5252)
val GOOD = Color(0xFF58E06C)
val TEXT_DIM = Color(0xFF9FB3D9)

@Composable
fun SkyFuryApp(controller: GameController) {
    LaunchedEffect(Unit) {
        while (true) {
            controller.tick()
            delay(80)
        }
    }
    LaunchedEffect(controller.screen) {
        if (controller.screen == Screen.SPLASH) {
            delay(1700)
            if (controller.screen == Screen.SPLASH) {
                controller.audio.musicMode = AudioEngine.MODE_MENU
                controller.screen = Screen.MENU
            }
        }
    }
    Box(Modifier.fillMaxSize().background(INK)) {
        AndroidView(
            factory = { ctx -> GLSurfaceView(ctx).also { controller.attachGl(it) } },
            modifier = Modifier.fillMaxSize()
        )
        when (controller.screen) {
            Screen.SPLASH -> SplashScreen()
            Screen.MENU -> MainMenu(controller)
            Screen.HANGAR -> HangarScreen(controller)
            Screen.LEVELS -> LevelSelectScreen(controller)
            Screen.GAME -> GameScreen(controller)
            Screen.PAUSE -> { GameScreen(controller); PauseScreen(controller) }
            Screen.GAMEOVER -> EndScreen(controller, victory = false)
            Screen.VICTORY -> EndScreen(controller, victory = true)
            Screen.UPGRADES -> UpgradesScreen(controller)
            Screen.STATS -> StatsScreen(controller)
            Screen.SETTINGS -> SettingsScreen(controller)
            Screen.TUTORIAL -> TutorialScreen(controller)
        }
        controller.glError?.let { err ->
            Column(
                Modifier.fillMaxSize().background(Color(0xE6000000)).padding(14.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("3D ERROR — screenshot this whole screen", color = DANGER, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(err, color = Color.White, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.height(12.dp))
                MenuButton("Close") { controller.glError = null }
            }
        }
    }
}

@Composable
fun SplashScreen() {
    Box(Modifier.fillMaxSize().background(INK), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("SKYFURY", color = CYAN, fontSize = 54.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Text("A L I E N   I N V A S I O N", color = GOLD, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(18.dp))
            CircularProgressIndicator(color = CYAN, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
fun MenuButton(label: String, color: Color = PANEL_LIGHT, textColor: Color = Color.White, highlight: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .then(if (highlight) Modifier.border(2.dp, GOLD, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() }
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun MainMenu(controller: GameController) {
    val p = controller.profile
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x9905070F), Color(0xE605070F))))) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("SKYFURY", color = CYAN, fontSize = 46.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Text("ALIEN INVASION", color = GOLD, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "High score ${"%,d".format(p.highScore)}   •   Best endless wave ${p.bestEndlessWave}   •   Credits ${"%,d".format(p.credits)}   •   Tokens ${p.tokens}",
                color = TEXT_DIM, fontSize = 13.sp
            )
            Spacer(Modifier.height(12.dp))
            Column(Modifier.width(340.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                MenuButton("▶   CAMPAIGN", color = Color(0xFF0E4D64), highlight = true) { controller.screen = Screen.LEVELS }
                MenuButton("♾   ENDLESS INVASION") { controller.startEndless() }
                MenuButton("🚀   HANGAR — ${Aircraft.def(p.selectedAircraft).displayName}") { controller.screen = Screen.HANGAR }
                MenuButton("🛡   PLAY AS TANK", color = Color(0xFF4D3B0E), highlight = true) {
                    controller.selectAircraft("tank")
                    controller.screen = Screen.LEVELS
                }
                MenuButton("⬆   UPGRADES") { controller.screen = Screen.UPGRADES }
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.weight(1f)) { MenuButton("📊  STATS") { controller.screen = Screen.STATS } }
                    Box(Modifier.weight(1f)) { MenuButton("⚙  SETTINGS") { controller.screen = Screen.SETTINGS } }
                }
                MenuButton(if (p.tutorialSeen) "❓   HOW TO PLAY" else "❓   HOW TO PLAY — START HERE", highlight = !p.tutorialSeen) {
                    controller.screen = Screen.TUTORIAL
                }
            }
            Spacer(Modifier.weight(1f))
            Text("100% offline • no ads • no accounts • unlimited ammo, always", color = TEXT_DIM, fontSize = 11.sp)
        }
    }
}

@Composable
fun ScreenScaffold(title: String, onBack: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xE605070F), Color(0xF205070F))))) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(PANEL_LIGHT).clickable { onBack() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("◀ BACK", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                Spacer(Modifier.width(16.dp))
                Text(title, color = CYAN, fontSize = 24.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun StatBar(label: String, frac: Float, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TEXT_DIM, fontSize = 11.sp, modifier = Modifier.width(52.dp))
        LinearProgressIndicator(
            progress = { frac.coerceIn(0f, 1f) }, color = color,
            trackColor = Color(0xFF26314F), modifier = Modifier.width(86.dp).height(7.dp).clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
fun HangarScreen(controller: GameController) {
    val p = controller.profile
    ScreenScaffold("HANGAR", onBack = { controller.screen = Screen.MENU }) {
        Text("Balance 🪙 ${"%,d".format(p.credits)} credits • Lifetime ${"%,d".format(p.lifetimeCredits)} • Boss kills ${p.bossKills} • Highest level cleared ${p.highestLevelCompleted}",
            color = TEXT_DIM, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Text("◀  Swipe the cards sideways — 8 vehicles: 7 jets + the Battle Tank  ▶", color = CYAN, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.weight(1f)) {
            items(Aircraft.ALL) { def ->
                val unlocked = p.isUnlocked(def)
                val selected = p.selectedAircraft == def.id
                Column(
                    Modifier.width(228.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Color(0xFF123B4D) else PANEL)
                        .border(if (selected) 2.dp else 0.dp, if (selected) CYAN else Color.Transparent, RoundedCornerShape(14.dp))
                        .padding(13.dp)
                ) {
                    Text(def.displayName, color = if (unlocked) Color.White else TEXT_DIM, fontSize = 19.sp, fontWeight = FontWeight.Black)
                    Text(def.tagline, color = TEXT_DIM, fontSize = 11.5.sp)
                    Spacer(Modifier.height(8.dp))
                    StatBar("HULL", def.hull / 400f, GOOD)
                    StatBar("SHIELD", def.shield / 170f, CYAN)
                    StatBar("SPEED", def.speed / 36f, GOLD)
                    StatBar("FIRE", def.fireRate / 12f + def.gunDamage / 60f, DANGER)
                    Spacer(Modifier.height(6.dp))
                    Text("Signature special: ${Specials.def(def.special).displayName}", color = CYAN, fontSize = 11.5.sp)
                    Spacer(Modifier.weight(1f))
                    if (unlocked) {
                        MenuButton(if (selected) "✓ SELECTED" else "SELECT", color = if (selected) Color(0xFF0E4D64) else PANEL_LIGHT) {
                            controller.selectAircraft(def.id)
                        }
                    } else {
                        if (def.unlockCredits > 0 && p.credits >= def.unlockCredits) {
                            MenuButton("BUY — 🪙 ${"%,d".format(def.unlockCredits)}", color = Color(0xFF7A5B12)) {
                                controller.buyAircraft(def.id)
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Text("🔒 UNLOCK", color = GOLD, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (def.unlockCredits > 0) Text("• ${"%,d".format(p.lifetimeCredits)} / ${"%,d".format(def.unlockCredits)} lifetime credits", color = TEXT_DIM, fontSize = 11.sp)
                        if (def.unlockLevel > 0) Text("• clear campaign level ${def.unlockLevel} (${p.highestLevelCompleted}/${def.unlockLevel})", color = TEXT_DIM, fontSize = 11.sp)
                        if (def.unlockBossKills > 0) Text("• ${p.bossKills} / ${def.unlockBossKills} boss kills", color = TEXT_DIM, fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("SPECIAL WEAPON — SLOT B  (the N₂ nitrogen bomb is always ready on its own button)", color = GOLD, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SpecialKind.values().filter { it != SpecialKind.SIEGE_BARRAGE || p.selectedAircraft == "tank" }) { kind ->
                val def = Specials.def(kind)
                val selected = p.selectedSpecial == kind.name
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFF0E4D64) else PANEL)
                        .border(if (selected) 1.5.dp else 0.dp, CYAN, RoundedCornerShape(10.dp))
                        .clickable { controller.selectSpecial(kind) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column {
                        Text(def.displayName, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${def.energyCost.toInt()} energy • ${def.cooldownSec.toInt()}s cooldown", color = TEXT_DIM, fontSize = 10.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun LevelSelectScreen(controller: GameController) {
    val p = controller.profile
    ScreenScaffold("CAMPAIGN", onBack = { controller.screen = Screen.MENU }) {
        Text("Cleared up to level ${p.highestLevelCompleted}. Every 5th level ends with a capital-ship boss.",
            color = TEXT_DIM, fontSize = 12.5.sp)
        Spacer(Modifier.height(8.dp))
        val maxLevel = p.highestLevelCompleted + 1
        LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.weight(1f)) {
            items((1..maxLevel).toList()) { n ->
                val def = Levels.def(n)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PANEL)
                        .clickable { controller.startCampaign(n) }.padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("LV $n", color = GOLD, fontWeight = FontWeight.Black, fontSize = 17.sp, modifier = Modifier.width(58.dp))
                    Column(Modifier.weight(1f)) {
                        Text(def.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.5.sp)
                        Text(def.intro, color = TEXT_DIM, fontSize = 11.5.sp)
                        Text("Theme: ${def.theme.name.lowercase()} • ${def.waves} waves" + (def.bossId?.let { " • BOSS" } ?: ""),
                            color = CYAN, fontSize = 11.sp)
                    }
                    if (n <= p.highestLevelCompleted) Text("✓ CLEARED", color = GOOD, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    else Text("▶", color = CYAN, fontSize = 20.sp)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        MenuButton("♾   ENDLESS INVASION — how long can you last?", color = Color(0xFF4D0E2E)) { controller.startEndless() }
    }
}

@Composable
fun HoldButton(label: String, size: Int, color: Color, onHold: (Boolean) -> Unit) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(color.copy(alpha = 0.75f))
            .border(1.5.dp, Color.White.copy(alpha = 0.5f), CircleShape)
            .pointerInput(label) {
                detectTapGestures(onPress = {
                    onHold(true)
                    tryAwaitRelease()
                    onHold(false)
                })
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Black, fontSize = (size / 4.4).sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun SpecialButton(label: String, sub: String, cdFrac: Float, ready: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(74.dp).clip(CircleShape).background(PANEL.copy(alpha = 0.85f))
            .border(2.dp, if (ready) color else Color(0xFF3A4670), CircleShape)
            .clickable(enabled = ready) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (cdFrac > 0f) {
            CircularProgressIndicator(progress = { 1f - cdFrac }, color = color, trackColor = Color.Transparent,
                modifier = Modifier.size(66.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = if (ready) Color.White else TEXT_DIM, fontWeight = FontWeight.Black, fontSize = 15.sp)
            Text(sub, color = TEXT_DIM, fontSize = 8.5.sp)
        }
    }
}

@Composable
fun HudBar(label: String, frac: Float, color: Color, widthDp: Int = 148) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(46.dp))
        LinearProgressIndicator(
            progress = { frac.coerceIn(0f, 1f) }, color = color, trackColor = Color(0xAA101828),
            modifier = Modifier.width(widthDp.dp).height(10.dp).clip(RoundedCornerShape(5.dp))
        )
    }
}

@Composable
fun GameScreen(controller: GameController) {
    val hud = controller.hud
    val settings = controller.profile.settings
    var layerW by remember { mutableStateOf(1f) }
    var layerH by remember { mutableStateOf(1f) }
    Box(Modifier.fillMaxSize()) {
        // steering layer (below the buttons)
        Box(
            Modifier.fillMaxSize()
                .onSizeChanged { layerW = it.width.toFloat(); layerH = it.height.toFloat() }
                .pointerInput(Unit) {
                    detectDragGestures { _, drag ->
                        controller.dragSteer(drag.x / layerW * 54f, -drag.y / layerH * 32f)
                    }
                }
        )
        // low-hull warning vignette
        if (hud.hpFrac < 0.35f && hud.hpFrac > 0f) {
            Box(Modifier.fillMaxSize().border(6.dp, DANGER.copy(alpha = 0.25f + 0.35f * (0.35f - hud.hpFrac))))
        }
        // ---- top HUD ----
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("SCORE ${"%,d".format(hud.score)}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp)
                    Text("🪙 ${hud.coins} coins", color = GOLD, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    if (hud.combo > 1) {
                        Text("COMBO x${hud.combo}  •  MULT ${(hud.multiplier100 / 100f)}x", color = GOLD, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    Text("GUN Lv.${hud.weaponTier}", color = CYAN, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (hud.endless) "WAVE ${hud.wave}" else "WAVE ${hud.wave} / ${hud.wavesTotal}",
                        color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp
                    )
                    Text("hostiles: ${hud.enemiesLeft}", color = TEXT_DIM, fontSize = 11.sp)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopEnd) {
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(PANEL.copy(alpha = 0.8f))
                            .clickable { controller.pauseGame() }.padding(horizontal = 15.dp, vertical = 8.dp)
                    ) { Text("❚❚", color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp) }
                }
            }
            if (hud.bossName != null) {
                Spacer(Modifier.height(4.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("☠ ${hud.bossName}", color = DANGER, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    LinearProgressIndicator(
                        progress = { hud.bossHpFrac }, color = DANGER, trackColor = Color(0xAA2A0E14),
                        modifier = Modifier.width(330.dp).height(9.dp).clip(RoundedCornerShape(5.dp))
                    )
                }
            }
            if (hud.announce.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(hud.announce, color = GOLD, fontWeight = FontWeight.Black, fontSize = 17.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        // ---- bottom-left: status bars + joystick ----
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            HudBar("HULL", hud.hpFrac, if (hud.hpFrac < 0.3f) DANGER else GOOD)
            HudBar("SHIELD", hud.shieldFrac, CYAN)
            HudBar("ENERGY", hud.energy / 100f, GOLD)
            Spacer(Modifier.height(4.dp))
            Joystick(controller)
            Text("◉ MOVE — thumb stick", color = TEXT_DIM, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        }
        // ---- bottom-right: weapons & moves ----
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Bottom
        ) {
            if (!settings.autoFire) {
                HoldButton("FIRE", 84, DANGER) { controller.setFireHeld(it) }
            }
            HoldButton("BOOST", 62, Color(0xFF7A4D0E)) { controller.setBoostHeld(it) }
            SpecialButton("DASH", if (hud.dashCdFrac > 0f) "…" else "ready", hud.dashCdFrac, hud.dashCdFrac <= 0f, CYAN) {
                controller.dash(controller.steerSign())
            }
            SpecialButton("N₂", "45 energy", hud.nitroCdFrac, hud.nitroCdFrac <= 0f && hud.energy >= 45f, Color(0xFF6FC3FF)) {
                controller.fireNitrogen()
            }
            SpecialButton(
                when (hud.specialKind) {
                    SpecialKind.NITROGEN -> "N₂+"; SpecialKind.PLASMA_BOMB -> "PLASMA"; SpecialKind.EMP -> "EMP"
                    SpecialKind.HOMING -> "MSL"; SpecialKind.LIGHTNING -> "ARC"; SpecialKind.ORBITAL -> "ORBIT"
                    SpecialKind.SIEGE_BARRAGE -> "SIEGE"
                },
                "${Specials.def(hud.specialKind).energyCost.toInt()} energy",
                hud.specialCdFrac, hud.specialCdFrac <= 0f && hud.energy >= Specials.def(hud.specialKind).energyCost, GOLD
            ) { controller.fireSpecial() }
        }
        // ---- bottom-center: control bar (hold to steer) ----
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(30.dp)).background(PANEL.copy(alpha = 0.72f)).padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HoldButton("◀", 58, Color(0xFF274B63)) { controller.setTurnHeld(-1f, it) }
                HoldButton("▶", 58, Color(0xFF274B63)) { controller.setTurnHeld(1f, it) }
                if (!controller.sim.aircraft.ground) {
                    HoldButton("▲", 58, Color(0xFF2E5E46)) { controller.setPitchHeld(1f, it) }
                    HoldButton("▼", 58, Color(0xFF2E5E46)) { controller.setPitchHeld(-1f, it) }
                }
            }
            Text("CONTROL BAR", color = TEXT_DIM, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Joystick(controller: GameController) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.size(134.dp).clip(CircleShape).background(Color(0x59000000)).border(2.dp, Color.White.copy(alpha = 0.6f), CircleShape)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { knob = Offset.Zero; controller.joyX = 0f; controller.joyY = 0f },
                    onDragCancel = { knob = Offset.Zero; controller.joyX = 0f; controller.joyY = 0f }
                ) { change, _ ->
                    val c = Offset(size.width / 2f, size.height / 2f)
                    var d = change.position - c
                    val max = size.width / 2.6f
                    if (d.getDistance() > max) d = d / d.getDistance() * max
                    knob = d
                    controller.joyX = d.x / max
                    controller.joyY = -d.y / max
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.offset { IntOffset(knob.x.roundToInt(), knob.y.roundToInt()) }
                .size(56.dp).clip(CircleShape).background(CYAN.copy(alpha = 0.65f))
                .border(1.5.dp, Color.White.copy(alpha = 0.5f), CircleShape)
        )
    }
}

@Composable
fun PauseScreen(controller: GameController) {
    Box(Modifier.fillMaxSize().background(Color(0xB305070F)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(300.dp)) {
            Text("PAUSED", color = CYAN, fontSize = 32.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            Spacer(Modifier.height(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                MenuButton("▶  RESUME", color = Color(0xFF0E4D64)) { controller.resumeGame() }
                MenuButton("↻  RESTART") { controller.restartRun() }
                MenuButton("⚙  SETTINGS") { controller.screen = Screen.SETTINGS }
                MenuButton("✕  ABANDON RUN", color = Color(0xFF4D1420)) { controller.quitToMenu() }
            }
            Text("Progress is banked even if you abandon.", color = TEXT_DIM, fontSize = 11.sp)
        }
    }
}

@Composable
fun EndScreen(controller: GameController, victory: Boolean) {
    val s = controller.summary
    Box(Modifier.fillMaxSize().background(Color(0xC905070F)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(430.dp).clip(RoundedCornerShape(18.dp)).background(PANEL).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(if (victory) "MISSION COMPLETE" else "SHIP DESTROYED",
                color = if (victory) GOOD else DANGER, fontSize = 27.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            if (s != null) {
                Spacer(Modifier.height(8.dp))
                EndRow("Final score", "%,d".format(s.score))
                EndRow(if (s.endless) "Wave reached" else "Waves cleared", "${s.wave}")
                EndRow("Kills", "${s.kills}")
                EndRow("Best combo", "x${s.bestCombo}")
                EndRow("Accuracy", "${s.accuracy}%")
                EndRow("Boss kills", "${s.bossKills}")
                EndRow("Coins collected", "🪙 ${s.coinsCollected}  (+${"%,d".format(s.coinsCollected * 10)} credits)")
                EndRow("Credits earned", "+${"%,d".format(s.creditsEarned)}")
                EndRow("Upgrade tokens", "+${s.tokensEarned}")
                for (n in s.news) {
                    Text("★ $n", color = GOLD, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Box(Modifier.weight(1f)) { MenuButton("↻ RETRY") { controller.restartRun() } }
                    if (victory && !s.endless) {
                        Box(Modifier.weight(1f)) { MenuButton("NEXT ▶", color = Color(0xFF0E4D64)) { controller.nextLevel() } }
                    }
                    Box(Modifier.weight(1f)) { MenuButton("MENU") { controller.quitToMenu() } }
                }
            } else {
                Text("…", color = TEXT_DIM)
            }
        }
    }
}

@Composable
fun EndRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.5.dp)) {
        Text(label, color = TEXT_DIM, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
    }
}

@Composable
fun UpgradesScreen(controller: GameController) {
    val p = controller.profile
    ScreenScaffold("UPGRADES", onBack = { controller.screen = Screen.MENU }) {
        Text("Upgrade tokens: ${p.tokens}  — tokens drop from destroyed enemies and are banked after every run.",
            color = GOLD, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(UpgradeTrack.values().toList()) { track ->
                val level = p.upgradeLevel(track)
                val maxed = level >= Upgrades.MAX_LEVEL
                val cost = if (maxed) 0 else Upgrades.cost(track, level)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PANEL).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            when (track) {
                                UpgradeTrack.HULL -> "Reinforced Hull  (+12% HP / level)"
                                UpgradeTrack.FIREPOWER -> "Weapon Calibration  (+10% damage / level)"
                                UpgradeTrack.ENGINE -> "Engine Tuning  (+7% handling / level)"
                                UpgradeTrack.SHIELD -> "Shield Amplifier  (+12% shield / level)"
                            },
                            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (i in 0 until Upgrades.MAX_LEVEL) {
                                Box(Modifier.size(15.dp).clip(RoundedCornerShape(3.dp))
                                    .background(if (i < level) GOLD else Color(0xFF26314F)))
                            }
                        }
                    }
                    if (maxed) {
                        Text("MAX", color = GOOD, fontWeight = FontWeight.Black, fontSize = 15.sp)
                    } else {
                        MenuButtonSmall("BUY — $cost⬡", enabled = p.tokens >= cost) { controller.buyUpgrade(track) }
                    }
                }
            }
        }
    }
}

@Composable
fun MenuButtonSmall(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (enabled) Color(0xFF0E4D64) else Color(0xFF1A2338))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) { Text(label, color = if (enabled) Color.White else TEXT_DIM, fontWeight = FontWeight.Bold, fontSize = 13.5.sp) }
}

val ACHIEVEMENT_LABELS = mapOf(
    "first_flight" to "First Flight",
    "ace_100" to "Century Ace — 100 kills",
    "ace_1000" to "Sky Legend — 1,000 kills",
    "boss_slayer" to "Boss Slayer",
    "boss_hunter" to "Boss Hunter — 5 boss kills",
    "endless_10" to "Endless Ten — wave 10 survived",
    "combo_25" to "Combo Master — 25x chain",
    "rich" to "War Chest — 20,000 lifetime credits"
)

@Composable
fun StatsScreen(controller: GameController) {
    val p = controller.profile
    ScreenScaffold("STATISTICS", onBack = { controller.screen = Screen.MENU }) {
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("HIGH SCORE", "%,d".format(p.highScore), Modifier.weight(1f))
                    StatCard("BEST WAVE (ENDLESS)", "${p.bestEndlessWave}", Modifier.weight(1f))
                    StatCard("TOTAL KILLS", "%,d".format(p.totalKills), Modifier.weight(1f))
                    StatCard("BOSS KILLS", "${p.bossKills}", Modifier.weight(1f))
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("RUNS FLOWN", "${p.totalRuns}", Modifier.weight(1f))
                    StatCard("BEST COMBO", "x${p.bestComboEver}", Modifier.weight(1f))
                    StatCard("LIFETIME CREDITS", "%,d".format(p.lifetimeCredits), Modifier.weight(1f))
                    StatCard("LEVELS CLEARED", "${p.highestLevelCompleted}", Modifier.weight(1f))
                }
            }
            item { Text("ACHIEVEMENTS", color = GOLD, fontWeight = FontWeight.Black, fontSize = 15.sp) }
            items(ACHIEVEMENT_LABELS.entries.toList()) { (id, label) ->
                val got = id in p.achievements
                Text((if (got) "★ " else "☆ ") + label, color = if (got) GOLD else TEXT_DIM, fontSize = 13.5.sp)
            }
            item { Text("LOCAL LEADERBOARD — TOP RUNS ON THIS DEVICE", color = GOLD, fontWeight = FontWeight.Black, fontSize = 15.sp) }
            if (p.leaderboard.isEmpty()) {
                item { Text("No runs yet. The sky awaits.", color = TEXT_DIM, fontSize = 13.sp) }
            } else {
                items(p.leaderboard) { rec ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PANEL).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("%,d".format(rec.score), color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            if (rec.endless) "Endless • wave ${rec.wave}" else "Level ${rec.level} • wave ${rec.wave}",
                            color = TEXT_DIM, fontSize = 12.5.sp
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(java.time.LocalDate.ofEpochDay(rec.dateEpochDay).toString(), color = TEXT_DIM, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(PANEL).padding(12.dp)) {
        Text(label, color = TEXT_DIM, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
        Text(value, color = Color.White, fontWeight = FontWeight.Black, fontSize = 19.sp)
    }
}

@Composable
fun SettingsScreen(controller: GameController) {
    val s = controller.profile.settings
    var music by remember { mutableStateOf(s.musicVolume) }
    var sfx by remember { mutableStateOf(s.sfxVolume) }
    var engine by remember { mutableStateOf(s.engineVolume) }
    var sens by remember { mutableStateOf(s.sensitivity) }
    var autoFire by remember { mutableStateOf(s.autoFire) }
    var joystick by remember { mutableStateOf(s.virtualJoystick) }
    var quality by remember { mutableStateOf(s.quality) }
    var fps30 by remember { mutableStateOf(s.fpsCap30) }
    var reducedShake by remember { mutableStateOf(s.reducedShake) }
    val backTarget = if (controller.hasStartedRun && controller.summary == null) Screen.PAUSE else Screen.MENU
    ScreenScaffold("SETTINGS", onBack = { controller.save(); controller.screen = backTarget }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SettingSlider("Music volume", music) { music = it; s.musicVolume = it; controller.applySettings() }
            SettingSlider("Sound effects volume", sfx) { sfx = it; s.sfxVolume = it; controller.applySettings() }
            SettingSlider("Engine volume", engine) { engine = it; s.engineVolume = it; controller.applySettings() }
            SettingSlider("Control sensitivity", sens, 0.5f..2f) { sens = it; s.sensitivity = it }
            SettingSwitch("Auto-fire (hold nothing, guns always hot)", autoFire) { autoFire = it; s.autoFire = it; controller.sim.autoFire = it }
            SettingSwitch("Circle thumb stick (always on the game screen)", true) { s.virtualJoystick = true }
            SettingSwitch("Cap at 30 FPS (battery / thermals)", fps30) { fps30 = it; s.fpsCap30 = it; controller.applySettings() }
            SettingSwitch("Reduced screen shake", reducedShake) { reducedShake = it; s.reducedShake = it; controller.applySettings() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Graphics quality", color = Color.White, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
                for ((idx, name) in listOf(0 to "LOW", 1 to "MED", 2 to "HIGH")) {
                    Box(
                        Modifier.clip(RoundedCornerShape(9.dp))
                            .background(if (quality == idx) Color(0xFF0E4D64) else PANEL_LIGHT)
                            .clickable { quality = idx; s.quality = idx; controller.applySettings(); controller.save() }
                            .padding(horizontal = 13.dp, vertical = 8.dp)
                    ) { Text(name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                    Spacer(Modifier.width(6.dp))
                }
            }
            Text("Quality changes cloud/particle density. All settings save automatically.",
                color = TEXT_DIM, fontSize = 11.5.sp)
        }
    }
}

@Composable
fun SettingSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
        Slider(value = value, onValueChange = onChange, valueRange = range, modifier = Modifier.width(210.dp))
        Text("${(value * 100).roundToInt()}%", color = TEXT_DIM, fontSize = 12.5.sp, modifier = Modifier.width(40.dp))
    }
}

@Composable
fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.5.sp, modifier = Modifier.weight(1f))
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
fun TutorialScreen(controller: GameController) {
    ScreenScaffold("HOW TO PLAY", onBack = {
        controller.profile.tutorialSeen = true
        controller.save()
        controller.screen = Screen.MENU
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            TutorialSection("✈  FLY",
                "Use the circle stick at the bottom-left: touch it and slide your thumb — left/right turns, up/down climbs and dives (jets). " +
                    "You can also drag anywhere else on the screen to steer. DASH (double-quick sideways burst) makes you untouchable for a split second — perfect through bullet walls.")
            TutorialSection("🔥  SHOOT — FOREVER",
                "Your cannons NEVER run out of ammunition. With auto-fire on (default) they fire continuously; otherwise hold FIRE. " +
                    "Pick up orange POWER cores to raise your gun level to Lv.5 — wider spreads and plasma bolts.")
            TutorialSection("🛡  THE BATTLE TANK",
                "Pick PLAY AS TANK on the main menu. The tank has its own abilities: SIEGE BARRAGE rains heavy shells on the biggest enemy group, " +
                    "its ram plate takes 65% less collision damage, and the crew repairs the hull back up to 60% whenever you drop below it. " +
                    "Its cannon aims up at aircraft by itself — and watch out: the aliens now roll out ground tanks, heavy tanks and siege tanks of their own.")
            TutorialSection("❄  SPECIAL WEAPONS",
                "Energy refills over time and with every kill. The N₂ button always fires the Nitrogen Bomb: a freezing shockwave that wrecks formations and freezes survivors. " +
                    "Your second special — missiles, lightning, EMP, plasma bomb or an orbital strike — is chosen in the Hangar. Watch the cooldown ring.")
            TutorialSection("🛡  SURVIVE",
                "Shields absorb damage first and recharge when you stay out of trouble. Grab pickups: green repair, blue shield, gold tokens for permanent upgrades. " +
                    "Chain kills without pausing to grow your combo multiplier — and never ram a flying tank.")
            TutorialSection("👾  BOSSES",
                "Every 5th campaign level — and every 5th endless wave — a capital ship arrives with a health bar. " +
                    "It changes attack patterns at 66% and 33% hull, calls reinforcements, and its shields flare back up between phases. EMP strips those shields instantly.")
            TutorialSection("🚀  PROGRESS",
                "Score converts to credits after every run. Credits, cleared levels and boss kills unlock seven aircraft, from the Falcon-X to the Cosmic Leviathan. " +
                    "Upgrade tokens buy permanent hull, firepower, engine and shield upgrades. Everything is saved on this device — no account, no internet, no ads.")
            Spacer(Modifier.height(4.dp))
            MenuButton("GOT IT — TO THE SKY ▶", color = Color(0xFF0E4D64)) {
                controller.profile.tutorialSeen = true
                controller.save()
                controller.screen = Screen.MENU
            }
        }
    }
}

@Composable
fun TutorialSection(title: String, body: String) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PANEL).padding(13.dp)) {
        Text(title, color = GOLD, fontWeight = FontWeight.Black, fontSize = 15.sp)
        Spacer(Modifier.height(3.dp))
        Text(body, color = Color(0xFFD7E3FA), fontSize = 13.sp)
    }
}
