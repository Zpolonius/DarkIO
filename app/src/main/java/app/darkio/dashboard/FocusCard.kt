package app.darkio.dashboard

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.darkio.R
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class HourlyBar(val hour: Int, val durationMillis: Long, val isCurrentHour: Boolean = false)
data class TopAppUsage(val packageName: String, val appLabel: String, val durationMillis: Long)
data class FocusData(
    val screenTimeMillis: Long,
    val unlockCount: Int,
    /** null = ingen data for i går. */
    val yesterdayScreenTimeMillis: Long? = 0L,
    val hourlyBars: List<HourlyBar> = emptyList(),
    val topApps: List<TopAppUsage> = emptyList(),
    /** De seneste 7 dage, ældste først og i dag sidst. */
    val week: List<FocusDay> = emptyList(),
)
/** [screenTimeMillis] er null, når Android ikke har hele dagens hændelser. */
data class FocusDay(val date: LocalDate, val screenTimeMillis: Long?)
data class FocusUsageEvent(val timestampMillis: Long, val eventType: Int, val packageName: String = "")
data class FocusSession(val startMillis: Long, val endMillis: Long, val packageName: String)
data class YesterdayDifference(val text: String, val isDecrease: Boolean)

/** Tidsinterval for dagens fokusdata fra midnat (00:00:00) i [zoneId] til [now]. */
fun dayFocusTimeRange(now: Instant = Instant.now(), zoneId: ZoneId = ZoneId.systemDefault()): Pair<Instant, Instant> {
    val startOfDay = now.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
    return startOfDay to now
}

/** Hele kalenderdagen [date] fra midnat til midnat i [zoneId] (23, 24 el. 25 timer). */
fun focusDayRange(date: LocalDate, zoneId: ZoneId): Pair<Instant, Instant> =
    date.atStartOfDay(zoneId).toInstant() to date.plusDays(1).atStartOfDay(zoneId).toInstant()

/** Formaterer skærmtid med formater fra ressourcer (fx '1 t 24 m', '45 m' eller '0 m'). */
fun formatScreenTime(
    totalMillis: Long,
    hoursMinutesFormat: String,
    hoursFormat: String,
    minutesFormat: String,
): String {
    val totalMinutes = (totalMillis / 1000 / 60).coerceAtLeast(0)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    val locale = Locale("da")
    return when {
        hours > 0 && minutes > 0 -> String.format(locale, hoursMinutesFormat, hours, minutes)
        hours > 0 -> String.format(locale, hoursFormat, hours)
        else -> String.format(locale, minutesFormat, minutes)
    }
}

/** Formaterer forskellen mod i går ud fra ressource-formater. Ved fald er [YesterdayDifference.isDecrease] sand (positive farve). */
fun formatYesterdayDifference(
    todayMillis: Long,
    yesterdayMillis: Long,
    sameFormat: String,
    decreaseFormat: String,
    increaseFormat: String,
    formatDuration: (Long) -> String,
): YesterdayDifference {
    val locale = Locale("da")
    if (yesterdayMillis <= 0L && todayMillis == 0L) {
        return YesterdayDifference(String.format(locale, sameFormat, formatDuration(0L)), false)
    }
    if (yesterdayMillis <= 0L) {
        return YesterdayDifference(String.format(locale, increaseFormat, formatDuration(todayMillis)), false)
    }
    val diff = todayMillis - yesterdayMillis
    return when {
        diff < 0L -> YesterdayDifference(String.format(locale, decreaseFormat, formatDuration(-diff)), true)
        diff > 0L -> YesterdayDifference(String.format(locale, increaseFormat, formatDuration(diff)), false)
        else -> YesterdayDifference(String.format(locale, sameFormat, formatDuration(0L)), false)
    }
}

