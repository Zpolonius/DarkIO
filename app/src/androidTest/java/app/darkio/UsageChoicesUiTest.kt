package app.darkio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppEntry
import app.darkio.data.DEFAULT_CATEGORIES
import app.darkio.data.DailyUsage
import app.darkio.data.Settings
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Valgene for "mest brugte" (F8, F13): Indstillinger og skuffen sammen, med falske brugsdata. */
class UsageChoicesUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private fun text(res: Int, vararg args: Any) = context.getString(res, *args)

    private fun app(label: String, category: String = "social") = AppEntry("pkg.$label/Main#0", label, category = category)

    private var installed by mutableStateOf(listOf("Alfa", "Bravo", "Charlie", "Delta").map { app(it) } + app("Echo", "andet"))
    private var hidden = emptySet<String>()
    private var byPeriod = mapOf(
        30 to mapOf("pkg.Alfa" to 100L, "pkg.Charlie" to 10L, "pkg.Echo" to 1000L),
        7 to mapOf("pkg.Bravo" to 50L, "pkg.Delta" to 5L),
    )
    private var settings by mutableStateOf(Settings())
    private var access = true
    private var now = ZonedDateTime.now()
    private var queries = 0

    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
    }

    private val dailyUsage = DailyUsage({ access }, { _, days -> queries++; byPeriod.getValue(days) })

    @androidx.compose.runtime.Composable
    private fun Home() {
        CompositionLocalProvider(LocalLifecycleOwner provides owner) {
            HomeScreen(
                apps = splitApps(installed, hidden).copy(categories = DEFAULT_CATEGORIES),
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                settings = settings,
                onSettingsChange = { settings = it(settings) },
                nowProvider = { now },
                dailyUsage = dailyUsage,
            )
        }
    }

    private fun show() {
        rule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        rule.setContent { Home() }
        rule.waitForIdle()
    }

    /** Væk fra DarkIO og tilbage igen. */
    private fun resume() {
        rule.runOnUiThread {
            owner.registry.currentState = Lifecycle.State.CREATED
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        rule.waitForIdle()
    }

    private fun openDrawer() = rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }

    private fun closeDrawer() {
        rule.onNodeWithTag("drawerGrip").performTouchInput { swipe(center, center + Offset(0f, 300f)) }
        rule.onNodeWithTag("drawerGrid").assertDoesNotExist()
    }

    private fun openSettings() {
        rule.onNodeWithTag("homePager").performTouchInput { longClick(Offset(10.dp.toPx(), height / 2f)) }
        rule.onNodeWithText(text(R.string.settings_title)).assertIsDisplayed()
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
    }

    private fun tap(tag: String) = rule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun select(description: String) = rule.onNodeWithContentDescription(description).performClick()

    private fun social() = select(text(R.string.category_social))

    private fun mostUsed() = select(text(R.string.category_most_used))

    /** Synlige apps i gitteret i læseretning. */
    private fun order(): List<String> =
        rule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("drawerGrid"))).fetchSemanticsNodes()
            .sortedWith(compareBy({ it.boundsInRoot.top.toInt() }, { it.boundsInRoot.left.toInt() }))
            .map { it.config.getOrNull(SemanticsProperties.Text)!!.first().text }

    private fun left(res: Int) = rule.onNodeWithContentDescription(text(res)).fetchSemanticsNode().boundsInRoot.left

    private fun barOrder() = listOf(
        R.string.category_all, R.string.category_social, R.string.category_game, R.string.category_other,
    ).sortedBy { left(it) }

    private val alphabetical = listOf("Alfa", "Bravo", "Charlie", "Delta")

    @Test
    fun appSortCanBeSwitchedToAlphabeticalAndBack() {
        show()
        openDrawer()
        social()
        assertEquals(listOf("Bravo", "Delta", "Charlie", "Alfa"), order())
        closeDrawer()
        openSettings()
        tap("sortApps_alphabetical")
        rule.onNodeWithTag("sortApps_alphabetical").assertIsSelected().assertHeightIsAtLeast(DarkIOSize.TouchMin)
        back()
        openDrawer()
        social()
        assertEquals(alphabetical, order())
        closeDrawer()
        openSettings()
        tap("sortApps_usage")
        back()
        openDrawer()
        social()
        assertEquals(listOf("Bravo", "Delta", "Charlie", "Alfa"), order())
    }

    @Test
    fun aNewPeriodAppliesTheNextTimeTheDrawerOpens() {
        show()
        openSettings()
        tap("usagePeriod_7")
        back()
        openDrawer()
        social()
        assertEquals(listOf("Alfa", "Charlie", "Delta", "Bravo"), order())
    }

    @Test
    fun periodIsOnlyShownAndUsageOnlyQueriedWhenSomethingUsesIt() {
        settings = Settings(sortByUsage = false)
        show()
        openSettings()
        rule.onNodeWithTag("usagePeriod_7").assertDoesNotExist()
        assertEquals(0, queries)
        tap("toggle_mostUsed")
        rule.onNodeWithTag("usagePeriod_7").performScrollTo().assertIsDisplayed()
        rule.waitForIdle()
        rule.waitUntil(5_000) { queries == 1 }
    }

    @Test
    fun categoriesCanBeOrderedByUsageAndOwnOrderComesBack() {
        show()
        openDrawer()
        val own = barOrder()
        assertEquals(listOf(R.string.category_all, R.string.category_social, R.string.category_game, R.string.category_other), own)
        closeDrawer()
        openSettings()
        tap("categoryOrder_usage")
        back()
        openDrawer()
        assertEquals(listOf(R.string.category_all, R.string.category_other, R.string.category_social, R.string.category_game), barOrder())
        closeDrawer()
        openSettings()
        tap("categoryOrder_own")
        back()
        openDrawer()
        assertEquals(own, barOrder())
    }

    @Test
    fun mostUsedIsOffByDefaultAndComesRightAfterAll() {
        installed = (1..14).map { app("App %02d".format(it)) } + app("Skjult") + app("Ubrugt")
        hidden = setOf("pkg.Skjult/Main#0")
        byPeriod = mapOf(30 to (1..14).associate { "pkg.App %02d".format(it) to it * 10L } + ("pkg.Skjult" to 999L))
        show()
        openDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_most_used)).assertDoesNotExist()
        closeDrawer()
        openSettings()
        tap("toggle_mostUsed")
        back()
        openDrawer()
        assertEquals(true, left(R.string.category_all) < left(R.string.category_most_used))
        assertEquals(true, left(R.string.category_most_used) < left(R.string.category_social))
        rule.onNodeWithContentDescription(text(R.string.category_most_used))
            .assertHeightIsAtLeast(DarkIOSize.TouchTarget)
        mostUsed()
        rule.onNodeWithText(text(R.string.drawer_header, "mest brugte", 12)).assertIsDisplayed()
        assertEquals((3..14).map { "App %02d".format(it) }, order())
    }

    @Test
    fun mostUsedCannotBeChosenOrEditedAndItsNameIsTaken() {
        settings = Settings(showMostUsed = true)
        show()
        openDrawer()
        mostUsed()
        rule.onNodeWithText("Alfa").performTouchInput { longClick() }
        rule.onNodeWithTag("menuMoveCategory").performClick()
        rule.onNodeWithTag("menuCategory_social").assertExists()
        rule.onNodeWithTag("menuCategory_mest-brugte").assertDoesNotExist()
        back()
        closeDrawer()
        openSettings()
        tap("link_categories")
        rule.onNodeWithTag("categoryItem_mest-brugte").assertDoesNotExist()
        rule.onNodeWithTag("categoryRename_mest-brugte").assertDoesNotExist()
        tap("categoryAdd")
        rule.onNodeWithTag("categoryName").performTextReplacement("mest brugte")
        rule.onNodeWithTag("categoryName").performImeAction()
        rule.onNodeWithText(text(R.string.category_error_taken)).assertExists()
    }

    @Test
    fun withoutAccessTheDrawerIsPlainAndSettingsExplainAndOfferAccess() {
        access = false
        settings = Settings(categoriesByUsage = true, showMostUsed = true)
        show()
        openDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_most_used)).assertDoesNotExist()
        assertEquals(listOf(R.string.category_all, R.string.category_social, R.string.category_game, R.string.category_other), barOrder())
        social()
        assertEquals(alphabetical, order())
        assertEquals(0, queries)
        closeDrawer()
        openSettings()
        rule.onNodeWithTag("usageMissing").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("usageGrant").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(DarkIOSize.TouchMin)

        access = true
        resume()
        rule.waitUntil(5_000) { rule.onAllNodes(hasTestTag("usageGrant")).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag("usageMissing").assertDoesNotExist()
        assertEquals(Settings(categoriesByUsage = true, showMostUsed = true), settings)
        back()
        openDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_most_used)).assertIsDisplayed()
    }

    @Test
    fun nothingMovesWhileTheDrawerIsOpen() {
        settings = Settings(categoriesByUsage = true, showMostUsed = true)
        show()
        openDrawer()
        mostUsed()
        val apps = order()
        val bar = barOrder()
        assertEquals(listOf("Charlie", "Alfa", "Echo"), apps)

        byPeriod = byPeriod + (30 to mapOf("pkg.Bravo" to 9000L, "pkg.Alfa" to 1L))
        now = now.plusDays(1)
        resume()
        rule.waitUntil(5_000) { queries == 2 }
        Thread.sleep(500)
        rule.waitForIdle()
        assertEquals(apps, order())
        assertEquals(bar, barOrder())

        closeDrawer()
        openDrawer()
        mostUsed()
        assertEquals(listOf("Alfa", "Bravo"), order())
    }

    @Test
    fun anAppMovedInTheOpenDrawerMovesTheIconsNextTime() {
        settings = Settings(categoriesByUsage = true)
        show()
        openDrawer()
        val bar = listOf(R.string.category_all, R.string.category_other, R.string.category_social, R.string.category_game)
        assertEquals(bar, barOrder())
        rule.runOnIdle { installed = installed.map { if (it.label == "Echo") it.copy(category = "spil") else it } }
        rule.waitForIdle()
        assertEquals(bar, barOrder())
        closeDrawer()
        openDrawer()
        assertEquals(listOf(R.string.category_all, R.string.category_game, R.string.category_social, R.string.category_other), barOrder())
    }

    @Test
    fun drawerRestoredOpenKeepsMostUsedSelected() {
        settings = Settings(showMostUsed = true)
        val restoration = StateRestorationTester(rule)
        rule.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        restoration.setContent { Home() }
        openDrawer()
        mostUsed()
        restoration.emulateSavedInstanceStateRestore()
        rule.waitUntil(5_000) { order() == listOf("Charlie", "Alfa", "Echo") }
        rule.onNodeWithContentDescription(text(R.string.category_most_used)).assertIsSelected()
    }
}
