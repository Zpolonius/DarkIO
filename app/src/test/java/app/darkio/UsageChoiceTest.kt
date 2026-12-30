package app.darkio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.darkio.data.AccentChoice
import app.darkio.data.AppEntry
import app.darkio.data.DEFAULT_CATEGORIES
import app.darkio.data.DailyUsage
import app.darkio.data.MOST_USED_ID
import app.darkio.data.Settings
import app.darkio.data.categoriesByUsage
import app.darkio.data.mostUsedApps
import app.darkio.data.resetPreferences
import app.darkio.data.settings
import app.darkio.data.updateSettings
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Valgene for "mest brugte" i skuffen (F8, F13): lagring, periode, rækkefølge og den virtuelle kategori. */
class UsageChoiceTest {
    private val store = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    private fun saved() = runBlocking { store.settings().first() }

    @Test
    fun dataFromBeforeTheChoicesGivesTheDefaultsAndKeepsTheRest() = runBlocking {
        store.edit { it[stringPreferencesKey("accent")] = "Coral" }
        val s = saved()
        assertEquals(AccentChoice.Coral, s.accent)
        assertTrue(s.sortByUsage)
        assertEquals(30, s.usagePeriodDays)
        assertFalse(s.categoriesByUsage)
        assertFalse(s.showMostUsed)
    }

    @Test
    fun choicesRoundTripAndResetGivesTheDefaults() = runBlocking {
        val chosen = Settings(sortByUsage = false, usagePeriodDays = 7, categoriesByUsage = true, showMostUsed = true)
        store.updateSettings { chosen }
        assertEquals(chosen, saved())
        store.resetPreferences()
        assertEquals(Settings(), saved())
    }

    @Test
    fun onlyTheChoicesAreStored() = runBlocking {
        store.updateSettings { it.copy(sortByUsage = false, usagePeriodDays = 7, categoriesByUsage = true, showMostUsed = true) }
        val expected = setOf("sort_by_usage", "usage_period_days", "categories_by_usage", "show_most_used")
        assertEquals(expected, store.data.value.asMap().keys.map { it.name }.toSet())
        assertEquals(false, store.data.value[booleanPreferencesKey("sort_by_usage")])
    }

    @Test
    fun unknownPeriodIsThirtyDays() = runBlocking {
        for (days in listOf(0, 14, 31, -7)) {
            store.edit { it[intPreferencesKey("usage_period_days")] = days }
            assertEquals(30, saved().usagePeriodDays)
        }
        store.edit { it[intPreferencesKey("usage_period_days")] = 7 }
        assertEquals(7, saved().usagePeriodDays)
    }

    @Test
    fun usageIsOnlyNeededWhenAChoiceUsesIt() {
        val none = Settings(sortByUsage = false)
        assertFalse(none.usesUsage)
        assertTrue(Settings().usesUsage)
        assertTrue(none.copy(categoriesByUsage = true).usesUsage)
        assertTrue(none.copy(showMostUsed = true).usesUsage)
    }

    private fun app(pkg: String, category: String, label: String = pkg, activity: String = "Main") = AppEntry("$pkg/$activity#0", label, category = category)

    @Test
    fun categoriesAreOrderedByTheSumOfTheirAppsAndTiesKeepOwnOrder() {
        val apps = listOf(app("a", "foto"), app("b", "foto"), app("c", "spil"), app("d", "andet"))
        val own = DEFAULT_CATEGORIES.map { it.id }
        val sorted = categoriesByUsage(DEFAULT_CATEGORIES, apps, mapOf("a" to 4L, "b" to 4L, "c" to 5L, "d" to 5L, "skjult" to 99L))
        // Foto 8, så spil og andet (5) i egen rækkefølge, så de ubrugte i egen rækkefølge.
        assertEquals(listOf("foto", "spil", "andet", "social", "arbejde", "værktøj"), sorted.map { it.id })
        assertEquals("de gemte pladser ændres ikke", DEFAULT_CATEGORIES.toSet(), sorted.toSet())
        assertEquals(own, categoriesByUsage(DEFAULT_CATEGORIES, apps, emptyMap()).map { it.id })
    }

    @Test
    fun twoIconsOfOnePackageCountOnceInACategory() {
        val apps = listOf(app("a", "foto", activity = "En"), app("a", "foto", activity = "To"), app("c", "spil"))
        assertEquals("spil", categoriesByUsage(DEFAULT_CATEGORIES, apps, mapOf("a" to 3L, "c" to 4L)).first().id)
    }

    @Test
    fun mostUsedHoldsTwelveUsedAppsWithTheMostUsedLast() {
        val apps = (1..15).map { app("p%02d".format(it), "andet") } + app("ubrugt", "andet") + app("nul", "andet")
        val usage = (1..15).associate { "p%02d".format(it) to it * 10L } + ("nul" to 0L) + ("skjult" to 999L)
        val expected = (4..15).map { "p%02d".format(it) }
        assertEquals(expected, mostUsedApps(apps, usage).map { it.label })
        assertEquals(emptyList<AppEntry>(), mostUsedApps(apps, emptyMap()))
    }

    @Test
    fun theVirtualCategoryIsNotAStoredCategory() {
        assertTrue(DEFAULT_CATEGORIES.none { it.id == MOST_USED_ID })
    }

    @Test
    fun aNewPeriodIsQueriedAtOnceAndTheSameOnlyOncePerDay() = runBlocking {
        val queried = mutableListOf<Int>()
        val daily = DailyUsage({ true }, { _, days -> queried += days; mapOf("a" to days.toLong()) })
        val now = ZonedDateTime.of(2026, 12, 30, 12, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        assertEquals(mapOf("a" to 30L), daily.load(now, 30))
        assertEquals(mapOf("a" to 30L), daily.load(now.plusHours(1), 30))
        assertEquals(mapOf("a" to 7L), daily.load(now.plusHours(2), 7))
        assertEquals(mapOf("a" to 30L), daily.load(now.plusHours(3), 30))
        assertEquals(listOf(30, 7, 30), queried)
    }
}