/** Udleder skærmtids-sessioner ud fra hændelser i intervallet [startTimeMillis, endTimeMillis]. */
fun extractUsageSessions(events: List<FocusUsageEvent>, startTimeMillis: Long, endTimeMillis: Long, excludedPackage: String? = null): List<FocusSession> {
    if (endTimeMillis <= startTimeMillis) return emptyList()
    val sessions = mutableListOf<FocusSession>()
    var activePackage: String? = null
    var activeStart: Long? = null
    var hasSeenSessionOrScreenEvent = false
    fun close(t: Long) {
        val s = activeStart ?: return
        val cStart = s.coerceIn(startTimeMillis, endTimeMillis)
        val cEnd = t.coerceIn(startTimeMillis, endTimeMillis)
        if (cEnd > cStart && !activePackage.isNullOrEmpty()) sessions.add(FocusSession(cStart, cEnd, activePackage!!))
        activePackage = null
        activeStart = null
    }
    for (event in events.sortedBy { it.timestampMillis }) {
        if (event.timestampMillis > endTimeMillis) break
        val inRange = event.timestampMillis >= startTimeMillis
        when (event.eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> {
                close(event.timestampMillis)
                if (inRange) hasSeenSessionOrScreenEvent = true
                if (excludedPackage == null || event.packageName != excludedPackage) {
                    activePackage = event.packageName
                    activeStart = event.timestampMillis
                }
            }
            UsageEvents.Event.ACTIVITY_PAUSED -> {
                if (activePackage == event.packageName) {
                    close(event.timestampMillis)
                    if (inRange) hasSeenSessionOrScreenEvent = true
                } else if (inRange && !hasSeenSessionOrScreenEvent && activePackage == null && (excludedPackage == null || event.packageName != excludedPackage)) {
                    val cEnd = event.timestampMillis.coerceIn(startTimeMillis, endTimeMillis)
                    if (cEnd > startTimeMillis && event.packageName.isNotEmpty()) sessions.add(FocusSession(startTimeMillis, cEnd, event.packageName))
                    hasSeenSessionOrScreenEvent = true
                }
            }
            UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN, UsageEvents.Event.DEVICE_SHUTDOWN -> {
                close(event.timestampMillis)
                if (inRange) hasSeenSessionOrScreenEvent = true
            }
        }
    }
    close(endTimeMillis)
    return sessions
}

/** Returnerer start- og sluttidspunkter for alle timer på datoen [date] i tidszonen [zoneId] (23, 24 el. 25 timer). */
fun getDayHourlyRanges(date: LocalDate, zoneId: ZoneId): List<Pair<Instant, Instant>> {
    val ranges = mutableListOf<Pair<Instant, Instant>>()
    var curr = date.atStartOfDay(zoneId)
    val end = date.plusDays(1).atStartOfDay(zoneId)
    while (curr.isBefore(end)) {
        val next = curr.plusHours(1).let { if (it.isAfter(end)) end else it }
        ranges.add(curr.toInstant() to next.toInstant())
        curr = next
    }
    return ranges
}

/** Beregner timesøjler for dagen, inklusive sommertid (23 el. 25 timer). Timen nu markeres med [HourlyBar.isCurrentHour]. */
fun calculateHourlyBars(events: List<FocusUsageEvent>, date: LocalDate, now: Instant, zoneId: ZoneId, excludedPackage: String? = null): List<HourlyBar> {
    val ranges = getDayHourlyRanges(date, zoneId)
    val start = ranges.firstOrNull()?.first?.toEpochMilli() ?: 0L
    val end = ranges.lastOrNull()?.second?.toEpochMilli() ?: 0L
    val nowMs = now.toEpochMilli()
    val sessions = extractUsageSessions(events, start, minOf(end, nowMs), excludedPackage)
    return ranges.mapIndexed { i, (s, e) ->
        val sMs = s.toEpochMilli(); val eMs = e.toEpochMilli()
        val dur = sessions.sumOf { maxOf(0L, minOf(it.endMillis, eMs) - maxOf(it.startMillis, sMs)) }
        val isCur = (nowMs in sMs until eMs) || (i == ranges.lastIndex && nowMs >= eMs)
        HourlyBar(hour = i, durationMillis = dur, isCurrentHour = isCur)
    }
}

