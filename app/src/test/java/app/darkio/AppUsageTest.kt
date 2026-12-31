package app.darkio

import app.darkio.data.AppEntry
import app.darkio.data.DailyUsage
import app.darkio.data.UsageSpan
import app.darkio.data.usageByPackage
import app.darkio.data.usageOrder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AppUsageTest {
    private val zone = ZoneId.of("Europe/Copenhagen")
    private fun at(local: String): ZonedDateTime = LocalDateTime.parse(local).atZone(zone)
    private fun span(pkg: String, start: String, end: String, millis: Long) =
        UsageSpan(pkg, at(start).toInstant().toEpochMilli(), at(end).toInstant().toEpochMilli(), millis)

    private fun usage(
        weekly: List<UsageSpan> = emptyList(),
        daily: List<UsageSpan> = emptyList(),
        now: String = "2026-12-30T12:00",
        days: Int = 30,
    ) = usageByPackage(weekly, daily, at(now), days, "app.darkio")

    @Test
    fun sameAnswerJustAfterAndJustBeforeMidnightAlsoWhenAnAppWasJustUsed() {
        val daily = listOf(span("a", "2026-12-29T00:00", "2026-12-30T00:00", 10))
        val today = span("b", "2026-12-30T00:00", "2026-12-30T23:58", 99)
        assertEquals(mapOf("a" to 10L), usage(daily = daily, now = "2026-12-30T00:01"))
        assertEquals(mapOf("a" to 10L), usage(daily = daily + today, now = "2026-12-30T23:59"))
    }

    @Test
    fun darkIOsOwnTimeAsLauncherIsLeftOut() {
        val weekly = listOf(span("app.darkio", "2026-12-14T03:00", "2026-12-21T03:00", 900))
        val daily = listOf(span("app.darkio", "2026-12-28T03:00", "2026-12-29T03:00", 900), span("a", "2026-12-28T03:00", "2026-12-29T03:00", 1))
        assertEquals(mapOf("a" to 1L), usage(weekly, daily))
    }

    @Test
    fun periodIsWholeLocalDaysAcrossSpringForwardAndFallBack() {
        // (nu, første dag i perioden) for 30 dage hen over skiftet til sommertid og tilbage.
        for ((now, first) in listOf("2027-03-29" to "2027-02-27", "2026-10-26" to "2026-09-26")) {
            val inside = span("inside", "${first}T00:00", "${first}T23:00", 1)
            val before = span("before", "${at("${first}T00:00").minusMinutes(30).toLocalDateTime()}", "${first}T22:00", 2)
            val lastNight = span("lastNight", "${at("${now}T00:00").minusHours(2).toLocalDateTime()}", "${now}T00:00", 3)
            val today = span("today", "${at("${now}T00:00").minusHours(1).toLocalDateTime()}", "${now}T00:30", 4)
            for (time in listOf("00:01", "23:59")) {
                assertEquals(mapOf("inside" to 1L, "lastNight" to 3L), usage(daily = listOf(before, inside, lastNight, today), now = "${now}T$time"))
            }
        }
    }

    @Test
    fun weeklySpansAndDailySpansAfterThemCountNoTimeTwice() {
        val weekly = listOf(span("a", "2026-12-14T03:00", "2026-12-21T03:00", 700))
        val daily = listOf(
            span("a", "2026-12-20T03:00", "2026-12-21T03:00", 100),
            span("a", "2026-12-21T03:00", "2026-12-22T03:00", 5),
            span("b", "2026-12-28T03:00", "2026-12-29T03:00", 7),
        )
        assertEquals(mapOf("a" to 705L, "b" to 7L), usage(weekly, daily))
    }

    @Test
    fun weekStartingBeforeThePeriodIsNotUsed() {
        val weekly = listOf(span("a", "2026-11-28T00:00", "2026-12-05T00:00", 700))
        val daily = listOf(span("a", "2026-12-01T00:00", "2026-12-02T00:00", 5))
        assertEquals(mapOf("a" to 5L), usage(weekly, daily))
    }

    @Test
    fun runningSpanIsLeftOutEvenWhenAnAppsOwnRowEndedBeforeToday() {
        // I den igangværende spand slutter hver apps række ved appens sidste brug, ikke ved spandens slut.
        val running = listOf(
            span("a", "2026-12-28T03:00", "2026-12-29T10:00", 50),
            span("launcher", "2026-12-28T03:00", "2026-12-30T11:59", 1),
        )
        val daily = listOf(span("a", "2026-12-27T03:00", "2026-12-28T03:00", 5))
        assertEquals(mapOf("a" to 5L), usage(weekly = running, daily = daily))
        assertEquals(emptyMap<String, Long>(), usage(daily = running))
    }

    @Test
    fun spanAcrossMidnightBeforeTodayCounts() {
        val daily = listOf(span("a", "2026-12-28T15:00", "2026-12-29T15:00", 8))
        assertEquals(mapOf("a" to 8L), usage(daily = daily))
    }

    @Test
    fun holeInDataIsSimplyMissingAndEmptyGivesEmpty() {
        val weekly = listOf(
            span("a", "2026-12-02T03:00", "2026-12-09T03:00", 10),
            span("a", "2026-12-16T03:00", "2026-12-23T03:00", 20),
        )
        val daily = listOf(span("a", "2026-12-26T03:00", "2026-12-27T03:00", 1))
        assertEquals(mapOf("a" to 31L), usage(weekly, daily))
        assertEquals(emptyMap<String, Long>(), usage())
    }

    @Test
    fun periodLengthIsAParameter() {
        val daily = listOf(
            span("old", "2026-12-20T00:00", "2026-12-21T00:00", 1),
            span("new", "2026-12-23T00:00", "2026-12-24T00:00", 2),
        )
        assertEquals(mapOf("new" to 2L), usage(daily = daily, days = 7))
        assertEquals(mapOf("old" to 1L, "new" to 2L), usage(daily = daily, days = 30))
    }

    private fun app(pkg: String, label: String, activity: String = "Main") = AppEntry("$pkg/$activity#0", label)

    @Test
    fun leastUsedComesFirstAndEqualOrNoUsageIsAlphabetical() {
        val apps = listOf(app("m", "Ål"), app("h", "Alfa"), app("z", "Zulu"), app("e2", "Delta"), app("e1", "Charlie"), app("n", "Bravo"))
        val sorted = apps.sortedWith(usageOrder(mapOf("h" to 100L, "m" to 50L, "e1" to 10L, "e2" to 10L)))
        assertEquals(listOf("Bravo", "Zulu", "Charlie", "Delta", "Ål", "Alfa"), sorted.map { it.label })
    }

    @Test
    fun allIconsOfAPackageShareItsUsage() {
        val apps = listOf(app("a", "Beta", "Two"), app("b", "Gamma"), app("a", "Alfa", "One"))
        assertEquals(listOf("Gamma", "Alfa", "Beta"), apps.sortedWith(usageOrder(mapOf("a" to 1L))).map { it.label })
    }

    private var access = true
    private var queries = 0
    private var result: () -> Map<String, Long> = { mapOf("a" to 1L) }
    private val daily = DailyUsage(hasAccess = { access }, query = { _, _ -> queries++; result() })

    private fun load(now: String) = runBlocking { daily.load(at(now), 30) }

    @Test
    fun queriesAtMostOncePerDay() {
        assertEquals(mapOf("a" to 1L), load("2026-12-30T00:01"))
        result = { mapOf("a" to 2L) }
        assertEquals(mapOf("a" to 1L), load("2026-12-30T23:59"))
        assertEquals(1, queries)
        assertEquals(mapOf("a" to 2L), load("2026-12-31T00:01"))
        assertEquals(2, queries)
    }

    @Test
    fun withoutAccessNothingIsQueriedAndNewAccessTakesEffectNextTime() {
        access = false
        assertEquals(emptyMap<String, Long>(), load("2026-12-30T10:00"))
        assertEquals(0, queries)
        access = true
        assertEquals(mapOf("a" to 1L), load("2026-12-30T10:01"))
        access = false
        assertEquals(emptyMap<String, Long>(), load("2026-12-30T10:02"))
        access = true
        assertEquals(mapOf("a" to 1L), load("2026-12-30T10:03"))
        assertEquals(2, queries)
    }

    @Test
    fun failedOrEmptyQueryGivesNoUsageAndIsTriedAgain() {
        result = { throw SecurityException() }
        assertEquals(emptyMap<String, Long>(), load("2026-12-30T10:00"))
        result = { emptyMap() }
        assertEquals(emptyMap<String, Long>(), load("2026-12-30T10:01"))
        result = { mapOf("a" to 1L) }
        assertEquals(mapOf("a" to 1L), load("2026-12-30T10:02"))
        assertEquals(3, queries)
    }
}
