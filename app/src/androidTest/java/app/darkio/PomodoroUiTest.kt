package app.darkio

import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.height
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.FocusData
import app.darkio.dashboard.HourlyBar
import app.darkio.dashboard.TopAppUsage
import app.darkio.dashboard.dashboardCardCache
import app.darkio.data.AppEntry
import app.darkio.data.ClockStamp
import app.darkio.data.Pomodoro
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** F26, F15: Pomodoro-knappen på balance-siden, med falske ure og uden at starte en rigtig timer. */
class PomodoroUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val alfa = AppEntry("alfa/A#0", "Alfa")
    private var pomodoro by mutableStateOf(Pomodoro())
    private var wall = 1_800_000_000_000L
    private var elapsed = 500_000L
    private val started = mutableListOf<Intent>()
    private val launched = mutableListOf<String>()

    @Before @After
    fun clearCardCache() = dashboardCardCache.clear()

    private fun show(hasTimer: Boolean = true, hintSeen: Boolean = true, fontScale: Float = 1f, start: (Intent) -> Unit = { started += it }) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            HomeScreen(
                apps = splitApps(listOf(alfa), emptySet()),
                hintSeen = hintSeen,
                onHintSeen = {}, onLaunch = { launched += it.id }, onSetHidden = { _, _ -> }, onSetFavorites = {},
                onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                nowProvider = { ZonedDateTime.of(2026, 11, 18, 20, 0, 0, 0, ZoneId.of("Europe/Copenhagen")) },
                focusOverride = FocusData(
                    screenTimeMillis = 84 * 60 * 1000L,
                    unlockCount = 12,
                    hourlyBars = List(24) { HourlyBar(it, it * 60_000L) },
                    topApps = List(3) { TopAppUsage("app$it", "App $it", 60_000L) },
                ),
                elapsedRealtime = { elapsed },
                wallMillis = { wall },
                pomodoro = pomodoro,
                onPomodoroStarted = { pomodoro = pomodoro.copy(start = it) },
                onSetTimerApp = { pomodoro = pomodoro.copy(timerApp = it.id) },
                canSetTimer = { hasTimer },
                onStartTimer = start,
            )
            }
        }
    }

    private fun goToBalance() {
        rule.onNodeWithTag("pageDot4").performClick()
        rule.waitForIdle()
    }

    private fun advance(millis: Long) {
        wall += millis
        elapsed += millis
    }

    private fun waitForText(text: String) = rule.waitUntil(5_000) {
        runCatching { rule.onNodeWithText(text).assertIsDisplayed() }.isSuccess
    }

    @Test
    fun buttonIsOnlyOnBalancePageBelowTheMiddle() {
        show()
        rule.onNodeWithTag("pomodoroButton").assertDoesNotExist()
        goToBalance()
        val button = rule.onNodeWithTag("pomodoroButton")
        button.assertIsDisplayed()
            .assertHeightIsAtLeast(DarkIOSize.TouchMin)
            .assertContentDescriptionEquals(context.getString(R.string.pomodoro_start_label))
        rule.onNodeWithText(context.getString(R.string.pomodoro_start), useUnmergedTree = true).assertDoesNotExist()
        assertTrue(button.getUnclippedBoundsInRoot().top >= rule.onRoot().getUnclippedBoundsInRoot().height / 2)
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("pomodoroButton").assertDoesNotExist()
    }

    @Test
    fun buttonIsBelowTheMiddleWhileNewUsersSeeTheHint() {
        show(hintSeen = false)
        goToBalance()
        val top = rule.onNodeWithTag("pomodoroButton").getUnclippedBoundsInRoot().top
        val middle = rule.onRoot().getUnclippedBoundsInRoot().height / 2
        assertTrue("toppen ($top) skal være under midten ($middle)", top >= middle)
    }

    @Test
    fun openFocusCardDoesNotReachTheButton() = assertFocusCardAboveButton(1f)

    @Test
    fun openFocusCardDoesNotReachTheButtonWithLargeFont() = assertFocusCardAboveButton(2f)

    private fun assertFocusCardAboveButton(fontScale: Float) {
        show(fontScale = fontScale)
        goToBalance()
        rule.onNodeWithTag("focusCard").performClick()
        rule.waitForIdle()
        val cardBottom = rule.onNodeWithTag("focusCard").getUnclippedBoundsInRoot().bottom
        assertTrue(cardBottom <= rule.onNodeWithTag("pomodoroButton").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun tapSendsTimerIntentAndCountsDownUntilTheButtonReturns() {
        show()
        goToBalance()
        rule.onNodeWithTag("pomodoroButton").performClick()
        rule.waitForIdle()

        val intent = started.single()
        assertEquals(AlarmClock.ACTION_SET_TIMER, intent.action)
        assertEquals(1500, intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0))
        assertTrue(intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        assertEquals("Pomodoro", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
        assertEquals(ClockStamp(wall, elapsed), pomodoro.start)
        rule.onNodeWithTag("pomodoroButton").assertDoesNotExist()
        rule.onNodeWithTag("pomodoroCountdown").assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.pomodoro_remaining, 25)).assertIsDisplayed()

        advance(750_000)
        rule.mainClock.advanceTimeBy(61_000)
        rule.onNodeWithText(context.getString(R.string.pomodoro_remaining, 13)).assertIsDisplayed()

        advance(750_000)
        rule.mainClock.advanceTimeBy(61_000)
        rule.onNodeWithTag("pomodoroCountdown").assertDoesNotExist()
        rule.onNodeWithTag("pomodoroButton").assertIsDisplayed()
    }

    @Test
    fun failedStartShowsNoCountdown() {
        show(start = { throw SecurityException("nej") })
        goToBalance()
        rule.onNodeWithTag("pomodoroButton").performClick()
        rule.waitForIdle()
        assertEquals(null, pomodoro.start)
        rule.onNodeWithTag("pomodoroCountdown").assertDoesNotExist()
        rule.onNodeWithTag("pomodoroButton").assertIsDisplayed()
    }

    @Test
    fun withoutTimerAppTheUserPicksOneAndTheButtonOpensIt() {
        show(hasTimer = false)
        goToBalance()
        waitForText(context.getString(R.string.pomodoro_pick_app))
        rule.onNodeWithTag("pomodoroButton").performClick()
        rule.onNodeWithTag("timerPicker").assertIsDisplayed()
        rule.onNodeWithText("Alfa").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("timerPicker").assertDoesNotExist()
        assertEquals(alfa.id, pomodoro.timerApp)
        assertTrue("valget i vælgeren må ikke starte appen", launched.isEmpty())
        rule.onNodeWithTag("pomodoroButton").assertTextEquals(context.getString(R.string.pomodoro_open_app, "Alfa"))
        rule.onNodeWithTag("pomodoroButton").performClick()
        assertEquals(listOf(alfa.id), launched)
        assertTrue(started.isEmpty())
        rule.onNodeWithTag("pomodoroCountdown").assertDoesNotExist()
    }
}
