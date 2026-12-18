package ca.skyfury.game

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import ca.skyfury.game.ui.GameController
import ca.skyfury.game.ui.Screen
import ca.skyfury.game.ui.SkyFuryApp
import java.io.PrintWriter
import java.io.StringWriter

class MainActivity : ComponentActivity() {
    private lateinit var controller: GameController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Self-diagnosis: if the previous run crashed, show the saved error
        // instead of starting the game, so it can be screenshotted and fixed.
        installCrashCapture()
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedCrash = prefs.getString(KEY_CRASH, null) ?: prefs.getString(KEY_GL, null)
        if (savedCrash != null) {
            setContent {
                CrashReportScreen(savedCrash) {
                    prefs.edit().remove(KEY_CRASH).remove(KEY_GL).commit()
                    recreate()
                }
            }
            return
        }

        controller = GameController(applicationContext)
        try { controller.audio.start() } catch (e: Exception) { /* game runs silent */ }
        controller.applySettings()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (controller.screen) {
                    Screen.GAME -> controller.pauseGame()
                    Screen.PAUSE -> controller.resumeGame()
                    Screen.MENU, Screen.SPLASH -> finish()
                    else -> controller.screen = Screen.MENU
                }
            }
        })

        setContent { SkyFuryApp(controller) }
    }

    private fun installCrashCapture() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is CrashCaptureHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashCaptureHandler(this, previous))
    }

    override fun onPause() {
        super.onPause()
        if (::controller.isInitialized) {
            if (controller.screen == Screen.GAME) controller.pauseGame()
            controller.save()
        }
    }

    override fun onDestroy() {
        if (::controller.isInitialized) controller.audio.stop()
        super.onDestroy()
    }

    companion object {
        const val PREFS = "skyfury-diag"
        const val KEY_CRASH = "last_crash"
        const val KEY_GL = "gl_error"
    }
}

/** Saves any uncaught exception's stack trace to prefs, then defers to the
 *  system handler so normal crash behaviour (dialog, process end) is kept. */
private class CrashCaptureHandler(
    private val activity: MainActivity,
    private val previous: Thread.UncaughtExceptionHandler?
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        try {
            val sw = StringWriter()
            e.printStackTrace(PrintWriter(sw))
            val text = "Thread: ${t.name}\n$sw".take(7000)
            activity.getSharedPreferences(MainActivity.PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString(MainActivity.KEY_CRASH, text).commit()
        } catch (ignored: Exception) { }
        previous?.uncaughtException(t, e)
    }
}

@Composable
private fun CrashReportScreen(trace: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF05070F)).padding(18.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text("SKYFURY hit a bug", color = Color(0xFFFF5252), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Screenshot this whole screen and send it — it shows the exact error to fix.",
            color = Color(0xFF9FB3D9), fontSize = 14.sp
        )
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            Text(trace, color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Clear and try the game") }
    }
}