/** Beregner skærmtid pr. pakkenavn i intervallet [startTimeMillis, endTimeMillis]. */
fun calculateUsageMillisByPackage(
    events: List<FocusUsageEvent>,
    startTimeMillis: Long,
    endTimeMillis: Long,
    excludedPackage: String? = null,
): Map<String, Long> =
    extractUsageSessions(events, startTimeMillis, endTimeMillis, excludedPackage)
        .groupBy { it.packageName }
        .mapValues { (_, s) -> s.sumOf { it.endMillis - it.startMillis } }

/** Beregner top-apps for perioden sorteret efter skærmtid faldende (højst [limit] stk, mindst ét minut). */
fun calculateTopApps(events: List<FocusUsageEvent>, startTimeMillis: Long, endTimeMillis: Long, excludedPackage: String? = null, resolveLabel: (String) -> String = { it }, limit: Int = 3): List<TopAppUsage> =
    calculateUsageMillisByPackage(events, startTimeMillis, endTimeMillis, excludedPackage)
        .filter { it.value >= 60_000L }
        .toList()
        .sortedByDescending { it.second }
        .take(limit)
        .map { (pkg, dur) -> TopAppUsage(pkg, resolveLabel(pkg), dur) }

/** Beregner skærmtid og antal oplåsninger for et givet tidsinterval [startTimeMillis, endTimeMillis]. */
fun calculateFocusData(events: List<FocusUsageEvent>, startTimeMillis: Long, endTimeMillis: Long, excludedPackage: String? = null): FocusData {
    if (endTimeMillis <= startTimeMillis) return FocusData(0L, 0)
    val unlocks = events.count { it.timestampMillis in startTimeMillis..endTimeMillis && it.eventType == UsageEvents.Event.KEYGUARD_HIDDEN }
    val totalTime = extractUsageSessions(events, startTimeMillis, endTimeMillis, excludedPackage).sumOf { it.endMillis - it.startMillis }
    return FocusData(screenTimeMillis = totalTime.coerceAtLeast(0L), unlockCount = unlocks)
}

/** Snit af de afsluttede dage med data (alle undtagen den sidste, som er i dag); null uden sådanne dage. */
fun weekAverageMillis(week: List<FocusDay>): Long? {
    val completed = week.dropLast(1).mapNotNull { it.screenTimeMillis }
    return if (completed.isEmpty()) null else completed.sum() / completed.size
}

/** Indlæser fokus-kortets tilstand. Returnerer NeedsAccess ved manglende tilladelse eller SecurityException (N3). */
suspend fun loadFocusCardState(hasAccess: suspend () -> Boolean, queryFocus: suspend () -> FocusData): CardState<FocusData> =
    if (!hasAccess()) CardState.NeedsAccess
    else try {
        CardState.Content(queryFocus())
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        CardState.NeedsAccess
    } catch (_: Throwable) {
        CardState.Error
    }

/** Tjekker om appen har adgang til brugsdata (PACKAGE_USAGE_STATS). */
fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
    @Suppress("DEPRECATION")
    val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

/** Åbner Android → Adgang til brugsdata i Systemindstillinger. */
fun openUsageAccessSettings(context: Context) {
    val packageIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(packageIntent)
    } catch (_: Throwable) {
        val genericIntent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        try { context.startActivity(genericIntent) } catch (_: Throwable) {}
    }
}

/** Åbner Digital Wellbeing på telefonen med fallback til adgang til brugsdata. */
fun openDigitalWellbeing(context: Context) {
    val wellbeingIntent = Intent("com.google.android.apps.wellbeing.action.HOME").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    try {
        context.startActivity(wellbeingIntent)
    } catch (_: Throwable) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.wellbeing")
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { context.startActivity(launchIntent) } catch (_: Throwable) { openUsageAccessSettings(context) }
        } else {
            openUsageAccessSettings(context)
        }
    }
}

