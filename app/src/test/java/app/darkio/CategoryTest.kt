package app.darkio

import app.darkio.data.AppCategory
import app.darkio.data.AppEntry
import app.darkio.data.Category
import app.darkio.data.DEFAULT_CATEGORIES
import app.darkio.data.appId
import app.darkio.data.buildAppLists
import app.darkio.data.categoryNameError
import app.darkio.data.movedCategories
import app.darkio.data.withCustomCategories
import app.darkio.data.AppChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryTest {
    private val game = AppEntry(appId("g", "G", 0), "Game", category = AppCategory.GAME.slug)
    private val own = Category("0b9c", "Musik", 6)

    private fun categoriesOf(custom: String?, categories: List<Category>) =
        withCustomCategories(listOf(game), custom?.let { mapOf(game.id to it) }.orEmpty(), categories).single().category

    @Test
    fun defaultsAreTheSixEditableCategoriesInTodaysOrderWithoutStoredNames() {
        assertEquals(listOf("social", "spil", "foto", "arbejde", "værktøj", "andet"), DEFAULT_CATEGORIES.map { it.id })
        assertEquals((0..5).toList(), DEFAULT_CATEGORIES.map { it.position })
        assertEquals(List(6) { null }, DEFAULT_CATEGORIES.map { it.name })
    }

    @Test
    fun ownCategoryIsUsedAndRenamingMovesNothing() {
        assertEquals("0b9c", categoriesOf("0b9c", DEFAULT_CATEGORIES + own))
        assertEquals("0b9c", categoriesOf("0b9c", DEFAULT_CATEGORIES + own.copy(name = "Lyd")))
        assertEquals("spil", categoriesOf(null, DEFAULT_CATEGORIES.map { it.copy(name = "Nyt ${it.id}") }))
    }

    @Test
    fun deletedChoiceFallsBackToAutomaticAndThenToOther() {
        assertEquals("spil", categoriesOf("0b9c", DEFAULT_CATEGORIES))
        assertEquals("andet", categoriesOf("0b9c", DEFAULT_CATEGORIES.filter { it.id != "spil" }))
        assertEquals("andet", categoriesOf(null, DEFAULT_CATEGORIES.filter { it.id != "spil" }))
        assertEquals("social", categoriesOf("social", DEFAULT_CATEGORIES.filter { it.id != "spil" }))
    }

    @Test
    fun appListsCarryTheUsersCategoriesAndApplyThemToHiddenAppsToo() {
        val categories = listOf(own, DEFAULT_CATEGORIES.last())
        val hidden = AppChoice("g", "G", 0, hidden = true, customCategory = "0b9c")
        val lists = buildAppLists(listOf(game), listOf(hidden), emptyList(), categories = categories)
        assertEquals(categories, lists.categories)
        assertEquals(listOf("0b9c"), lists.hidden.map { it.category })
    }

    @Test
    fun nameMustBeFilledShortAndUnused() {
        val taken = listOf("Alle", "Spil", "Musik")
        assertNull(categoryNameError("Lyd", taken))
        assertNull(categoryNameError("  ${"a".repeat(20)}  ", taken))
        assertEquals(R.string.category_error_empty, categoryNameError("   ", taken))
        assertEquals(R.string.category_error_long, categoryNameError("a".repeat(21), taken))
        listOf("Spil", " spil ", "ALLE", "musik").forEach { assertEquals(it, R.string.category_error_taken, categoryNameError(it, taken)) }
    }

    @Test
    fun movingSwapsWithTheNeighbourAndRenumbers() {
        val start = DEFAULT_CATEGORIES.take(3)
        fun ids(id: String, up: Boolean) = movedCategories(start, id, up).map { it.id to it.position }
        assertEquals(listOf("spil" to 0, "social" to 1, "foto" to 2), ids("spil", true))
        assertEquals(listOf("social" to 0, "foto" to 1, "spil" to 2), ids("spil", false))
        val unchanged = listOf("social" to 0, "spil" to 1, "foto" to 2)
        assertEquals(unchanged, ids("social", true))
        assertEquals(unchanged, ids("foto", false))
        assertEquals(unchanged, ids("findes-ikke", true))
    }
}
