package app.darkio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import app.darkio.data.AppEntry
import app.darkio.data.AppLists
import app.darkio.data.ClockStamp
import app.darkio.data.Pomodoro
import app.darkio.data.appId
import app.darkio.data.clearGoneTimerApp
import app.darkio.data.millisToNextPomodoroMinute
import app.darkio.data.pomodoro
import app.darkio.data.pomodoroMinutes
import app.darkio.data.pomodoroRemaining
import app.darkio.data.setPomodoroStart
import app.darkio.data.setTimerApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PomodoroTest {
    private val start = ClockStamp(wallMillis = 1_800_000_000_000, elapsedMillis = 500_000)

    private fun after(millis: Long) = ClockStamp(start.wallMillis + millis, start.elapsedMillis + millis)

    private fun minutes(millis: Long) = millis * 60_000

    @Test
    fun remainingCountsDownFromTwentyFiveMinutes() {
        assertEquals(minutes(25), pomodoroRemaining(start, start))
        assertEquals(750_000L, pomodoroRemaining(start, after(750_000)))
        assertEquals(1L, pomodoroRemaining(start, after(minutes(25) - 1)))
    }

    @Test
    fun buttonReturnsAtAndAfterExpiry() {
        assertNull(pomodoroRemaining(start, after(minutes(25))))
        assertNull(pomodoroRemaining(start, after(minutes(90))))
    }

    @Test
    fun rebootWithLowerElapsedShowsButton() {
        assertNull(pomodoroRemaining(start, ClockStamp(start.wallMillis + 60_000, 30_000)))
    }

    @Test
    fun rebootWhereElapsedPassedTheStartShowsButton() {
        // En time efter genstarten er telefonen 10 sekunder forbi den gamle elapsed-værdi.
        assertNull(pomodoroRemaining(start, ClockStamp(start.wallMillis + minutes(60), start.elapsedMillis + 10_000)))
    }

    @Test
    fun smallClockCorrectionKeepsCounting() {
        val now = ClockStamp(start.wallMillis + 62_000, start.elapsedMillis + 60_000)
        assertEquals(minutes(24), pomodoroRemaining(start, now))
    }

    @Test
    fun clockSetBackShowsButton() {
        assertNull(pomodoroRemaining(start, ClockStamp(start.wallMillis - minutes(60), start.elapsedMillis + 60_000)))
    }

    @Test
    fun minutesAreRoundedUpAndChangeOnTheMinute() {
        assertEquals(25, pomodoroMinutes(minutes(25)))
        assertEquals(13, pomodoroMinutes(750_000))
        assertEquals(1, pomodoroMinutes(1))
        assertEquals(30_000L, millisToNextPomodoroMinute(750_000))
        assertEquals(60_000L, millisToNextPomodoroMinute(minutes(12)))
    }

    @Test
    fun emptyStoreHasNoStartAndNoTimerApp() = runTest {
        assertEquals(Pomodoro(), MemoryStore().pomodoro().first())
    }

    @Test
    fun startAndTimerAppAreStored() = runTest {
        val store = MemoryStore()
        store.setPomodoroStart(start)
        store.setTimerApp(timer.id)
        assertEquals(Pomodoro(start, timer.id), store.pomodoro().first())
    }

    private val timer = AppEntry(appId("app.timer", "Main", 0), "Timer")
    private val other = AppEntry(appId("app.other", "Main", 0), "Other")
    private val work = appId("app.timer", "Main", 10)

    private suspend fun savedAfter(saved: String, lists: AppLists): String? {
        val store = MemoryStore()
        store.setTimerApp(saved)
        store.clearGoneTimerApp(lists)
        return store.pomodoro().first().timerApp
    }

    @Test
    fun uninstalledTimerAppIsCleared() = runTest {
        assertNull(savedAfter(timer.id, AppLists(listOf(other), emptyList())))
    }

    @Test
    fun hiddenTimerAppIsCleared() = runTest {
        assertNull(savedAfter(timer.id, AppLists(listOf(other), listOf(timer))))
    }

    @Test
    fun installedTimerAppIsKept() = runTest {
        assertEquals(timer.id, savedAfter(timer.id, AppLists(listOf(other, timer), emptyList())))
    }

    @Test
    fun listNotLoadedYetKeepsTimerApp() = runTest {
        assertEquals(timer.id, savedAfter(timer.id, AppLists(emptyList(), emptyList())))
    }

    @Test
    fun profileWithoutListedAppsKeepsTimerApp() = runTest {
        assertEquals(work, savedAfter(work, AppLists(listOf(other), emptyList())))
    }
}

/** I hukommelsen: filbaseret DataStore kan ikke skrive to gange på Windows (omdøbningen fejler). */
private class MemoryStore : DataStore<Preferences> {
    override val data = MutableStateFlow(emptyPreferences())
    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(data.value).also { data.value = it }
}