/**
 * Ren in-memory cache for brugsdata (N5: gemmes aldrig på disk).
 * Husker de foregående dages skærmtid pr. (dato, zoneId, excludedPackage) og deler dagens hændelser
 * inden for samme minut mellem fokus-kortet og byg-siden.
 */
class FocusUsageMemoryCache {
    private data class PastKey(val date: LocalDate, val zoneId: String, val excludedPackage: String?)
    private data class TodayKey(val date: LocalDate, val zoneId: String, val excludedPackage: String?, val epochMinute: Long, val version: Int)

    private val pastMutex = Mutex()
    private val pastCache = LinkedHashMap<PastKey, List<FocusDay>>(4, 0.75f, true)

    private val todayMutex = Mutex()
    private val todayVersion = AtomicInteger(0)
    private var cachedTodayKey: TodayKey? = null
    private var cachedTodayEvents: List<FocusUsageEvent> = emptyList()

    /** Rydder dagens hændelser i hukommelsen (fx ved ON_STOP), mens de foregående dages skærmtid bevares. */
    fun invalidateToday() {
        todayVersion.incrementAndGet()
    }

    /** De 6 dage før [today], ældste først; hentes én dag ad gangen og kun én gang pr. dato og tidszone. */
    suspend fun getOrQueryPastDays(
        today: LocalDate,
        zoneId: ZoneId,
        excludedPackage: String?,
        queryEvents: suspend (startMs: Long, endMs: Long) -> List<FocusUsageEvent>,
    ): List<FocusDay> = pastMutex.withLock {
        val key = PastKey(today, zoneId.id, excludedPackage)
        pastCache[key]?.let { return@withLock it }
        val days = mutableListOf<FocusDay>()
        // Android sletter gamle hændelser: den første dag med hændelser kan være skåret over og regnes ikke med.
        // Derfor hentes en ekstra dag, som ikke selv vises.
        var earlierEvents = false
        for (daysAgo in 7L downTo 1L) {
            val date = today.minusDays(daysAgo)
            val (start, end) = focusDayRange(date, zoneId)
            val events = queryEvents(start.toEpochMilli(), end.toEpochMilli())
            if (daysAgo < 7L) {
                val complete = earlierEvents && events.isNotEmpty()
                days.add(FocusDay(date, if (complete) calculateFocusData(events, start.toEpochMilli(), end.toEpochMilli(), excludedPackage).screenTimeMillis else null))
            }
            earlierEvents = earlierEvents || events.isNotEmpty()
        }
        if (pastCache.size >= 4) {
            pastCache.keys.firstOrNull()?.let { pastCache.remove(it) }
        }
        if (earlierEvents) pastCache[key] = days // helt tomt svar kan skyldes, at adgangen lige er fjernet
        days
    }

    suspend fun getOrQueryTodayEvents(
        now: Instant,
        zoneId: ZoneId,
        excludedPackage: String?,
        startTodayMs: Long,
        endTodayMs: Long,
        queryEvents: suspend (startMs: Long, endMs: Long) -> List<FocusUsageEvent>,
    ): List<FocusUsageEvent> = todayMutex.withLock {
        val key = TodayKey(
            date = now.atZone(zoneId).toLocalDate(),
            zoneId = zoneId.id,
            excludedPackage = excludedPackage,
            epochMinute = now.epochSecond / 60L,
            version = todayVersion.get(),
        )
        if (cachedTodayKey == key) return@withLock cachedTodayEvents
        val events = queryEvents(startTodayMs, endTodayMs)
        cachedTodayKey = key
        cachedTodayEvents = events
        events
    }
}

val sharedFocusUsageCache = FocusUsageMemoryCache()

