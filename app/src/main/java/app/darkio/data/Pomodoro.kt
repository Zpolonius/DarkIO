package app.darkio.data

import android.content.Intent
import android.provider.AlarmClock
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val POMODORO_SECONDS = 25 * 60
private const val POMODORO_MILLIS = POMODORO_SECONDS * 1_000L

/** Så meget må væg-uret og elapsedRealtime skride fra hinanden, før starttiden ikke længere gælder. */
private const val CLOCK_DRIFT_MILLIS = 5_000L

/** Samme øjeblik målt med System.currentTimeMillis og SystemClock.elapsedRealtime. */
data class ClockStamp(val wallMillis: Long, val elapsedMillis: Long)

/** [timerApp] er appens id (pakkenavn, aktivitet og brugerprofil), valgt når ingen app kan starte en timer. */
data class Pomodoro(val start: ClockStamp? = null, val timerApp: String? = null)

/**
 * Resterende tid, eller null når knappen skal vises: udløbet, genstartet (elapsed begynder forfra)
 * eller uret stillet (de to ure er skredet fra hinanden).
 */
fun pomodoroRemaining(start: ClockStamp, now: ClockStamp): Long? {
    val elapsed = now.elapsedMillis - start.elapsedMillis
    if (elapsed < 0 || elapsed >= POMODORO_MILLIS) return null
    if (abs(now.wallMillis - start.wallMillis - elapsed) > CLOCK_DRIFT_MILLIS) return null
    return POMODORO_MILLIS - elapsed
}

/** Påbegyndte minutter tæller med. */
fun pomodoroMinutes(remaining: Long): Int = ((remaining + 59_999) / 60_000).toInt()

/** Millisekunder til minuttallet skifter. */
fun millisToNextPomodoroMinute(remaining: Long): Long = (remaining - 1) % 60_000 + 1

fun pomodoroIntent(): Intent = Intent(AlarmClock.ACTION_SET_TIMER)
    .putExtra(AlarmClock.EXTRA_LENGTH, POMODORO_SECONDS)
    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    .putExtra(AlarmClock.EXTRA_MESSAGE, "Pomodoro")
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

private val StartWallKey = longPreferencesKey("pomodoro_start_wall")
private val StartElapsedKey = longPreferencesKey("pomodoro_start_elapsed")
private val TimerAppKey = stringPreferencesKey("pomodoro_timer_app")

fun DataStore<Preferences>.pomodoro(): Flow<Pomodoro> = data.map {
    val wall = it[StartWallKey]
    val elapsed = it[StartElapsedKey]
    Pomodoro(if (wall != null && elapsed != null) ClockStamp(wall, elapsed) else null, it[TimerAppKey])
}

suspend fun DataStore<Preferences>.setPomodoroStart(start: ClockStamp) {
    edit {
        it[StartWallKey] = start.wallMillis
        it[StartElapsedKey] = start.elapsedMillis
    }
}

suspend fun DataStore<Preferences>.setTimerApp(id: String) {
    edit { it[TimerAppKey] = id }
}

/**
 * Rydder den valgte timer-app, når den er skjult eller afinstalleret. Kun når [lists] rummer andre apps fra samme
 * brugerprofil: en liste, der ikke er indlæst endnu, eller en profil på pause, siger intet om appen.
 */
suspend fun DataStore<Preferences>.clearGoneTimerApp(lists: AppLists) {
    edit { p ->
        val saved = p[TimerAppKey] ?: return@edit
        val user = saved.substringAfterLast('#')
        val profileListed = (lists.visible + lists.hidden).any { it.id.substringAfterLast('#') == user }
        if (profileListed && lists.visible.none { it.id == saved }) p.remove(TimerAppKey)
    }
}
