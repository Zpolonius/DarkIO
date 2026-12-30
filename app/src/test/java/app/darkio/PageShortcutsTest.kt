package app.darkio

import app.darkio.data.AppEntry
import app.darkio.data.PageShortcut
import app.darkio.data.WORK_PAGE
import app.darkio.data.WORK_SHORTCUTS_PAGE
import app.darkio.data.appId
import app.darkio.data.buildAppLists
import app.darkio.data.dockSlots
import app.darkio.data.shortcutSlotsOnPage
import org.junit.Assert.assertEquals
import org.junit.Test

class PageShortcutsTest {
    private val a = AppEntry(appId("a", "A", 0), "Alfa")
    private val b = AppEntry(appId("b", "B", 0), "Bravo")
    private val rows = listOf(
        PageShortcut(1, "a", "A", 0, 2),
        PageShortcut(1, "b", "B", 0, 0),
        PageShortcut(0, "a", "A", 0, 3),
    )

    @Test
    fun eachPageOnlySeesItsOwnShortcuts() {
        assertEquals(mapOf(a.id to 3), shortcutSlotsOnPage(rows, 0))
        assertEquals(mapOf(a.id to 2, b.id to 0), shortcutSlotsOnPage(rows, 1))
        assertEquals(emptyMap<String, Int>(), shortcutSlotsOnPage(rows, 2))
    }

    @Test
    fun balancePageComesLastWithAnEmptyRowAndStoredRowsStayPut() {
        val stored = listOf(0 to 0, 1 to 1, 3 to 2, WORK_SHORTCUTS_PAGE to 3).map { (page, slot) -> PageShortcut(page, "a", "A", 0, slot) }
        val lists = buildAppLists(listOf(a), emptyList(), stored)
        assertEquals(mapOf(a.id to 0), lists.shortcutSlots[0])
        assertEquals(mapOf(a.id to 1), lists.shortcutSlots[1])
        assertEquals(mapOf(a.id to 2), lists.shortcutSlots[3])
        assertEquals(mapOf(a.id to 3), lists.shortcutSlots[WORK_SHORTCUTS_PAGE])
        assertEquals(emptyMap<String, Int>(), lists.shortcutSlots[4])
    }

    @Test
    fun workPageHasItsOwnRowAndStoredRowsStayPut() {
        val stored = listOf(0, 1, 2, 3, 4, WORK_SHORTCUTS_PAGE).mapIndexed { i, page -> PageShortcut(page, "a", "A", 0, i % 4) }
        val before = buildAppLists(listOf(a, b), emptyList(), stored).shortcutSlots
        assertEquals(emptyMap<String, Int>(), before[WORK_PAGE])
        val after = buildAppLists(listOf(a, b), emptyList(), stored + PageShortcut(WORK_PAGE, "b", "B", 0, 2)).shortcutSlots
        assertEquals(mapOf(b.id to 2), after[WORK_PAGE])
        assertEquals(before - WORK_PAGE, after - WORK_PAGE)
        assertEquals(mapOf(a.id to 1), after[WORK_SHORTCUTS_PAGE])
    }

    @Test
    fun hiddenOrUninstalledShortcutIsNotShown() {
        val slots = shortcutSlotsOnPage(rows, 1)
        assertEquals(listOf(b, null, a, null), dockSlots(listOf(a, b), slots))
        assertEquals(listOf(b, null, null, null), dockSlots(listOf(b), slots))
        assertEquals(listOf(null, null, a, null), dockSlots(listOf(a), slots))
    }
}
