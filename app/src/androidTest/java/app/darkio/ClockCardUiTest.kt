package app.darkio

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.ClockCard
import app.darkio.dashboard.buildClockIntent
import app.darkio.dashboard.clockIntentSpecs
import app.darkio.dashboard.tryLaunchClock
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ClockCardUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun clockCardHasTouchTargetAndButtonSemantics() {
        var clicks = 0
        var longClicks = 0
        rule.setContent {
            ClockCard(
                modifier = Modifier.testTag("card_Clock"),
                now = { LocalDateTime.of(2026, 11, 8, 9, 5) },
                onClick = { clicks++ },
                onLongClick = { longClicks++ },
            )
        }
        val node = rule.onNodeWithTag("card_Clock")
        node.assertHeightIsAtLeast(DarkIOSize.TouchMin)
        node.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        node.assert(
            SemanticsMatcher("click and long-click labels") { semanticsNode ->
                val onClickLabel = semanticsNode.config.getOrNull(SemanticsActions.OnClick)?.label
                val onLongClickLabel = semanticsNode.config.getOrNull(SemanticsActions.OnLongClick)?.label
                onClickLabel == context.getString(R.string.clock_open_app) &&
                    onLongClickLabel == context.getString(R.string.clock_open_settings)
            },
        )
        node.performClick()
        assertEquals(1, clicks)
        assertEquals(0, longClicks)

        node.performTouchInput { longClick() }
        assertEquals(1, clicks)
        assertEquals(1, longClicks)
    }

    @Test
    fun homeScreenClockShortTapOpensClockAndLongPressOpensSettings() {
        var clockOpened = 0
        rule.setContent {
            HomeScreen(
                apps = splitApps(emptyList(), emptySet()),
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                onOpenClock = { clockOpened++ },
            )
        }
        val settingsTitle = context.getString(R.string.settings_title)

        rule.onNodeWithTag("card_Clock").performClick()
        assertEquals(1, clockOpened)
        rule.onNodeWithText(settingsTitle).assertDoesNotExist()

        rule.onNodeWithTag("card_Clock").performTouchInput { longClick() }
        assertEquals(1, clockOpened)
        rule.onNodeWithText(settingsTitle).assertIsDisplayed()
    }

    @Test
    fun buildClockIntentSetsNewTaskAndExpectedActions() {
        val specs = clockIntentSpecs()
        val showAlarms = buildClockIntent(specs[0])
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS, showAlarms.action)
        assertTrue((showAlarms.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val setAlarm = buildClockIntent(specs[1])
        assertEquals(AlarmClock.ACTION_SET_ALARM, setAlarm.action)
        assertTrue((setAlarm.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val showTimers = buildClockIntent(specs[2])
        assertEquals(AlarmClock.ACTION_SHOW_TIMERS, showTimers.action)
        assertTrue((showTimers.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val noHandler = tryLaunchClock(
            specs = specs,
            build = ::buildClockIntent,
            launch = { throw ActivityNotFoundException("none") },
        )
        assertFalse(noHandler)
    }
}