internal fun queryUsageEventsList(
    usageStatsManager: UsageStatsManager,
    startMs: Long,
    endMs: Long,
): List<FocusUsageEvent> {
    val events = usageStatsManager.queryEvents(startMs, endMs)
    val eventList = mutableListOf<FocusUsageEvent>()
    val event = UsageEvents.Event()
    while (events.hasNextEvent()) {
        events.getNextEvent(event)
        eventList.add(FocusUsageEvent(timestampMillis = event.timeStamp, eventType = event.eventType, packageName = event.packageName.orEmpty()))
    }
    return eventList
}

/** Henter fokusdata fra en abstrakt hændelseskilde med in-memory cache. */
suspend fun queryFocusDataWithSource(
    now: Instant,
    zoneId: ZoneId,
    excludedPackage: String?,
    cache: FocusUsageMemoryCache = sharedFocusUsageCache,
    queryEvents: suspend (startMs: Long, endMs: Long) -> List<FocusUsageEvent>,
    resolveLabel: (String) -> String = { it },
): FocusData {
    val todayDate = now.atZone(zoneId).toLocalDate()
    val (startToday, endToday) = dayFocusTimeRange(now, zoneId)
    val startTodayMs = startToday.toEpochMilli()
    val endTodayMs = endToday.toEpochMilli()

    val pastDays = cache.getOrQueryPastDays(todayDate, zoneId, excludedPackage, queryEvents)
    val todayEvents = cache.getOrQueryTodayEvents(
        now = now,
        zoneId = zoneId,
        excludedPackage = excludedPackage,
        startTodayMs = startTodayMs,
        endTodayMs = endTodayMs,
        queryEvents = queryEvents,
    )
    val todayData = calculateFocusData(todayEvents, startTodayMs, endTodayMs, excludedPackage)
    return todayData.copy(
        yesterdayScreenTimeMillis = pastDays.last().screenTimeMillis,
        hourlyBars = calculateHourlyBars(todayEvents, todayDate, now, zoneId, excludedPackage),
        topApps = calculateTopApps(todayEvents, startTodayMs, endTodayMs, excludedPackage, resolveLabel = resolveLabel),
        week = pastDays + FocusDay(todayDate, todayData.screenTimeMillis),
    )
}

