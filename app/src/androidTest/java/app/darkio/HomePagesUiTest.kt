package app.darkio

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.FocusData
import app.darkio.dashboard.HourlyBar
import app.darkio.dashboard.TopAppUsage
import app.darkio.dashboard.dashboardCardCache
import app.darkio.data.AppEntry
import app.darkio.data.HomeCard
import app.darkio.data.Settings
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** F20, F11, F15, F16: fem sider (den sjette, arbejde, testes i WorkHoursUiTest) med sideprikker over en fast dock. */
class HomePagesUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val alfa = AppEntry("alfa/A#0", "Alfa")
    private var homeSignal by mutableIntStateOf(0)

    // dashboardCardCache er delt i processen: testens fokus-tal må ikke hænge ved i andre tests.
    @Before @After
    fun clearCardCache() = dashboardCardCache.clear()

    private fun show(settings: Settings = Settings(), hasTimer: Boolean = true) {
        rule.setContent {
            HomeScreen(
                apps = splitApps(listOf(alfa), emptySet()).copy(favoriteSlots = mapOf(alfa.id to 0), shortcutSlots = mapOf(4 to mapOf(alfa.id to 1))),
                hintSeen = true,
                onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {},
                onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                homeSignal = homeSignal,
                // Uden for arbejdstid, så der er fem sider.
                nowProvider = { ZonedDateTime.of(2026, 11, 18, 20, 0, 0, 0, ZoneId.of("Europe/Copenhagen")) },
                focusOverride = FocusData(
                    screenTimeMillis = 84 * 60 * 1000L,
                    unlockCount = 12,
                    hourlyBars = List(24) { HourlyBar(it, it * 60_000L) },
                    topApps = List(3) { TopAppUsage("app$it", "App $it", 60_000L) },
                ),
                settings = settings,
                canSetTimer = { hasTimer },
            )
        }
    }

    private fun assertOnlySelected(page: Int) = (0..4).forEach {
        if (it == page) rule.onNodeWithTag("pageDot$it").assertIsSelected() else rule.onNodeWithTag("pageDot$it").assertIsNotSelected()
    }

    @Test
    fun startsOnTodayWithFiveDots() {
        show()
        rule.onNodeWithTag("page0").assertIsDisplayed()
        rule.onNodeWithTag("pageDot5").assertDoesNotExist()
        assertOnlySelected(0)
    }

    @Test
    fun swipeChangesPageAndDotsFollow() {
        show()
        rule.onNodeWithTag("homePager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("page1").assertIsDisplayed()
        assertOnlySelected(1)
        rule.onNodeWithTag("homePager").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertOnlySelected(0)
    }

    @Test
    fun tappingDotSwitchesPage() {
        show()
        rule.onNodeWithTag("pageDot2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("page2").assertIsDisplayed()
        assertOnlySelected(2)
    }

    @Test
    fun dotSizesMatchSpec() {
        show()
        (0..4).forEach { i ->
            rule.onNodeWithTag("pageDot$i")
                .assertWidthIsAtLeast(DarkIOSize.TouchMin)
                .assertHeightIsAtLeast(DarkIOSize.PageDotHitHeight)
            val visual = rule.onNodeWithTag("pageDotVisual$i", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertEquals(if (i == 0) DarkIOSize.PageDotActiveWidth.value else DarkIOSize.PageDot.value, visual.width.value, 0.5f)
            assertEquals(DarkIOSize.PageDot.value, visual.height.value, 0.5f)
        }
    }

    @Test
    fun homeResetsToFirstPage() {
        show()
        rule.onNodeWithTag("pageDot2").performClick()
        rule.waitForIdle()
        assertOnlySelected(2)
        homeSignal++
        rule.waitForIdle()
        rule.onNodeWithTag("page0").assertIsDisplayed()
        assertOnlySelected(0)
    }

    private fun goTo(page: Int) {
        rule.onNodeWithTag("pageDot$page").performClick()
        rule.waitForIdle()
    }

    @Test
    fun focusCardIsOnBalancePageAndNotOnToday() {
        show()
        rule.onNodeWithTag("focusCard").assertDoesNotExist()
        goTo(4)
        rule.onNodeWithTag("page4").assertIsDisplayed().assertTextEquals(context.getString(R.string.page_balance))
        rule.onNodeWithTag("focusCard").assertIsDisplayed()
        rule.onNodeWithTag("shortcuts_${alfa.id}").assertIsDisplayed()
    }

    @Test
    fun swipeGoesFromMediaToBalanceAndBack() {
        show()
        goTo(3)
        rule.onNodeWithTag("homePager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertOnlySelected(4)
        rule.onNodeWithTag("focusCard").assertIsDisplayed()
        rule.onNodeWithTag("homePager").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertOnlySelected(3)
    }

    @Test
    fun homeResetsFromBalanceToFirstPage() {
        show()
        goTo(4)
        homeSignal++
        rule.waitForIdle()
        rule.onNodeWithTag("page0").assertIsDisplayed()
        assertOnlySelected(0)
    }

    /** Trykker Hjem og tjekker, at [tag] er væk, og side 1 kan ses. */
    private fun assertHomeCloses(tag: String) {
        rule.onNodeWithTag(tag).assertIsDisplayed()
        homeSignal++
        rule.waitForIdle()
        rule.onNodeWithTag(tag).assertDoesNotExist()
        rule.onNodeWithTag("page0").assertIsDisplayed()
        assertOnlySelected(0)
    }

    @Test
    fun homeClosesDrawer() {
        show()
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        assertHomeCloses("drawerGrid")
    }

    @Test
    fun homeClosesAppMenuAndDrawer() {
        show()
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        rule.onNode(hasText("Alfa") and hasAnyAncestor(hasTestTag("drawerGrid"))).performTouchInput { longClick() }
        assertHomeCloses("appMenu")
        rule.onNodeWithTag("drawerGrid").assertDoesNotExist()
    }

    @Test
    fun homeClosesMediaPicker() {
        show()
        goTo(3)
        rule.onNodeWithTag("mediaAdd").performClick()
        assertHomeCloses("mediaPicker")
    }

    @Test
    fun homeClosesTimerPicker() {
        show(hasTimer = false)
        goTo(4)
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(context.getString(R.string.pomodoro_pick_app)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("pomodoroButton").performClick()
        assertHomeCloses("timerPicker")
    }

    @Test
    fun balancePageKeepsLabelAndRowWhenFocusIsOff() {
        show(Settings(cards = HomeCard.entries.toSet() - HomeCard.Focus))
        goTo(4)
        rule.onNodeWithTag("focusCard").assertDoesNotExist()
        rule.onNodeWithTag("page4").assertIsDisplayed()
        rule.onNodeWithTag("shortcuts").assertIsDisplayed()
    }

    @Test
    fun focusDetailOpensAndClosesOnBalancePage() {
        show()
        goTo(4)
        rule.onNodeWithTag("focusScreenTime", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusHourlyChart", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("focusCard").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focusDifference", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusDigitalWellbeingLink", useUnmergedTree = true).assertIsDisplayed()
        // Det åbne kort er det højeste, siden kan vise: det må ikke dække sidens navn.
        val cardBottom = rule.onNodeWithTag("focusCard").getUnclippedBoundsInRoot().bottom
        assertTrue(cardBottom <= rule.onNodeWithTag("page4").getUnclippedBoundsInRoot().top)
        rule.onNodeWithTag("focusCard").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("focusHourlyChart", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun dockStaysPutWhenPageChanges() {
        show()
        val before = rule.onNodeWithTag("dock").getUnclippedBoundsInRoot()
        rule.onNodeWithTag("pageDot1").performClick()
        rule.waitForIdle()
        val after = rule.onNodeWithTag("dock").getUnclippedBoundsInRoot()
        assertEquals(before, after)
    }
}
