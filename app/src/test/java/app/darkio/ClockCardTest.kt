package app.darkio

import android.provider.AlarmClock
import app.darkio.dashboard.ClockIntentSpec
import app.darkio.dashboard.clockIntentSpecs
import app.darkio.dashboard.cursorVisible
import app.darkio.dashboard.millisToNextSecond
import app.darkio.dashboard.tryLaunchClock
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockCardTest {
    private fun at(second: Int, millis: Int = 0) = LocalDateTime.of(2026, 11, 8, 12, 0, second, millis * 1_000_000)

    @Test
    fun cursorIsVisibleInEvenSecondsOnly() {
        assertTrue(cursorVisible(at(0)))
        assertTrue(cursorVisible(at(0, 999)))
        assertFalse(cursorVisible(at(1)))
        assertFalse(cursorVisible(at(59)))
    }

    @Test
    fun delayRunsToTheNextSecondBoundary() {
        assertEquals(1_000L, millisToNextSecond(at(0)))
        assertEquals(700L, millisToNextSecond(at(0, 300)))
        assertEquals(1L, millisToNextSecond(at(59, 999)))
    }

    @Test
    fun clockIntentSpecsPrioritizeShowAlarmsThenSafeFallbacks() {
        val specs = clockIntentSpecs()
        assertEquals(
            listOf(
                ClockIntentSpec(AlarmClock.ACTION_SHOW_ALARMS),
                ClockIntentSpec(AlarmClock.ACTION_SET_ALARM),
                ClockIntentSpec(AlarmClock.ACTION_SHOW_TIMERS),
            ),
            specs,
        )
    }

    @Test
    fun tryLaunchClockStopsAtFirstSuccessfulIntent() {
        val attempted = mutableListOf<ClockIntentSpec>()
        val launched = tryLaunchClock(
            build = { it },
            launch = { spec -> attempted += spec },
        )
        assertTrue(launched)
        assertEquals(listOf(ClockIntentSpec(AlarmClock.ACTION_SHOW_ALARMS)), attempted)
    }

    @Test
    fun tryLaunchClockFallsBackWhenPrimaryIntentsFail() {
        val attempted = mutableListOf<ClockIntentSpec>()
        val launched = tryLaunchClock(
            build = { it },
            launch = { spec ->
                attempted += spec
                if (spec.action != AlarmClock.ACTION_SHOW_TIMERS) error("no handler for ${spec.action}")
            },
        )
        assertTrue(launched)
        assertEquals(clockIntentSpecs(), attempted)
    }

    @Test
    fun tryLaunchClockReturnsFalseWithoutCrashingWhenNoClockAppExists() {
        val attempted = mutableListOf<ClockIntentSpec>()
        val launched = tryLaunchClock(
            build = { it },
            launch = { spec ->
                attempted += spec
                error("no clock app installed")
            },
        )
        assertFalse(launched)
        assertEquals(clockIntentSpecs(), attempted)
    }
}