/** Henter dagens og ugens fokusdata fra UsageStatsManager på Dispatchers.IO (N5, N10: gemmes ikke). */
suspend fun queryUsageStatsFocusData(
    context: Context,
    now: Instant = Instant.now(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): FocusData = withContext(Dispatchers.IO) {
    val usageStatsManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return@withContext FocusData(0L, 0)
    val pm = context.packageManager
    queryFocusDataWithSource(
        now = now,
        zoneId = zoneId,
        excludedPackage = context.packageName,
        cache = sharedFocusUsageCache,
        queryEvents = { startMs, endMs -> queryUsageEventsList(usageStatsManager, startMs, endMs) },
        resolveLabel = { pkg ->
            try {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Throwable) {
                pkg.substringAfterLast('.')
            }
        },
    )
}

/**
 * Fokus-kort til hjemskærmens "balance"-side (F16, N4, N10).
 * Første kort: dagens skærmtid og oplåsninger, forskel mod i går og top 3 apps; andet kort: de seneste 7 dage.
 * Ved tryk på første kort: timesøjler (nu i accent, andre i pastel-sky) og link til Digital Wellbeing.
 */
@Composable
fun FocusCard(
    modifier: Modifier = Modifier,
    loadFocus: (suspend () -> FocusData)? = null,
    hasPermission: (suspend () -> Boolean)? = null,
    onGrantAccess: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onOpenWellbeing: (() -> Unit)? = null,
    initialExpanded: Boolean = false,
    reloadTrigger: Any? = null,
    now: () -> Instant = Instant::now,
) {
    val context = LocalContext.current
    var permissionAttempt by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(initialExpanded) }

    val actualHasPermission = hasPermission ?: { hasUsageStatsPermission(context) }
    val actualLoadFocus = loadFocus ?: { queryUsageStatsFocusData(context, now()) } // tidszonen læses ved hver hentning, så den følger med på rejse
    val actualOnGrantAccess = onGrantAccess ?: { openUsageAccessSettings(context); permissionAttempt++; Unit }
    val actualOnOpenWellbeing = onOpenWellbeing ?: { openDigitalWellbeing(context) }

    val hoursMinutesFmt = stringResource(R.string.duration_hours_minutes)
    val hoursFmt = stringResource(R.string.duration_hours)
    val minutesFmt = stringResource(R.string.duration_minutes)
    val formatDuration: (Long) -> String = { ms -> formatScreenTime(ms, hoursMinutesFmt, hoursFmt, minutesFmt) }
    val diffSameFmt = stringResource(R.string.focus_diff_same)
    val diffDecreaseFmt = stringResource(R.string.focus_diff_decrease)
    val diffIncreaseFmt = stringResource(R.string.focus_diff_increase)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S2)) {
    LoadedCard(
        load = { loadFocusCardState(actualHasPermission, actualLoadFocus) },
        modifier = Modifier.testTag("focusCard").clickable(role = Role.Button) {
            if (onClick != null) onClick() else expanded = !expanded
        },
        refreshAfterMs = { millisToNextMinute(LocalDateTime.now()) },
        cacheKey = "focus",
        today = { now().atZone(ZoneId.systemDefault()).toLocalDate() },
        reloadTrigger = reloadTrigger to permissionAttempt,
        onGrantAccess = actualOnGrantAccess,
        needsAccessTitle = stringResource(R.string.focus_grant_access_title),
        needsAccessExplanation = stringResource(R.string.focus_grant_access_explanation),
        below = { data -> if (data.week.isNotEmpty()) WeekCard(data.week, formatDuration) },
    ) { data ->
        val safeUnlocks = data.unlockCount.coerceAtLeast(0)
        Column(Modifier.fillMaxWidth()) {
            // Med stor skrift ombrydes oplåsningerne til egen linje.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    BasicText(stringResource(R.string.focus_screen_time), style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted))
                    BasicText(formatDuration(data.screenTimeMillis), style = DarkIOType.Title.copy(color = DarkIOColors.Ink), modifier = Modifier.testTag("focusScreenTime"))
                }
                Column(horizontalAlignment = Alignment.End) {
                    BasicText(pluralStringResource(R.plurals.focus_unlocks, safeUnlocks), style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted))
                    BasicText(safeUnlocks.toString(), style = DarkIOType.Title.copy(color = DarkIOColors.Ink), modifier = Modifier.testTag("focusUnlockCount"))
                }
            }
            data.yesterdayScreenTimeMillis?.let { yesterday ->
                val diff = formatYesterdayDifference(
                    todayMillis = data.screenTimeMillis,
                    yesterdayMillis = yesterday,
                    sameFormat = diffSameFmt,
                    decreaseFormat = diffDecreaseFmt,
                    increaseFormat = diffIncreaseFmt,
                    formatDuration = formatDuration,
                )
                Spacer(Modifier.height(DarkIOSpace.S1))
                BasicText(diff.text, style = DarkIOType.Data.copy(color = if (diff.isDecrease) DarkIOColors.Positive else DarkIOColors.InkSoft), modifier = Modifier.testTag("focusDifference"))
            }
            if (data.topApps.isNotEmpty()) {
                Spacer(Modifier.height(DarkIOSpace.S2))
                Column(Modifier.fillMaxWidth().testTag("focusTopApps"), verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S1)) {
                    for ((i, app) in data.topApps.withIndex()) {
                        Row(Modifier.fillMaxWidth().testTag("focusTopApp_$i"), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            BasicText(app.appLabel, style = DarkIOType.Body.copy(color = DarkIOColors.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = DarkIOSpace.S2))
                            BasicText(formatDuration(app.durationMillis), style = DarkIOType.Data.copy(color = DarkIOColors.InkSoft))
                        }
                    }
                }
            }
            if (expanded) {
                if (data.hourlyBars.isNotEmpty()) {
                    Spacer(Modifier.height(DarkIOSpace.S2))
                    val maxHourly = (data.hourlyBars.maxOfOrNull { it.durationMillis } ?: 0L).coerceAtLeast(1L)
                    Row(Modifier.fillMaxWidth().height(28.dp).testTag("focusHourlyChart"), Arrangement.spacedBy(2.dp), Alignment.Bottom) {
                        for (bar in data.hourlyBars) {
                            val fraction = (bar.durationMillis.toFloat() / maxHourly).coerceIn(0f, 1f)
                            Box(Modifier.weight(1f).height(maxOf(DarkIOSize.BarMinHeight, 28.dp * fraction)).clip(DarkIOShapes.Sm).background(if (bar.isCurrentHour) DarkIOColors.Accent else DarkIOColors.Sky).testTag("focusBar_${bar.hour}"))
                        }
                    }
                }
                Spacer(Modifier.height(DarkIOSpace.S2))
                BasicText(
                    stringResource(R.string.focus_digital_wellbeing),
                    style = DarkIOType.Button.copy(color = DarkIOColors.Accent),
                    modifier = Modifier.heightIn(min = DarkIOSize.TouchMin).clickable(role = Role.Button, onClick = actualOnOpenWellbeing).padding(vertical = DarkIOSpace.S2).testTag("focusDigitalWellbeingLink"),
                )
            }
        }
    }
    }
}

