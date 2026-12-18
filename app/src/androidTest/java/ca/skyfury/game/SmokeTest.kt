package ca.skyfury.game

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test

/**
 * On-device smoke tests (require an emulator/device; compiled in CI of the
 * project but executed manually — see TEST-REPORT.md).
 */
class SmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appLaunchesToMenu() {
        // splash shows the title immediately
        rule.onNodeWithText("SKYFURY").assertIsDisplayed()
        // after the splash timer the main menu appears
        rule.waitUntil(timeoutMillis = 8000) {
            rule.onAllNodesWithText("▶   CAMPAIGN").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("▶   CAMPAIGN").assertIsDisplayed()
        rule.onNodeWithText("♾   ENDLESS INVASION").assertIsDisplayed()
    }

    @Test
    fun hangarOpens() {
        rule.waitUntil(timeoutMillis = 8000) {
            rule.onAllNodesWithText("▶   CAMPAIGN").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("🚀   HANGAR — Falcon-X", substring = true).performClick()
        rule.onNodeWithText("HANGAR").assertIsDisplayed()
        rule.onNodeWithText("Falcon-X").assertIsDisplayed()
    }
}
