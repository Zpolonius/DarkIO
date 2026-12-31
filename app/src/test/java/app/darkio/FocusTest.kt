package app.darkio

import android.app.usage.UsageEvents
import app.darkio.dashboard.CardState
import app.darkio.dashboard.FocusData
import app.darkio.dashboard.FocusDay
import app.darkio.dashboard.FocusUsageEvent
import app.darkio.dashboard.FocusUsageMemoryCache
import app.darkio.dashboard.calculateFocusData
import app.darkio.dashboard.calculateHourlyBars
import app.darkio.dashboard.calculateTopApps
import app.darkio.dashboard.dayFocusTimeRange
import app.darkio.dashboard.formatScreenTime
import app.darkio.dashboard.formatYesterdayDifference
import app.darkio.dashboard.loadFocusCardState
import app.darkio.dashboard.queryFocusDataWithSource
import app.darkio.dashboard.weekAverageMillis
import app.darkio.dashboard.focusDayRange
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTest {
    private val zone = ZoneId.of("UTC")
    private val cphZone = ZoneId.of("Europe/Copenhagen")

    private fun instant(day: Int, hour: Int, minute: Int = 0, second: Int = 0, z: ZoneId = zone) =
        LocalDateTime.of(2026, 11, day, hour, minute, second).atZone(z).toInstant()

    @Test
    fun dayFocusTimeRangeStartsAtMidnightOfCurrentDay() {
        val now = instant(16, 14, 30)
        val (start, end) = dayFocusTimeRange(now, zone)
        assertEquals(instant(16, 0), start)
        assertEquals(now, end)
    }

    @Test
    fun focusResetsAtMidnight() {
        val beforeMidnight = instant(16, 23, 59, 59)
        val (startBefore, endBefore) = dayFocusTimeRange(beforeMidnight, zone)
        assertEquals(instant(16, 0), startBefore)
        assertEquals(beforeMidnight, endBefore)

        val pastMidnight = instant(17, 0, 0, 1)
        val (startAfter, endAfter) = dayFocusTimeRange(pastMidnight, zone)
        assertEquals(instant(17, 0), startAfter)
        assertEquals(pastMidnight, endAfter)
        assertTrue(startAfter.isAfter(endBefore))
    }

    @Test
    fun calculateFocusDataHandlesDaylightSavingTimeTransitionSpring23Hours() {
        // Sidste søndag i marts 2026 (29. marts 2026): skift til sommertid kl. 02:00 -> 03:00 (23-timers dag)
        val springNow = ZonedDateTime.of(2026, 3, 29, 15, 0, 0, 0, cphZone).toInstant()
        val (startSpring, endSpring) = dayFocusTimeRange(springNow, cphZone)
        val expectedStart = ZonedDateTime.of(2026, 3, 29, 0, 0, 0, 0, cphZone).toInstant()
        assertEquals(expectedStart, startSpring)
        assertEquals(springNow, endSpring)

        val t0 = startSpring.toEpochMilli()
        val tMidday = springNow.toEpochMilli()

        // Test hændelser under sommertidsskiftet
        val events = listOf(
            FocusUsageEvent(t0 + 1 * 3600_000L, UsageEvents.Event.KEYGUARD_HIDDEN), // 01:00
            FocusUsageEvent(t0 + 1 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.browser"),
            FocusUsageEvent(t0 + 3 * 3600_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.browser"), // 04:00 (1 time reel varighed pga. 02->03 spring)
            FocusUsageEvent(t0 + 4 * 3600_000L, UsageEvents.Event.KEYGUARD_HIDDEN),
        )

        val result = calculateFocusData(events, t0, tMidday)
        assertEquals(2, result.unlockCount)
        assertEquals(2 * 3600_000L, result.screenTimeMillis)
    }

    @Test
    fun calculateFocusDataHandlesDaylightSavingTimeTransitionAutumn25Hours() {
        // Sidste søndag i oktober 2026 (25. oktober 2026): skift til vintertid kl. 03:00 -> 02:00 (25-timers dag)
        val autumnNow = ZonedDateTime.of(2026, 10, 25, 23, 0, 0, 0, cphZone).toInstant()
        val (startAutumn, endAutumn) = dayFocusTimeRange(autumnNow, cphZone)
        val expectedStart = ZonedDateTime.of(2026, 10, 25, 0, 0, 0, 0, cphZone).toInstant()
        assertEquals(expectedStart, startAutumn)
        assertEquals(autumnNow, endAutumn)

        val t0 = startAutumn.toEpochMilli()
        val tEnd = autumnNow.toEpochMilli()

        val events = listOf(
            FocusUsageEvent(t0 + 2 * 3600_000L, UsageEvents.Event.KEYGUARD_HIDDEN),
            FocusUsageEvent(t0 + 3 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.notes"),
            FocusUsageEvent(t0 + 4 * 3600_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.notes"),
        )
        val result = calculateFocusData(events, t0, tEnd)
        assertEquals(1, result.unlockCount)
        assertEquals(3600_000L, result.screenTimeMillis)
    }

    @Test
    fun calculateFocusDataAggregatesScreenTimeAndUnlocks() {
        val start = instant(16, 0).toEpochMilli()
        val end = instant(16, 18).toEpochMilli()

        val events = listOf(
            // Gårsdagens hændelse ignoreres
            FocusUsageEvent(instant(15, 23).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            // Dagens oplåsninger
            FocusUsageEvent(instant(16, 8).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            FocusUsageEvent(instant(16, 12).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            // App A: 09:00 - 09:30 (30 min)
            FocusUsageEvent(instant(16, 9, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(16, 9, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a"),
            // App B: 10:00 - 10:45 (45 min)
            FocusUsageEvent(instant(16, 10, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.b"),
            FocusUsageEvent(instant(16, 10, 45).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.b"),
            // App C: 11:00 - skærm slukkes kl. 11:15 (15 min)
            FocusUsageEvent(instant(16, 11, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.c"),
            FocusUsageEvent(instant(16, 11, 15).toEpochMilli(), UsageEvents.Event.SCREEN_NON_INTERACTIVE),
            // DarkIO selv ignoreres
            FocusUsageEvent(instant(16, 14, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.darkio"),
            FocusUsageEvent(instant(16, 14, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.darkio"),
        )

        val result = calculateFocusData(events, start, end, excludedPackage = "app.darkio")
        assertEquals(2, result.unlockCount)
        // 30 min + 45 min + 15 min = 90 min = 5_400_000 ms
        assertEquals(90 * 60 * 1000L, result.screenTimeMillis)
    }

    @Test
    fun calculateFocusDataClampsMidnightCrossingSessions() {
        val start = instant(16, 0).toEpochMilli()
        val end = instant(16, 6).toEpochMilli()

        // App startet før midnat og afsluttet 00:20 i dag
        val events = listOf(
            FocusUsageEvent(instant(16, 0, 20).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.night"),
        )

        val result = calculateFocusData(events, start, end)
        assertEquals(20 * 60 * 1000L, result.screenTimeMillis)
    }

    @Test
    fun calculateFocusDataDoesNotDoubleCountPausedAfterScreenOffOrExcludedApp() {
        val start = instant(16, 0).toEpochMilli()
        val end = instant(16, 20).toEpochMilli()

        val events = listOf(
            // App A: 09:00 - 09:10 (10 min), skærm slukker kl. 09:10, ACTIVITY_PAUSED ankommer bagefter kl. 09:10:01
            FocusUsageEvent(instant(16, 9, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(16, 9, 10).toEpochMilli(), UsageEvents.Event.SCREEN_NON_INTERACTIVE),
            FocusUsageEvent(instant(16, 9, 10, 1).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a"),
            // App B: 14:00 - 14:05 (5 min), bruger går til DarkIO kl. 14:05, App B's ACTIVITY_PAUSED ankommer bagefter
            FocusUsageEvent(instant(16, 14, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.b"),
            FocusUsageEvent(instant(16, 14, 5).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.darkio"),
            FocusUsageEvent(instant(16, 14, 5, 1).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.b"),
            // Senere løsrevet ACTIVITY_PAUSED kl. 18:00 efter låseskærm
            FocusUsageEvent(instant(16, 18, 0).toEpochMilli(), UsageEvents.Event.KEYGUARD_SHOWN),
            FocusUsageEvent(instant(16, 18, 0, 1).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.c"),
        )

        val result = calculateFocusData(events, start, end, excludedPackage = "app.darkio")
        assertEquals(15 * 60 * 1000L, result.screenTimeMillis)
    }

    @Test
    fun calculateFocusDataCarriesResumedBeforeMidnightAcrossDayBoundary() {
        val start = instant(16, 0).toEpochMilli()
        val end = instant(16, 6).toEpochMilli()

        val events = listOf(
            FocusUsageEvent(instant(15, 23, 40).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.night"),
            FocusUsageEvent(instant(16, 0, 15).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.night"),
        )

        val result = calculateFocusData(events, start, end)
        assertEquals(15 * 60 * 1000L, result.screenTimeMillis)
    }

    private fun formatDuration(ms: Long) = formatScreenTime(ms, "%1\$d t %2\$d m", "%1\$d t", "%1\$d m")

    @Test
    fun formatScreenTimeFormatsMinutesAndHours() {
        assertEquals("0 m", formatDuration(0L))
        assertEquals("45 m", formatDuration(45 * 60 * 1000L))
        assertEquals("1 t", formatDuration(60 * 60 * 1000L))
        assertEquals("1 t 24 m", formatDuration(84 * 60 * 1000L))
        assertEquals("2 t 15 m", formatDuration(135 * 60 * 1000L))
    }

    @Test
    fun loadFocusCardStateReturnsNeedsAccessWhenNoAccess() = runTest {
        val state = loadFocusCardState({ false }, { FocusData(3600_000L, 5) })
        assertEquals(CardState.NeedsAccess, state)
    }

    @Test
    fun loadFocusCardStateReturnsContentWhenAccessGranted() = runTest {
        val state = loadFocusCardState({ true }, { FocusData(3600_000L, 5) })
        assertEquals(CardState.Content(FocusData(3600_000L, 5)), state)
    }

    @Test
    fun loadFocusCardStateReturnsNeedsAccessOnSecurityException() = runTest {
        val state = loadFocusCardState({ true }, { throw SecurityException("Denied") })
        assertEquals(CardState.NeedsAccess, state)
    }

    @Test
    fun loadFocusCardStateReturnsErrorOnOtherThrowable() = runTest {
        val state = loadFocusCardState({ true }, { error("Failure") })
        assertEquals(CardState.Error, state)
    }

    @Test(expected = CancellationException::class)
    fun loadFocusCardStateRethrowsCancellationException() = runTest {
        loadFocusCardState({ true }, { throw CancellationException("Cancelled") })
    }

    @Test
    fun focusDayRangeCoversFullDayMidnightToMidnight() {
        val (startYesterday, endYesterday) = focusDayRange(LocalDate.of(2026, 11, 15), zone)
        assertEquals(instant(15, 0), startYesterday)
        assertEquals(instant(16, 0), endYesterday)
    }

    @Test
    fun calculateHourlyBarsForStandardDayProduces24BarsAndAggregatesSessions() {
        val date = LocalDate.of(2026, 11, 16)
        val now = instant(16, 14, 30)
        val events = listOf(
            // App i time 9: 09:15 - 09:45 (30m)
            FocusUsageEvent(instant(16, 9, 15).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.browser"),
            FocusUsageEvent(instant(16, 9, 45).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.browser"),
            // App på tværs af time 10 og 11: 10:45 - 11:15 (15m i time 10, 15m i time 11)
            FocusUsageEvent(instant(16, 10, 45).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.chat"),
            FocusUsageEvent(instant(16, 11, 15).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.chat"),
        )

        val bars = calculateHourlyBars(events, date, now, zone)
        assertEquals(24, bars.size)
        assertEquals(30 * 60 * 1000L, bars[9].durationMillis)
        assertEquals(15 * 60 * 1000L, bars[10].durationMillis)
        assertEquals(15 * 60 * 1000L, bars[11].durationMillis)
        assertEquals(0L, bars[8].durationMillis)
        assertEquals(0L, bars[12].durationMillis)
        assertEquals(60 * 60 * 1000L, bars.sumOf { it.durationMillis })
    }

    @Test
    fun calculateHourlyBarsHandlesDaylightSavingTimeTransitionSpring23Hours() {
        // Sidste søndag i marts 2026: 23 timer i Europe/Copenhagen (kl. 02:00 -> 03:00 springes over)
        val date = LocalDate.of(2026, 3, 29)
        val springNow = ZonedDateTime.of(2026, 3, 29, 15, 0, 0, 0, cphZone).toInstant()
        val t0 = date.atStartOfDay(cphZone).toInstant().toEpochMilli()

        val events = listOf(
            // Hændelse kl. 01:00 CET (time index 1)
            FocusUsageEvent(t0 + 1 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.reader"),
            FocusUsageEvent(t0 + 1 * 3600_000L + 20 * 60_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.reader"),
            // Hændelse kl. 04:00 CEST (time index 3 i 23-timers dagen)
            FocusUsageEvent(t0 + 3 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.reader"),
            FocusUsageEvent(t0 + 3 * 3600_000L + 40 * 60_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.reader"),
        )

        val bars = calculateHourlyBars(events, date, springNow, cphZone)
        assertEquals(23, bars.size)
        assertEquals(20 * 60 * 1000L, bars[1].durationMillis)
        assertEquals(40 * 60 * 1000L, bars[3].durationMillis)
        assertEquals(60 * 60 * 1000L, bars.sumOf { it.durationMillis })
    }

    @Test
    fun calculateHourlyBarsHandlesDaylightSavingTimeTransitionAutumn25Hours() {
        // Sidste søndag i oktober 2026: 25 timer i Europe/Copenhagen (kl. 02:00 -> 03:00 gentages)
        val date = LocalDate.of(2026, 10, 25)
        val autumnNow = ZonedDateTime.of(2026, 10, 25, 23, 0, 0, 0, cphZone).toInstant()
        val t0 = date.atStartOfDay(cphZone).toInstant().toEpochMilli()

        val events = listOf(
            // Time index 2 (første 02:00-03:00)
            FocusUsageEvent(t0 + 2 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.night"),
            FocusUsageEvent(t0 + 2 * 3600_000L + 25 * 60_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.night"),
            // Time index 3 (gentaget 02:00-03:00)
            FocusUsageEvent(t0 + 3 * 3600_000L, UsageEvents.Event.ACTIVITY_RESUMED, "app.night"),
            FocusUsageEvent(t0 + 3 * 3600_000L + 35 * 60_000L, UsageEvents.Event.ACTIVITY_PAUSED, "app.night"),
        )

        val bars = calculateHourlyBars(events, date, autumnNow, cphZone)
        assertEquals(25, bars.size)
        assertEquals(25 * 60 * 1000L, bars[2].durationMillis)
        assertEquals(35 * 60 * 1000L, bars[3].durationMillis)
        assertEquals(60 * 60 * 1000L, bars.sumOf { it.durationMillis })
    }

    @Test
    fun calculateHourlyBarsMarksCurrentHour() {
        val date = LocalDate.of(2026, 11, 16)
        val now = instant(16, 14, 30) // Time index 14
        val bars = calculateHourlyBars(emptyList(), date, now, zone)
        assertEquals(24, bars.size)
        assertTrue(bars[14].isCurrentHour)
        assertFalse(bars[13].isCurrentHour)
        assertFalse(bars[15].isCurrentHour)
    }

    @Test
    fun calculateTopAppsLimitsToTop3AndSortsDescending() {
        val start = instant(16, 0).toEpochMilli()
        val end = instant(16, 20).toEpochMilli()
        val events = listOf(
            FocusUsageEvent(instant(16, 1).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.d"),
            FocusUsageEvent(instant(16, 1, 10).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.d"), // 10m
            FocusUsageEvent(instant(16, 2).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.b"),
            FocusUsageEvent(instant(16, 2, 40).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.b"), // 40m
            FocusUsageEvent(instant(16, 3).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(16, 3, 50).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a"), // 50m
            FocusUsageEvent(instant(16, 4).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.c"),
            FocusUsageEvent(instant(16, 4, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.c"), // 30m
            FocusUsageEvent(instant(16, 5).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.darkio"),
            FocusUsageEvent(instant(16, 5, 20).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.darkio"), // DarkIO ekskluderes
        )

        val topApps = calculateTopApps(
            events = events,
            startTimeMillis = start,
            endTimeMillis = end,
            excludedPackage = "app.darkio",
            resolveLabel = { it.removePrefix("app.").uppercase() },
        )

        assertEquals(3, topApps.size)
        assertEquals("A", topApps[0].appLabel)
        assertEquals(50 * 60 * 1000L, topApps[0].durationMillis)
        assertEquals("B", topApps[1].appLabel)
        assertEquals(40 * 60 * 1000L, topApps[1].durationMillis)
        assertEquals("C", topApps[2].appLabel)
        assertEquals(30 * 60 * 1000L, topApps[2].durationMillis)
    }

    @Test
    fun formatYesterdayDifferenceReturnsPositiveOnDecrease() {
        val diffSame = "%1\$s mod i går"
        val diffDecrease = "↓ %1\$s mod i går"
        val diffIncrease = "↑ %1\$s mod i går"

        // Fald i skærmtid -> isDecrease = true (positive-farve)
        val decrease = formatYesterdayDifference(60 * 60 * 1000L, 80 * 60 * 1000L, diffSame, diffDecrease, diffIncrease, ::formatDuration)
        assertEquals("↓ 20 m mod i går", decrease.text)
        assertTrue(decrease.isDecrease)

        // Stigning i skærmtid -> isDecrease = false (ikke positive)
        val increase = formatYesterdayDifference(90 * 60 * 1000L, 60 * 60 * 1000L, diffSame, diffDecrease, diffIncrease, ::formatDuration)
        assertEquals("↑ 30 m mod i går", increase.text)
        assertFalse(increase.isDecrease)

        // Samme skærmtid
        val same = formatYesterdayDifference(60 * 60 * 1000L, 60 * 60 * 1000L, diffSame, diffDecrease, diffIncrease, ::formatDuration)
        assertEquals("0 m mod i går", same.text)
        assertFalse(same.isDecrease)

        // Ingen data i går
        val noYesterday = formatYesterdayDifference(45 * 60 * 1000L, 0L, diffSame, diffDecrease, diffIncrease, ::formatDuration)
        assertEquals("↑ 45 m mod i går", noYesterday.text)
        assertFalse(noYesterday.isDecrease)
    }

    @Test
    fun yesterdayScreenTimeIsCachedInMemoryAndMinuteRefreshQueriesOnlyToday() = runTest {
        val cache = FocusUsageMemoryCache()
        val queriedRanges = mutableListOf<Pair<Long, Long>>()

        val nov15Start = instant(15, 0).toEpochMilli()
        val nov16Start = instant(16, 0).toEpochMilli()
        val nov17Start = instant(17, 0).toEpochMilli()

        val events = listOf(
            // I forgårs (14. nov), så 15. nov er en hel dag
            FocusUsageEvent(instant(14, 10, 0).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            // I går (15. nov): 20 min + 1 oplåsning
            FocusUsageEvent(instant(15, 10, 0).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            FocusUsageEvent(instant(15, 10, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(15, 10, 20).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a"),
            // I dag (16. nov): 15 min kl. 09:00 + 10 min kl. 10:00:30
            FocusUsageEvent(instant(16, 9, 0).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN),
            FocusUsageEvent(instant(16, 9, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(16, 9, 15).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a"),
            FocusUsageEvent(instant(16, 10, 0, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.b"),
            FocusUsageEvent(instant(16, 10, 1, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.b"),
            // Efter midnat (17. nov): 5 min
            FocusUsageEvent(instant(17, 0, 0, 30).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.c"),
            FocusUsageEvent(instant(17, 0, 1, 0).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.c"),
        )

        val source: suspend (Long, Long) -> List<FocusUsageEvent> = { startMs, endMs ->
            queriedRanges.add(startMs to endMs)
            events.filter { it.timestampMillis in startMs..endMs }
        }

        // 1. opslag kl. 10:00 (16. nov): henter de tidligere dage én gang (6 viste + 1 ekstra) + i dag
        val t1 = instant(16, 10, 0)
        val d1 = queryFocusDataWithSource(t1, zone, "app.darkio", cache = cache, queryEvents = source)
        assertEquals(20 * 60_000L, d1.yesterdayScreenTimeMillis)
        assertEquals(15 * 60_000L, d1.screenTimeMillis)
        assertEquals(1, d1.unlockCount)
        assertEquals(8, queriedRanges.size)
        assertEquals((9..15).map { instant(it, 0).toEpochMilli() to instant(it + 1, 0).toEpochMilli() }, queriedRanges.take(7))
        assertEquals(nov16Start to t1.toEpochMilli(), queriedRanges[7])

        // 2. opslag kl. 10:01 (minut-opdatering): henter KUN i dag (app.b åben i 30s indtil kl. 10:01)
        val t2 = instant(16, 10, 1)
        val d2 = queryFocusDataWithSource(t2, zone, "app.darkio", cache = cache, queryEvents = source)
        assertEquals(20 * 60_000L, d2.yesterdayScreenTimeMillis)
        assertEquals(15 * 60_000L + 30_000L, d2.screenTimeMillis)
        assertEquals(9, queriedRanges.size)
        assertEquals(nov16Start to t2.toEpochMilli(), queriedRanges[8])

        // 3. opslag kl. 10:02 (minut-opdatering): henter KUN i dag
        val t3 = instant(16, 10, 2)
        val d3 = queryFocusDataWithSource(t3, zone, "app.darkio", cache = cache, queryEvents = source)
        assertEquals(20 * 60_000L, d3.yesterdayScreenTimeMillis)
        assertEquals(16 * 60_000L, d3.screenTimeMillis)
        assertEquals(10, queriedRanges.size)
        assertEquals(nov16Start to t3.toEpochMilli(), queriedRanges[9])

        // 4. opslag efter midnat (17. nov kl. 00:01): ny dato -> de tidligere dage hentes igen én gang
        val t4 = instant(17, 0, 1)
        val d4 = queryFocusDataWithSource(t4, zone, "app.darkio", cache = cache, queryEvents = source)
        assertEquals(16 * 60_000L, d4.yesterdayScreenTimeMillis)
        assertEquals(30_000L, d4.screenTimeMillis)
        assertEquals(18, queriedRanges.size)
        assertEquals(nov16Start to nov17Start, queriedRanges[16])
        assertEquals(nov17Start to t4.toEpochMilli(), queriedRanges[17])

        // 5. opslag kl. 00:02 (17. nov): de tidligere dage er nu cachet for den nye dato
        val t5 = instant(17, 0, 2)
        queryFocusDataWithSource(t5, zone, "app.darkio", cache = cache, queryEvents = source)
        assertEquals(19, queriedRanges.size)
        assertEquals(nov17Start to t5.toEpochMilli(), queriedRanges[18])
    }

    @Test
    fun focusQueryAlwaysHasDetailsAndReusesTodaysEventsWithinTheMinute() = runTest {
        val cache = FocusUsageMemoryCache()
        var todayQueries = 0
        val events = session(instant(16, 9, 0), instant(16, 9, 30), "app.browser")
        val source: suspend (Long, Long) -> List<FocusUsageEvent> = { startMs, endMs ->
            if (startMs == instant(16, 0).toEpochMilli()) todayQueries++
            events.filter { it.timestampMillis in startMs..endMs }
        }

        for (second in listOf(10, 20)) {
            val data = queryFocusDataWithSource(instant(16, 10, 0, second), zone, "app.darkio", cache = cache, queryEvents = source, resolveLabel = { "Browser" })
            assertEquals(30 * 60_000L, data.screenTimeMillis)
            assertEquals(24, data.hourlyBars.size)
            assertEquals(30 * 60_000L, data.hourlyBars[9].durationMillis)
            assertEquals(listOf("Browser"), data.topApps.map { it.appLabel })
        }
        assertEquals(1, todayQueries)
    }

    @Test
    fun focusFormattersAcceptResourceStrings() {
        assertEquals("1 h 5 m", formatScreenTime(65 * 60_000L, "%1\$d h %2\$d m", "%1\$d h", "%1\$d m"))
        val diff = formatYesterdayDifference(
            todayMillis = 40 * 60_000L,
            yesterdayMillis = 60 * 60_000L,
            sameFormat = "%1\$s vs yesterday",
            decreaseFormat = "↓ %1\$s vs yesterday",
            increaseFormat = "↑ %1\$s vs yesterday",
            formatDuration = { ms -> formatScreenTime(ms, "%1\$d h %2\$d m", "%1\$d h", "%1\$d m") },
        )
        assertEquals("↓ 20 m vs yesterday", diff.text)
        assertTrue(diff.isDecrease)
    }

    private fun session(from: Instant, to: Instant, pkg: String = "app.a") = listOf(
        FocusUsageEvent(from.toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, pkg),
        FocusUsageEvent(to.toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, pkg),
    )

    private suspend fun focusData(events: List<FocusUsageEvent>, now: Instant, z: ZoneId = zone) =
        queryFocusDataWithSource(now, z, "app.darkio", cache = FocusUsageMemoryCache(), queryEvents = { from, to ->
            events.filter { it.timestampMillis >= from && it.timestampMillis < to }
        })

    @Test
    fun weekIsTodayAndSixDaysBeforeWithMidnightCrossingSplit() = runTest {
        // En hændelse hver dag fra 9. (dagen før ugen), og en session hen over midnat 12.-13.
        val events = (9..16).map { FocusUsageEvent(instant(it, 8).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN) } +
            session(instant(10, 9), instant(10, 10)) +
            session(instant(12, 23, 40), instant(13, 0, 15))
        val week = focusData(events, instant(16, 12)).week
        assertEquals((10..16).map { LocalDate.of(2026, 11, it) }, week.map { it.date })
        assertEquals(listOf(60L, 0L, 20L, 15L, 0L, 0L, 0L), week.map { it.screenTimeMillis?.div(60_000L) })
    }

    @Test
    fun weekFollowsCalendarDaysOn23And25HourDays() = runTest {
        for ((month, dayOfMonth, hours) in listOf(Triple(3, 29, 23L), Triple(10, 25, 25L))) {
            val date = LocalDate.of(2026, month, dayOfMonth)
            val start = date.atStartOfDay(cphZone).toInstant()
            val next = date.plusDays(1).atStartOfDay(cphZone).toInstant()
            val marker = (-7L..2L).map {
                FocusUsageEvent(date.plusDays(it).atTime(12, 0).atZone(cphZone).toInstant().toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN)
            }
            // Skærmen tændt fra midnat til midnat på skiftedagen.
            val data = focusData(marker + session(start, next), date.plusDays(2).atTime(13, 0).atZone(cphZone).toInstant(), cphZone)
            assertEquals(hours * 3_600_000L, data.week.single { it.date == date }.screenTimeMillis)
            assertEquals(0L, data.week.single { it.date == date.plusDays(1) }.screenTimeMillis)
        }
    }

    @Test
    fun daysWithoutEventsAndTheFirstRetainedDayHaveNoData() = runTest {
        // Hændelserne begynder midt på den 12.: dagen er afskåret, og den løse PAUSED må ikke tælle fra midnat.
        val events = listOf(FocusUsageEvent(instant(12, 14).toEpochMilli(), UsageEvents.Event.ACTIVITY_PAUSED, "app.a")) +
            session(instant(13, 9), instant(13, 10)) +
            session(instant(15, 9), instant(15, 9, 30))
        val data = focusData(events, instant(16, 12))
        assertEquals(listOf(null, null, null, 60L, null, 30L, 0L), data.week.map { it.screenTimeMillis?.div(60_000L) })
        // 14. var telefonen slukket; den 15. er stadig hel, fordi der er ældre hændelser.
        assertEquals(30 * 60_000L, data.yesterdayScreenTimeMillis)
    }

    @Test
    fun weekAverageCountsOnlyCompletedDaysWithData() {
        fun week(vararg minutes: Long?) = minutes.mapIndexed { i, m -> FocusDay(LocalDate.of(2026, 11, 10 + i), m?.times(60_000L)) }
        assertEquals(40 * 60_000L, weekAverageMillis(week(null, 60L, null, 0L, null, 60L, 500L)))
        assertEquals(null, weekAverageMillis(week(null, null, null, null, null, null, 500L)))
        assertEquals(null, weekAverageMillis(emptyList()))
    }

    @Test
    fun todayBarEqualsScreenTimeAndDarkIoIsNotCounted() = runTest {
        val events = (9..16).map { FocusUsageEvent(instant(it, 8).toEpochMilli(), UsageEvents.Event.KEYGUARD_HIDDEN) } +
            session(instant(15, 9), instant(15, 9, 10)) +
            session(instant(15, 10), instant(15, 11), "app.darkio") +
            session(instant(16, 9), instant(16, 9, 20)) +
            session(instant(16, 10), instant(16, 11), "app.darkio")
        val data = focusData(events, instant(16, 12))
        assertEquals(20 * 60_000L, data.screenTimeMillis)
        assertEquals(data.screenTimeMillis, data.week.last().screenTimeMillis)
        assertEquals(10 * 60_000L, data.week[5].screenTimeMillis)
        assertEquals(10 * 60_000L, data.yesterdayScreenTimeMillis)
    }

    @Test
    fun failureMidwayThroughThePastDaysIsNotCached() = runTest {
        val cache = FocusUsageMemoryCache()
        val events = (9..16).flatMap { session(instant(it, 9), instant(it, 9, 30)) }
        var queries = 0
        val source: suspend (Long, Long) -> List<FocusUsageEvent> = { from, to ->
            if (++queries == 4) throw IllegalStateException("query failed")
            events.filter { it.timestampMillis >= from && it.timestampMillis < to }
        }
        suspend fun load() = loadFocusCardState({ true }) { queryFocusDataWithSource(instant(16, 12), zone, "app.darkio", cache = cache, queryEvents = source) }
        assertEquals(CardState.Error, load())
        val data = (load() as CardState.Content).value
        assertEquals(List(7) { 30 * 60_000L }, data.week.map { it.screenTimeMillis })
    }

    @Test
    fun timeWhileTheDeviceIsOffIsNotScreenTime() = runTest {
        val events = listOf(
            FocusUsageEvent(instant(16, 8).toEpochMilli(), UsageEvents.Event.ACTIVITY_RESUMED, "app.a"),
            FocusUsageEvent(instant(16, 8, 10).toEpochMilli(), UsageEvents.Event.DEVICE_SHUTDOWN, "android"),
            FocusUsageEvent(instant(16, 11).toEpochMilli(), UsageEvents.Event.DEVICE_STARTUP, "android"),
        ) + session(instant(16, 11, 5), instant(16, 11, 10))
        assertEquals(15 * 60_000L, focusData(events, instant(16, 12)).screenTimeMillis)
    }

    @Test
    fun appsUnderOneMinuteAreNotInTopApps() = runTest {
        val events = session(instant(16, 8), instant(16, 8, 1), "app.b") + session(instant(16, 9), instant(16, 9, 0, 59), "app.c")
        assertEquals(listOf("app.b"), focusData(events, instant(16, 12)).topApps.map { it.packageName })
    }

    @Test
    fun daysWithoutAnyEventsAreNotCached() = runTest {
        // Ryger adgangen midt i en hentning, svarer Android tomt; det må ikke blive hængende resten af dagen.
        val cache = FocusUsageMemoryCache()
        var events = emptyList<FocusUsageEvent>()
        suspend fun week() = queryFocusDataWithSource(instant(16, 12), zone, "app.darkio", cache = cache, queryEvents = { from, to ->
            events.filter { it.timestampMillis >= from && it.timestampMillis < to }
        }).week.dropLast(1).map { it.screenTimeMillis }
        assertEquals(List(6) { null }, week())
        events = (9..15).flatMap { session(instant(it, 9), instant(it, 9, 30)) }
        assertEquals(List(6) { 30 * 60_000L }, week())
    }
}
