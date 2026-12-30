package app.darkio

import app.darkio.data.AppCategory
import app.darkio.data.AppEntry
import app.darkio.data.withCustomCategories
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomCategoryTest {
    private val a = AppEntry("a/A#0", "A", category = AppCategory.GAME.slug)
    private val b = AppEntry("b/B#0", "B", category = AppCategory.OTHER.slug)

    @Test
    fun slugMapsToSixSelectableCategories() {
        AppCategory.entries.filter { it != AppCategory.ALL }.forEach {
            assertEquals(it.slug, withCustomCategories(listOf(a), mapOf(a.id to it.slug)).single().category)
        }
    }

    @Test
    fun unknownAndAllKeepTheAutomaticCategory() {
        listOf("", "ukendt", "ALL", "alle", "Arbejde ").forEach {
            assertEquals(it, "spil", withCustomCategories(listOf(a), mapOf(a.id to it)).single().category)
        }
    }

    @Test
    fun customCategoryOverridesAutoAndOthersKeepAuto() {
        val result = withCustomCategories(listOf(a, b), mapOf(b.id to "arbejde"))
        assertEquals(listOf("spil", "arbejde"), result.map { it.category })
    }

    @Test
    fun invalidCustomCategoryKeepsAutoCategory() {
        val result = withCustomCategories(listOf(a, b), mapOf(a.id to "findes-ikke", b.id to "alle"))
        assertEquals(listOf("spil", "andet"), result.map { it.category })
    }
}
