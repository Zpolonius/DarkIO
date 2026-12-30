package app.darkio

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppEntry
import app.darkio.data.AppLists
import app.darkio.data.DailyUsage
import app.darkio.home.HomeScreen
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class UsageSortUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun app(label: String, category: String = "social") = AppEntry("pkg.$label/Main#0", label, category = category)

    private val apps = listOf("Alfa", "Bravo", "Charlie", "Delta").map { app(it) } + app("Echo", "andet")
    private val usage = mapOf("pkg.Alfa" to 100L, "pkg.Charlie" to 10L, "pkg.Echo" to 1000L)
    private val alphabetical = listOf("Alfa", "Bravo", "Charlie", "Delta")
    private val byUsage = listOf("Bravo", "Delta", "Charlie", "Alfa")

    @Volatile
    private var loaded = false

    private fun show(apps: List<AppEntry> = this.apps, dailyUsage: DailyUsage = fake(usage)) = rule.setContent { Home(apps, dailyUsage) }

    @Composable
    private fun Home(apps: List<AppEntry>, dailyUsage: DailyUsage) {
        HomeScreen(apps = AppLists(apps, emptyList()), hintSeen = true, onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {}, dailyUsage = dailyUsage)
    }

    private fun fake(usage: Map<String, Long>) = DailyUsage({ true }, { _, _ -> usage.also { loaded = true } })

    private fun awaitUsage() {
        rule.waitUntil(5000) { loaded }
        rule.waitForIdle()
    }

    private fun openDrawer() = rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }

    private fun closeDrawer() {
        rule.onNodeWithTag("drawerGrip").performTouchInput { swipe(center, center + Offset(0f, 300f)) }
        rule.onNodeWithTag("drawerGrid").assertDoesNotExist()
    }

    private fun select(category: Int) = rule.onNodeWithContentDescription(context.getString(category)).performClick()

    /** Synlige apps under [tag] i læseretning. */
    private fun order(tag: String = "drawerGrid"): List<String> =
        rule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(tag))).fetchSemanticsNodes()
            .filter { it.boundsInRoot.width > 0f && it.boundsInRoot.height > 0f }
            .sortedWith(compareBy({ it.boundsInRoot.top.toInt() }, { it.boundsInRoot.left.toInt() }))
            .map { it.config.getOrNull(SemanticsProperties.Text)!!.first().text }

    @Test
    fun categoryShowsMostUsedLastWhileAllStaysAlphabetical() {
        show()
        awaitUsage()
        openDrawer()
        assertEquals(alphabetical + "Echo", order())
        select(R.string.category_social)
        assertEquals(byUsage, order())
        select(R.string.category_all)
        assertEquals(alphabetical + "Echo", order())
    }

    @Test
    fun searchResultsIgnoreUsage() {
        val search = listOf(app("Kort A"), app("Kort B"))
        show(search, fake(mapOf("pkg.Kort A" to 100L)))
        awaitUsage()
        openDrawer()
        select(R.string.category_social)
        assertEquals(listOf("Kort B", "Kort A"), order())
        rule.onAllNodesWithTag("searchField").onLast().performTextInput("kort")
        val a = rule.onNodeWithText("Kort A").fetchSemanticsNode().boundsInRoot.top
        val b = rule.onNodeWithText("Kort B").fetchSemanticsNode().boundsInRoot.top
        // Første træf står nederst ved søgefeltet.
        assert(a > b) { "søgeresultaterne følger ikke den alfabetiske rækkefølge" }
    }

    @Test
    fun withoutAccessCategoryIsAlphabeticalAndNothingIsQueried() {
        var queried = false
        var checked = false
        show(dailyUsage = DailyUsage({ checked = true; false }, { _, _ -> queried = true; usage }))
        rule.waitUntil(5000) { checked }
        openDrawer()
        select(R.string.category_social)
        assertEquals(alphabetical, order())
        assertEquals(false, queried)
    }

    @Test
    fun orderIsKeptWhileTheDrawerIsOpenAndAppliedNextTime() {
        val release = CountDownLatch(1)
        show(dailyUsage = DailyUsage({ true }, { _, _ -> release.await(10, TimeUnit.SECONDS); usage.also { loaded = true } }))
        openDrawer()
        select(R.string.category_social)
        assertEquals(alphabetical, order())

        release.countDown()
        awaitUsage()
        // Svaret lander på main-tråden efter opslaget; giv det tid, før der kigges.
        Thread.sleep(500)
        rule.waitForIdle()
        assertEquals(alphabetical, order())
        select(R.string.category_all)
        select(R.string.category_social)
        assertEquals("også efter skift af kategori", alphabetical, order())

        closeDrawer()
        openDrawer()
        select(R.string.category_social)
        assertEquals(byUsage, order())
    }

    /** Android kan lukke DarkIO, mens en app startet fra skuffen er fremme. */
    @Test
    fun drawerRestoredOpenGetsTheUsageOrderBack() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent { Home(apps, fake(usage)) }
        awaitUsage()
        openDrawer()
        select(R.string.category_social)
        assertEquals(byUsage, order())

        restoration.emulateSavedInstanceStateRestore()
        rule.waitUntil(5000) { order() == byUsage }
    }

    @Test
    fun clearedSearchShowsAllFromTheTop() {
        // Som MainActivity: ellers panorerer systemet vinduet, når tastaturet når at åbne, og toppen af listen ryger ud af skærmen.
        rule.runOnUiThread { rule.activity.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING) }
        show((1..60).map { app("App %02d".format(it)) })
        awaitUsage()
        openDrawer()
        rule.onNodeWithTag("drawerGrid").performScrollToIndex(59)
        rule.onNodeWithText("App 01").assertIsNotDisplayed()
        rule.onAllNodesWithTag("searchField").onLast().performTextReplacement("App 3")
        rule.onAllNodesWithTag("searchField").onLast().performTextReplacement("")
        rule.onNodeWithText("App 01").assertIsDisplayed()
    }

    @Test
    fun largeCategoryOpensAtTheBottomAlsoAfterSwitchingCategory() {
        val many = (1..60).map { app("App %02d".format(it)) }
        show(many, fake(mapOf("pkg.App 01" to 100L)))
        awaitUsage()
        openDrawer()
        rule.onNodeWithText("App 02").assertIsDisplayed()
        select(R.string.category_social)
        rule.onNodeWithText("App 01").assertIsDisplayed()
        rule.onNodeWithText("App 02").assertIsNotDisplayed()
        select(R.string.category_all)
        rule.onNodeWithText("App 01").assertIsDisplayed()
        select(R.string.category_social)
        rule.onNodeWithText("App 01").assertIsDisplayed()
        rule.onNodeWithText("App 02").assertIsNotDisplayed()
    }
}