/** De seneste 7 dage som søjler (i dag i accent) med snittet for de afsluttede dage; dage uden data står tomme. */
@Composable
private fun WeekCard(week: List<FocusDay>, formatDuration: (Long) -> String) {
    val noData = stringResource(R.string.focus_week_no_data)
    val max = week.maxOf { it.screenTimeMillis ?: 0L }.coerceAtLeast(1L)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(DarkIOShapes.Lg)
            .background(DarkIOColors.SurfaceGlass)
            .border(DarkIOSize.LineWidth, DarkIOColors.Line, DarkIOShapes.Lg)
            .padding(DarkIOSpace.S4)
            .testTag("focusWeekCard"),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(stringResource(R.string.focus_week_title), style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted))
            weekAverageMillis(week)?.let {
                BasicText(stringResource(R.string.focus_week_average, formatDuration(it)), style = DarkIOType.Label.copy(color = DarkIOColors.InkSoft), modifier = Modifier.testTag("focusWeekAverage"))
            }
        }
        Spacer(Modifier.height(DarkIOSpace.S3))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(DarkIOSpace.S2)) {
            for ((i, day) in week.withIndex()) {
                val name = day.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale("da"))
                val description = "$name, ${day.screenTimeMillis?.let(formatDuration) ?: noData}"
                Column(
                    Modifier.weight(1f).testTag("focusDay_$i").semantics(mergeDescendants = true) { contentDescription = description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.fillMaxWidth().height(DarkIOSize.WeekBarHeight), contentAlignment = Alignment.BottomCenter) {
                        day.screenTimeMillis?.let { millis ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(maxOf(DarkIOSize.BarMinHeight, DarkIOSize.WeekBarHeight * (millis.toFloat() / max)))
                                    .clip(DarkIOShapes.Sm)
                                    .background(if (i == week.lastIndex) DarkIOColors.Accent else DarkIOColors.Sky)
                                    .testTag("focusDayBar_$i"),
                            )
                        }
                    }
                    Spacer(Modifier.height(DarkIOSpace.S1))
                    BasicText(name.take(1), style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted), modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}
