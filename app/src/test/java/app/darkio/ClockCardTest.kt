package app.darkio

import android.provider.AlarmClock
import app.darkio.dashboard.ClockIntentSpec
import app.darkio.dashboard.clockIntentSpecs
import app.darkio.dashboard.tryLaunchClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockCardTest {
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
