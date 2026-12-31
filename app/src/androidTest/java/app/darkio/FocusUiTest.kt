package app.darkio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.FocusCard
import app.darkio.dashboard.FocusData
import app.darkio.dashboard.FocusDay
import app.darkio.dashboard.HourlyBar
import app.darkio.dashboard.TopAppUsage
import app.darkio.dashboard.dashboardCardCache
import app.darkio.data.AppDatabase
import app.darkio.data.AppEntry
import app.darkio.data.HomeCard
import app.darkio.data.Settings
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FocusUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun focusCardWithAccessDisplaysCardScreenTimeAndUnlocks() {
        rule.setContent {
            FocusCard(
                hasPermission = { true },
                loadFocus = { FocusData(screenTimeMillis = 84 * 60 * 1000L, unlockCount = 12) },
            )
        }
        rule.onNodeWithText(context.getString(R.string.focus_screen_time), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusScreenTime", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("1 t 24 m", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusUnlockCount", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("oplåsninger", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("12", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun focusCardWithoutAccessDisplaysGrantAccessMessageAndButton() {
        rule.setContent {
            FocusCard(
                hasPermission = { false },
                loadFocus = { FocusData(0L, 0) },
            )
        }
        rule.onNodeWithText(context.getString(R.string.focus_grant_access_title)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.focus_grant_access_explanation)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.card_grant_access)).assertIsDisplayed()
        rule.onNodeWithTag("focusScreenTime").assertDoesNotExist()
        rule.onNodeWithTag("focusUnlockCount").assertDoesNotExist()
    }

    @Test
    fun focusCardClickingGrantAccessTriggersFlow() {
        var grantTriggered = false
        rule.setContent {
            FocusCard(
                hasPermission = { false },
                loadFocus = { FocusData(0L, 0) },
                onGrantAccess = { grantTriggered = true },
            )
        }
        rule.onNodeWithText(context.getString(R.string.card_grant_access)).performClick()
        rule.waitForIdle()
        assertTrue(grantTriggered)
    }

    @Test
    fun focusCardPermissionRevokedFallsBackToNeedsAccessWithoutCrash() {
        var permissionGranted by mutableStateOf(true)
        rule.setContent {
            FocusCard(
                hasPermission = { permissionGranted },
                loadFocus = {
                    if (permissionGranted) {
                        FocusData(screenTimeMillis = 3600_000L, unlockCount = 5)
                    } else {
                        throw SecurityException("Adgang tilbagekaldt")
                    }
                },
                reloadTrigger = permissionGranted,
            )
        }
        rule.onNodeWithText("1 t", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("5", useUnmergedTree = true).assertIsDisplayed()

        // Adgang fjernes
        permissionGranted = false
        rule.waitForIdle()

        rule.onNodeWithText(context.getString(R.string.focus_grant_access_title)).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.card_grant_access)).assertIsDisplayed()
    }

    @Test
    fun focusCardIsOnHomeScreenBalancePage() {
        val entry = AppEntry("app.darkio/app.darkio.MainActivity#0", "DarkIO")
        rule.setContent {
            HomeScreen(
                apps = splitApps(listOf(entry), emptySet()),
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
            )
        }
        rule.onNodeWithTag("focusCard").assertDoesNotExist()
        rule.onNodeWithTag("pageDot4").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("page4").assertIsDisplayed()
        val hasTitle = rule.onAllNodes(hasText(context.getString(R.string.focus_screen_time))).fetchSemanticsNodes().isNotEmpty()
        val hasGrant = rule.onAllNodes(hasText(context.getString(R.string.focus_grant_access_title))).fetchSemanticsNodes().isNotEmpty()
        assertTrue("Fokus-kortet skal være synligt på balance-siden", hasTitle || hasGrant)
    }

    @Test
    fun focusDataIsNotSavedLocally() {
        val db = AppDatabase.open(context)
        val tables = mutableListOf<String>()
        db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { cursor ->
            while (cursor.moveToNext()) tables.add(cursor.getString(0))
        }
        assertFalse(tables.any { it.contains("focus", true) || it.contains("fokus", true) || it.contains("usage", true) })
    }

    @Test
    fun focusCardClickTogglesDetailViewWithDifferenceHourlyBarsAndTopApps() {
        val testData = FocusData(
            screenTimeMillis = 60 * 60 * 1000L,
            unlockCount = 15,
            yesterdayScreenTimeMillis = 80 * 60 * 1000L,
            hourlyBars = (0 until 24).map { h ->
                HourlyBar(
                    hour = h,
                    durationMillis = if (h == 9) 30 * 60 * 1000L else if (h == 14) 30 * 60 * 1000L else 0L,
                    isCurrentHour = (h == 14),
                )
            },
            topApps = listOf(
                TopAppUsage("app.browser", "Browser", 30 * 60 * 1000L),
                TopAppUsage("app.notes", "Noter", 20 * 60 * 1000L),
                TopAppUsage("app.terminal", "Terminal", 10 * 60 * 1000L),
            ),
        )

        rule.setContent {
            FocusCard(
                hasPermission = { true },
                loadFocus = { testData },
                initialExpanded = false,
            )
        }

        // Før tryk: forskel og top 3 ses, men ikke timesøjler og link
        rule.onNodeWithTag("focusDifference", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusTopApps", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusHourlyChart", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithTag("focusDigitalWellbeingLink", useUnmergedTree = true).assertDoesNotExist()

        // Tryk på kortet åbner detaljen
        rule.onNodeWithTag("focusCard").performClick()
        rule.waitForIdle()

        // Efter tryk: forskel mod i går (fald: positive farve)
        rule.onNodeWithTag("focusDifference", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("↓ 20 m mod i går", useUnmergedTree = true).assertIsDisplayed()

        // Timesøjler
        rule.onNodeWithTag("focusHourlyChart", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag("focusBar_14", useUnmergedTree = true).assertIsDisplayed()

        // Top 3 apps
        rule.onNodeWithTag("focusTopApps", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Browser", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Noter", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Terminal", useUnmergedTree = true).assertIsDisplayed()

        // Link til Digital Wellbeing
        rule.onNodeWithTag("focusDigitalWellbeingLink", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.focus_digital_wellbeing), useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun focusDetailDigitalWellbeingClickTriggersCallback() {
        var wellbeingTriggered = false
        val testData = FocusData(
            screenTimeMillis = 30 * 60 * 1000L,
            unlockCount = 5,
            yesterdayScreenTimeMillis = 20 * 60 * 1000L,
            hourlyBars = emptyList(),
            topApps = emptyList(),
        )

        rule.setContent {
            FocusCard(
                hasPermission = { true },
                loadFocus = { testData },
                initialExpanded = true,
                onOpenWellbeing = { wellbeingTriggered = true },
            )
        }

        rule.onNodeWithTag("focusDigitalWellbeingLink").performClick()
        rule.waitForIdle()
        assertTrue(wellbeingTriggered)
    }

    private val today = LocalDate.of(2026, 11, 18) // onsdag

    private val weekData = FocusData(
        screenTimeMillis = 84 * 60 * 1000L,
        unlockCount = 12,
        yesterdayScreenTimeMillis = 100 * 60 * 1000L,
        hourlyBars = List(24) { HourlyBar(it, it * 60_000L) },
        topApps = List(3) { TopAppUsage("app$it", "App $it", 60_000L) },
        week = listOf(null, 60L, 0L, 120L, 30L, 100L, 84L).mapIndexed { i, m -> FocusDay(today.minusDays(6L - i), m?.times(60_000L)) },
    )

    private var settings by mutableStateOf(Settings())

    private fun showBalance(fontScale: Float = 1f) {
        dashboardCardCache.clear()
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                HomeScreen(
                    apps = splitApps(listOf(AppEntry("alfa/A#0", "Alfa")), emptySet()),
                    hintSeen = true,
                    onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {},
                    onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                    nowProvider = { ZonedDateTime.of(2026, 11, 18, 20, 0, 0, 0, ZoneId.of("Europe/Copenhagen")) },
                    settings = settings,
                    onSettingsChange = { settings = it(settings) },
                    focusOverride = weekData,
                    canSetTimer = { true },
                )
            }
        }
        rule.onNodeWithTag("pageDot4").performClick()
        rule.waitForIdle()
    }

    @After
    fun clearCardCache() = dashboardCardCache.clear()

    @Test
    fun balancePageShowsNumbersTopAppsAndWeekWithoutTapping() {
        showBalance()
        listOf("focusScreenTime", "focusUnlockCount", "focusDifference", "focusTopApps", "focusWeekCard", "focusWeekAverage").forEach {
            rule.onNodeWithTag(it, useUnmergedTree = true).assertIsDisplayed()
        }
        // Snit af de afsluttede dage med data: (60 + 0 + 120 + 30 + 100) / 5.
        rule.onNodeWithText("snit 1 t 2 m", useUnmergedTree = true).assertIsDisplayed()
        repeat(7) { rule.onNodeWithTag("focusDay_$it", useUnmergedTree = true).assertIsDisplayed() }
        rule.onNodeWithTag("focusDayBar_0", useUnmergedTree = true).assertDoesNotExist()
        (1..6).forEach { rule.onNodeWithTag("focusDayBar_$it", useUnmergedTree = true).assertExists() }
        rule.onNodeWithTag("focusDay_0").assertContentDescriptionEquals("torsdag, ingen data")
        rule.onNodeWithTag("focusDay_2").assertContentDescriptionEquals("lørdag, 0 m")
        rule.onNodeWithTag("focusDay_6").assertContentDescriptionEquals("onsdag, 1 t 24 m")
    }

    @Test
    fun focusOffShowsButtonThatTurnsItOn() {
        settings = Settings(cards = HomeCard.entries.toSet() - HomeCard.Focus)
        showBalance()
        rule.onNodeWithTag("focusCard").assertDoesNotExist()
        val button = rule.onNodeWithTag("showScreenTimeButton")
        button.assertHeightIsAtLeast(DarkIOSize.TouchMin)
        rule.onNodeWithText(context.getString(R.string.focus_show_screen_time)).assertIsDisplayed()
        val bounds = button.getUnclippedBoundsInRoot()
        assertTrue(bounds.top >= rule.onRoot().getUnclippedBoundsInRoot().height / 2)
        assertTrue(bounds.bottom <= rule.onNodeWithTag("pomodoroButton").getUnclippedBoundsInRoot().top)
        button.performClick()
        rule.waitForIdle()
        assertTrue(HomeCard.Focus in settings.cards)
        rule.onNodeWithTag("focusCard").assertIsDisplayed()
        rule.onNodeWithTag("showScreenTimeButton").assertDoesNotExist()
    }

    @Test
    fun missingAccessShowsExactlyOnePrompt() {
        dashboardCardCache.clear()
        rule.setContent { FocusCard(hasPermission = { false }, loadFocus = { weekData }) }
        rule.onAllNodesWithText(context.getString(R.string.card_grant_access)).assertCountEquals(1)
        rule.onNodeWithTag("focusWeekCard").assertDoesNotExist()
    }

    @Test
    fun cardsStayAboveBottomAreaWithNormalFont() = assertCardsStayAboveBottomArea(1f)

    @Test
    fun cardsStayAboveBottomAreaWithFontScale13() = assertCardsStayAboveBottomArea(1.3f)

    @Test
    fun cardsStayAboveBottomAreaWithFontScale15() = assertCardsStayAboveBottomArea(1.5f)

    // Eneste skala, hvor kortene er for høje på Pixel 9 og skal rulles.
    @Test
    fun cardsStayAboveBottomAreaWithFontScale20() = assertCardsStayAboveBottomArea(2f)

    private fun assertCardsStayAboveBottomArea(fontScale: Float) {
        showBalance(fontScale)
        // Højeste udgave: timesøjler og link åbne.
        rule.onNodeWithTag("focusScreenTime", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        // boundsInRoot er beskåret til rullefeltet, altså det der faktisk tegnes.
        fun assertAboveBottomArea(card: String) {
            val bottom = rule.onNodeWithTag(card).fetchSemanticsNode().boundsInRoot.bottom
            listOf("page4", "pomodoroButton", "shortcuts", "dock").forEach {
                val top = rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.top
                assertTrue("$card ($bottom) må ikke dække $it ($top)", bottom <= top)
            }
        }
        assertAboveBottomArea("focusCard")
        rule.onNodeWithTag("focusWeekCard").performScrollTo().assertIsDisplayed()
        assertAboveBottomArea("focusWeekCard")
        rule.onNodeWithTag("focusDay_6").assertIsDisplayed()
    }

    @Test
    fun swipeUpOnTheFirstCardOpensTheDrawer() = assertSwipeUpOpensDrawer("focusCard")

    @Test
    fun swipeUpOnTheWeekCardOpensTheDrawer() = assertSwipeUpOpensDrawer("focusWeekCard")

    private fun assertSwipeUpOpensDrawer(tag: String) {
        showBalance()
        rule.onNodeWithTag(tag).performTouchInput { swipeUp() }
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
    }
}
