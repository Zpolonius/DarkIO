package app.darkio

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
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
import app.darkio.dashboard.formatDate
import app.darkio.dashboard.tryLaunchClock
import app.darkio.data.BedtimeSummary
import app.darkio.data.splitApps
import app.darkio.home.BedtimeView
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOSize
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ClockCardUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Uret følger testens klokke fra [start]. */
    private fun testClock(start: LocalDateTime): () -> LocalDateTime {
        val t0 = rule.mainClock.currentTime
        return { start.plusNanos((rule.mainClock.currentTime - t0) * 1_000_000) }
    }

    private fun advance(millis: Long) {
        rule.mainClock.advanceTimeBy(millis)
        rule.mainClock.advanceTimeByFrame()
    }

    /** Antal pixels i accentfarven; kun stregen har den på urkortet, så 0 = stregen er skjult. */
    private fun accentPixels(): Int {
        val map = rule.onNodeWithTag("card").captureToImage().toPixelMap()
        val accent = DarkIOColors.Accent
        var count = 0
        for (x in 0 until map.width) for (y in 0 until map.height) {
            val c = map[x, y]
            if (abs(c.red - accent.red) < 0.03f && abs(c.green - accent.green) < 0.03f && abs(c.blue - accent.blue) < 0.03f) count++
        }
        return count
    }

    private fun recompositions(): Long = Recomposer.runningRecomposers.value.sumOf { it.changeCount }

    private fun timeBounds() = rule.onNodeWithText("12:00", useUnmergedTree = true).getBoundsInRoot()

    @Test
    fun cursorBlinksOnTheSecondWithoutMovingOrRecomposingTheClock() {
        val now = testClock(LocalDateTime.of(2026, 11, 8, 12, 0, 58, 500_000_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { ClockCard(modifier = Modifier.testTag("card"), now = now, animationsDisabled = false) }
        advance(100)
        assertTrue("synlig i sekund 58", accentPixels() > 0)
        val bounds = timeBounds()
        val cursorBounds = rule.onNodeWithTag("clockCursor", useUnmergedTree = true).getBoundsInRoot()
        val before = recompositions()

        advance(1_000)
        assertEquals("skjult i sekund 59", 0, accentPixels())
        assertEquals(bounds, timeBounds())
        assertEquals(cursorBounds, rule.onNodeWithTag("clockCursor", useUnmergedTree = true).getBoundsInRoot())
        assertEquals("blinket genkomponerer intet", before, recompositions())

        advance(1_000)
        rule.onNodeWithText("12:01", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("synlig i sekund 0", accentPixels() > 0)
        assertTrue("tælleren virker: minutskiftet genkomponerer", recompositions() > before)
    }

    @Test
    fun cursorStaysOnWithAnimationsDisabled() {
        val now = testClock(LocalDateTime.of(2026, 11, 8, 12, 0, 0, 500_000_000))
        rule.mainClock.autoAdvance = false
        rule.setContent { ClockCard(modifier = Modifier.testTag("card"), now = now, animationsDisabled = true) }
        advance(100)
        repeat(3) {
            assertTrue(accentPixels() > 0)
            advance(1_000)
        }
    }

    @Test
    fun screenReaderGetsOnlyTimeAndDate() {
        val time = LocalDateTime.of(2026, 11, 8, 9, 5)
        rule.setContent { ClockCard(modifier = Modifier.testTag("card"), now = { time }) }
        rule.onNodeWithTag("card").assertTextEquals("09:05", formatDate(time))
    }

    @Test
    fun bedtimeClockDoesNotBlink() {
        val now = LocalDateTime.of(2026, 11, 8, 23, 0).atZone(ZoneId.of("Europe/Copenhagen"))
        val summary = BedtimeSummary(alarmTriggerMillis = null, firstEventTomorrow = null, steps = null, workoutCompleted = false)
        rule.mainClock.autoAdvance = false
        rule.setContent { BedtimeView(summary, now) }
        advance(100)
        val clock = { rule.onNodeWithTag("bedtimeClock").assertTextEquals("23:00").captureToImage().toPixelMap().buffer.toList() }
        val first = clock()
        advance(1_000)
        assertEquals(first, clock())
    }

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
