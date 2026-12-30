package app.darkio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppEntry
import app.darkio.data.AppLists
import app.darkio.home.HomeScreen
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SearchUiTest {
    @get:Rule val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val placeholder = context.getString(R.string.search_placeholder)
    private val homePlaceholder = context.getString(R.string.home_search_placeholder)
    private val noResults = context.getString(R.string.search_no_results)
    private val apps = (1..20).map { AppEntry("id$it", "App %03d".format(it)) }
    private var launched: AppEntry? = null

    private var hostView: android.view.View? = null

    /** Hjemmets livscyklus og ur, så testen kan gå væk fra DarkIO og komme tilbage. */
    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
    private val owner = Owner()
    private var elapsed = 1_000L

    private fun awayFor(millis: Long) {
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        elapsed += millis
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.waitForIdle()
    }

    private fun showWithOwner() {
        rule.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.setContent { CompositionLocalProvider(LocalLifecycleOwner provides owner) { Home() } }
    }

    private fun show(now: ZonedDateTime = ZonedDateTime.now()) = rule.setContent { Home(now) }

    @Composable
    private fun Home(now: ZonedDateTime = ZonedDateTime.now()) {
        hostView = androidx.compose.ui.platform.LocalView.current
        HomeScreen(apps = AppLists(apps, emptyList()), hintSeen = true, onHintSeen = {}, onLaunch = { launched = it }, onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {}, nowProvider = { now }, elapsedRealtime = { elapsed })
    }

    private fun imeVisible() = androidx.core.view.ViewCompat.getRootWindowInsets(hostView!!)
        ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true

    /** Skjuler tastaturet og venter, til det er væk, så F15 kan tjekkes uden tastatur. */
    private fun hideKeyboard() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            androidx.core.view.ViewCompat.getWindowInsetsController(hostView!!)?.hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        }
        rule.waitUntil(10_000) { !imeVisible() }
        rule.waitForIdle()
    }

    /**
     * F15: alt trykbart ligger under midten. Eneste undtagelse (kravspec F15): trykbare flader inde i hjemmets kort ("homeCards").
     * Kaldes uden tastatur; med tastatur må resultaterne vokse op over midten.
     */
    private fun assertClickablesBelowMiddle() {
        assertTrue("tastaturet skal være skjult", !imeVisible())
        val middle = rule.onRoot().fetchSemanticsNode().boundsInRoot.center.y
        val cards = rule.onAllNodesWithTag("homeCards").fetchSemanticsNodes().map { it.boundsInRoot }
        val clickables = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
        assertTrue(clickables.isNotEmpty())
        // Kanterne tæller med: Rect.contains udelader højre og nederste kant, så en flade helt i bunden ville tælle som udenfor.
        fun Rect.encloses(o: Rect) = o.left >= left && o.top >= top && o.right <= right && o.bottom <= bottom
        clickables.filter { c -> cards.none { it.encloses(c.boundsInRoot) } }
            .forEach { assertTrue("trykbar over midten: ${it.boundsInRoot}", it.boundsInRoot.top >= middle) }
    }

    @Test
    fun searchFieldIsDisplayedWithPromptAndPlaceholder() {
        show()
        rule.onNodeWithText(">").assertIsDisplayed()
        rule.onNodeWithText(homePlaceholder).assertIsDisplayed()
        assertClickablesBelowMiddle()
    }

    @Test
    fun searchResultsGrowUpwardsAndClickablesBelowMiddle() {
        show()
        rule.onNodeWithTag("searchField").performTextInput("App 00")
        rule.onNodeWithText("App 001").assertIsDisplayed()
        rule.onNodeWithText("App 002").assertIsDisplayed()
        hideKeyboard()
        val fieldTop = rule.onNodeWithTag("searchField").fetchSemanticsNode().boundsInRoot.top
        val top1 = rule.onNodeWithText("App 001").fetchSemanticsNode().boundsInRoot.top
        val top2 = rule.onNodeWithText("App 002").fetchSemanticsNode().boundsInRoot.top
        assertTrue("bedste hit tættest på feltet", top1 > top2 && top1 < fieldTop)
        assertClickablesBelowMiddle()
    }

    @Test
    fun balancePageClickablesBelowMiddle() {
        show()
        rule.onNodeWithTag("pageDot4").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focusCard").assertIsDisplayed()
        assertClickablesBelowMiddle()
    }

    @Test
    fun workPageClickablesBelowMiddle() {
        show(ZonedDateTime.of(2026, 11, 18, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen")))
        rule.onNodeWithTag("pageDot5").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("fyraftenButton").assertIsDisplayed()
        assertClickablesBelowMiddle()
    }

    @Test
    fun enterActionOpensFirstHit() {
        show()
        rule.onNodeWithTag("searchField").performTextInput("App 00")
        rule.onNodeWithTag("searchField").performImeAction()
        assertEquals("App 001", launched?.label)
    }

    @Test
    fun searchIsKeptUnder30SecondsAwayAndClearedAfter() {
        showWithOwner()
        rule.onNodeWithTag("searchField").performTextInput("App 00")
        awayFor(29_900)
        rule.onNodeWithTag("searchField").assertTextEquals("App 00")
        rule.onNodeWithTag("searchResults").assertIsDisplayed()

        awayFor(30_000)
        rule.onNodeWithTag("searchField").assertTextEquals("").assertIsNotFocused()
        rule.onNodeWithTag("searchResults").assertDoesNotExist()
        rule.onNodeWithTag("page0").assertIsDisplayed()
        rule.waitUntil(10_000) { !imeVisible() }
    }

    @Test
    fun drawerSearchIsClearedButDrawerStaysOpen() {
        showWithOwner()
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        val field = { rule.onAllNodesWithTag("searchField").let { it[it.fetchSemanticsNodes().size - 1] } }
        field().performTextInput("015")
        awayFor(29_900)
        field().assertTextEquals("015")

        awayFor(30_000)
        field().assertTextEquals("").assertIsNotFocused()
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
    }

    @Test
    fun noHitsShowsEmptyState() {
        show()
        rule.onNodeWithTag("searchField").performTextInput("xyznonexistent")
        rule.onNodeWithText(noResults).assertIsDisplayed()
        hideKeyboard()
        assertClickablesBelowMiddle()
    }

    @Test
    fun searchWorksInDrawer() {
        show()
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
        val drawerSearch = rule.onAllNodesWithTag("searchField")
        drawerSearch[drawerSearch.fetchSemanticsNodes().size - 1].performTextInput("015")
        rule.onNode(hasClickAction() and hasText("App 015")).assertIsDisplayed().performClick()
        assertEquals("App 015", launched?.label)
    }
}
