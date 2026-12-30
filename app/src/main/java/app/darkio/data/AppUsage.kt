package app.darkio.data

import android.app.usage.UsageStatsManager
import android.content.Context
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val USAGE_PERIOD_DAYS = 30

/** Én pakkes tid i forgrunden i én af Androids brugsspande. */
data class UsageSpan(val packageName: String, val start: Long, val end: Long, val millis: Long)

/** De seneste [days] hele lokale dage, til og med i går. */
private fun usagePeriod(now: ZonedDateTime, days: Int): LongRange {
    val today = now.toLocalDate()
    fun startOf(date: LocalDate) = date.atStartOfDay(now.zone).toInstant().toEpochMilli()
    return startOf(today.minusDays(days.toLong()))..startOf(today)
}

/**
 * Tid i forgrunden pr. pakke i perioden: afsluttede uge-spande og dags-spande for tiden efter den sidste af dem.
 * Android gemmer kun dagsdata i ca. 10 dage og ugedata i ca. 4 uger.
 */
fun usageByPackage(weekly: List<UsageSpan>, daily: List<UsageSpan>, now: ZonedDateTime, days: Int): Map<String, Long> {
    val period = usagePeriod(now, days)
    // Spandens slut er den seneste blandt dens rækker: i den igangværende spand slutter hver apps række ved appens sidste brug.
    fun completed(spans: List<UsageSpan>, from: Long) = spans.groupBy { it.start }
        .filter { (start, rows) -> start >= from && rows.maxOf { it.end } <= period.last }
        .values.flatten()
    val weeks = completed(weekly, period.first)
    val rest = completed(daily, weeks.maxOfOrNull { it.end } ?: period.first)
    return (weeks + rest).groupBy { it.packageName }.mapValues { (_, rows) -> rows.sumOf { it.millis } }
}

/** Slår brugsdata op i Android. Kræver adgang til brugsdata. */
fun queryAppUsage(context: Context, now: ZonedDateTime): Map<String, Long> {
    val manager = context.getSystemService(UsageStatsManager::class.java) ?: return emptyMap()
    val period = usagePeriod(now, USAGE_PERIOD_DAYS)
    fun spans(interval: Int) = manager.queryUsageStats(interval, period.first, period.last).orEmpty()
        .map { UsageSpan(it.packageName, it.firstTimeStamp, it.lastTimeStamp, it.totalTimeInForeground) }
    return usageByPackage(spans(UsageStatsManager.INTERVAL_WEEKLY), spans(UsageStatsManager.INTERVAL_DAILY), now, USAGE_PERIOD_DAYS)
}

/** Brugsdata kun i RAM (N5): højst ét opslag pr. dag. Uden adgang, ved fejl eller tomt svar prøves der igen næste gang. */
class DailyUsage(private val hasAccess: () -> Boolean, private val query: (ZonedDateTime) -> Map<String, Long>) {
    private val mutex = Mutex()
    private var day: Pair<LocalDate, ZoneId>? = null
    private var usage = emptyMap<String, Long>()

    suspend fun load(now: ZonedDateTime): Map<String, Long> = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked(now) }
    }

    private fun loadLocked(now: ZonedDateTime): Map<String, Long> {
        val today = now.toLocalDate() to now.zone
        try {
            if (!hasAccess()) {
                day = null
                usage = emptyMap()
            } else if (day != today) {
                usage = query(now)
                day = today.takeIf { usage.isNotEmpty() }
            }
        } catch (_: Exception) {
            day = null
            usage = emptyMap()
        }
        return usage
    }
}
