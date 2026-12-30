package app.darkio

import android.app.NotificationManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.CalendarEvent
import app.darkio.dashboard.DeviceCalendar
import app.darkio.data.AppEntry
import app.darkio.data.HomeCard
import app.darkio.data.Settings
import app.darkio.data.WORK_SHORTCUTS_PAGE
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.settings.SettingsScreen
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** F23: Arbejdstid, genvejsrække, kalenderfiltrering og Fyraften-knap. */
class WorkHoursUiTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun testSettingsScreenWorkHoursChanges() {
        var settings by mutableStateOf(Settings())
        val calendars = listOf(
            DeviceCalendar(id = 1L, displayName = "Work", accountName = "user@work.com", isSuggestedOutlook = true),
            DeviceCalendar(id = 2L, displayName = "Personal", accountName = "user@gmail.com", isSuggestedOutlook = false),
        )
        rule.setContent {
            SettingsScreen(
                settings = settings,
                onChange = { change -> settings = change(settings) },
                onOpenHidden = {},
                onOpenWorkout = {},
                calendarsOverride = calendars,
            )
        }

        // Mon is initially selected; click to toggle off
        rule.onNodeWithTag("workDay_MONDAY").performScrollTo().performClick()
        assertFalse(DayOfWeek.MONDAY in settings.workDays)

        // Sat is initially unselected; click to toggle on
        rule.onNodeWithTag("workDay_SATURDAY").performScrollTo().performClick()
        assertTrue(DayOfWeek.SATURDAY in settings.workDays)

        // Start time: initially 08:00 (480 min). Click workStartPlus -> 08:30 (510 min)
        rule.onNodeWithTag("workStartPlus").performScrollTo().performClick()
        assertEquals(8 * 60 + 30, settings.workStartMinutes)

        // End time: initially 16:00 (960 min). Click workEndMinus -> 15:30 (930 min)
        rule.onNodeWithTag("workEndMinus").performScrollTo().performClick()
        assertEquals(15 * 60 + 30, settings.workEndMinutes)

        // Toggle work calendar
        rule.onNodeWithTag("workCalendar_1").performScrollTo().performClick()
        assertTrue(1L in settings.workCalendarIds)
    }

    @Test
    fun testHomeScreenDuringWorkHours() {
        val wednesday10am = ZonedDateTime.of(2026, 11, 18, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        val nowMillis = wednesday10am.toInstant().toEpochMilli()

        val personalApp = AppEntry("personal/A#0", "PersonalApp")
        val workApp = AppEntry("work/B#0", "WorkApp")
        val appsList = listOf(personalApp, workApp)

        // Personal shortcut on page 0 slot 0, Work shortcut on WORK_SHORTCUTS_PAGE slot 0
        val shortcutSlots = mapOf(
            0 to mapOf(personalApp.id to 0),
            WORK_SHORTCUTS_PAGE to mapOf(workApp.id to 0),
        )
        val appLists = splitApps(appsList, emptySet()).copy(shortcutSlots = shortcutSlots)

        val workEvent = CalendarEvent("Work Meeting", startMillis = nowMillis + 3600000, endMillis = nowMillis + 7200000, calendarId = 101L)
        val personalEvent = CalendarEvent("Dentist", startMillis = nowMillis + 3600000, endMillis = nowMillis + 7200000, calendarId = 202L)

        val settings = Settings(
            workCalendarIds = setOf(101L),
            cards = setOf(HomeCard.Calendar),
        )

        rule.setContent {
            HomeScreen(
                apps = appLists,
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                settings = settings,
                nowProvider = { wednesday10am },
                calendarTestEvents = listOf(workEvent, personalEvent),
            )
        }

        rule.onNodeWithTag("workHoursBadge").assertExists()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        rule.onNodeWithContentDescription("WorkApp").assertExists()
        rule.onNodeWithContentDescription("PersonalApp").assertDoesNotExist()
        rule.onNodeWithText("Work Meeting").assertExists()
        rule.onNodeWithText("Dentist").assertDoesNotExist()
        // Arbejde-siden: arbejdsaftaler, Fyraften og egen (tom) række, ikke side 1's arbejdsrække.
        goTo(5)
        rule.onNodeWithTag("page5").assertTextEquals("arbejde")
        rule.onNodeWithTag("fyraftenButton").assertIsDisplayed()
        rule.onNodeWithText("Work Meeting").assertIsDisplayed()
        rule.onNodeWithText("Dentist").assertDoesNotExist()
        rule.onNodeWithTag("shortcuts").assertIsDisplayed()
        rule.onNodeWithContentDescription("WorkApp").assertDoesNotExist()
        rule.onNodeWithTag("workHoursBadge").assertDoesNotExist()
        // Balance-siden har ingen arbejdsting: mærkat og arbejdsrækken hører til side 1, Fyraften til arbejde.
        goTo(4)
        rule.onNodeWithTag("page4").assertExists()
        rule.onNodeWithTag("workHoursBadge").assertDoesNotExist()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        rule.onNodeWithContentDescription("WorkApp").assertDoesNotExist()
    }

    @Test
    fun testHomeScreenOutsideWorkHours() {
        val wednesdayEvening = ZonedDateTime.of(2026, 11, 18, 20, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        val saturdayMorning = ZonedDateTime.of(2026, 11, 21, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        var now by mutableStateOf(wednesdayEvening)

        val personalApp = AppEntry("personal/A#0", "PersonalApp")
        val workApp = AppEntry("work/B#0", "WorkApp")
        val appsList = listOf(personalApp, workApp)

        val shortcutSlots = mapOf(
            0 to mapOf(personalApp.id to 0),
            WORK_SHORTCUTS_PAGE to mapOf(workApp.id to 0),
        )
        val appLists = splitApps(appsList, emptySet()).copy(shortcutSlots = shortcutSlots)

        val workEvent = CalendarEvent("Work Meeting", startMillis = now.toInstant().toEpochMilli() + 3600000, endMillis = now.toInstant().toEpochMilli() + 7200000, calendarId = 101L)
        val personalEvent = CalendarEvent("Dentist", startMillis = now.toInstant().toEpochMilli() + 3600000, endMillis = now.toInstant().toEpochMilli() + 7200000, calendarId = 202L)

        val settings = Settings(
            workCalendarIds = setOf(101L),
            cards = setOf(HomeCard.Calendar),
        )

        rule.setContent {
            HomeScreen(
                apps = appLists,
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                settings = settings,
                nowProvider = { now },
                calendarTestEvents = listOf(workEvent, personalEvent),
            )
        }

        // Check evening
        rule.onNodeWithTag("pageDot5").assertDoesNotExist()
        goTo(4)
        rule.onNodeWithTag("homePager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("pageDot4").assertIsSelected()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        goTo(0)
        rule.onNodeWithTag("workHoursBadge").assertDoesNotExist()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        rule.onNodeWithContentDescription("PersonalApp").assertExists()
        rule.onNodeWithContentDescription("WorkApp").assertDoesNotExist()
        rule.onNodeWithText("Dentist").assertExists()
        rule.onNodeWithText("Work Meeting").assertDoesNotExist()

        // Switch to Saturday morning
        now = saturdayMorning
        rule.waitForIdle()

        rule.onNodeWithTag("workHoursBadge").assertDoesNotExist()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        rule.onNodeWithContentDescription("PersonalApp").assertExists()
        rule.onNodeWithContentDescription("WorkApp").assertDoesNotExist()
    }

    @Test
    fun testTappingFyraftenSwitchesToPersonalImmediately() {
        val wednesday10am = ZonedDateTime.of(2026, 11, 18, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        var currentSettings by mutableStateOf(Settings(workCalendarIds = setOf(101L), cards = setOf(HomeCard.Calendar)))
        var zenRuleInvoked = false

        val personalApp = AppEntry("personal/A#0", "PersonalApp")
        val workApp = AppEntry("work/B#0", "WorkApp")
        val appsList = listOf(personalApp, workApp)
        val shortcutSlots = mapOf(
            0 to mapOf(personalApp.id to 0),
            WORK_SHORTCUTS_PAGE to mapOf(workApp.id to 0),
        )
        val appLists = splitApps(appsList, emptySet()).copy(shortcutSlots = shortcutSlots)

        rule.setContent {
            HomeScreen(
                apps = appLists,
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                settings = currentSettings,
                onSettingsChange = { change -> currentSettings = change(currentSettings) },
                nowProvider = { wednesday10am },
                onFyraftenZenRule = { active ->
                    zenRuleInvoked = active
                    true
                },
            )
        }

        // Before click: work mode
        rule.onNodeWithTag("workHoursBadge").assertExists()
        rule.onNodeWithTag("fyraftenError").assertDoesNotExist()
        rule.onNodeWithContentDescription("WorkApp").assertExists()
        goTo(5)

        // Tap Fyraften
        rule.onNodeWithTag("fyraftenButton").performClick()
        rule.waitForIdle()

        // Zen rule hook was invoked
        assertTrue(zenRuleInvoked)
        assertEquals(wednesday10am.toLocalDate(), currentSettings.workEndOverrideDate)

        // After click: personal mode immediately, no error shown, side 1 og arbejde-siden er væk
        rule.onNodeWithTag("page0").assertIsDisplayed()
        rule.onNodeWithTag("pageDot0").assertIsSelected()
        rule.onNodeWithTag("pageDot5").assertDoesNotExist()
        rule.onNodeWithTag("workHoursBadge").assertDoesNotExist()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
        rule.onNodeWithTag("fyraftenError").assertDoesNotExist()
        rule.onNodeWithContentDescription("PersonalApp").assertExists()
        rule.onNodeWithContentDescription("WorkApp").assertDoesNotExist()
    }

    @Test
    fun testTappingFyraftenShowsErrorWhenZenRuleFails() {
        val wednesday10am = ZonedDateTime.of(2026, 11, 18, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
        var currentSettings by mutableStateOf(Settings(workCalendarIds = setOf(101L), cards = setOf(HomeCard.Calendar)))
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val personalApp = AppEntry("personal/A#0", "PersonalApp")
        val workApp = AppEntry("work/B#0", "WorkApp")
        val appLists = splitApps(listOf(personalApp, workApp), emptySet()).copy(
            shortcutSlots = mapOf(
                0 to mapOf(personalApp.id to 0),
                WORK_SHORTCUTS_PAGE to mapOf(workApp.id to 0),
            ),
        )

        rule.setContent {
            HomeScreen(
                apps = appLists,
                hintSeen = true,
                onHintSeen = {},
                onLaunch = {},
                onSetHidden = { _, _ -> },
                onSetFavorites = {},
                onSetCategory = { _, _ -> },
                onAppInfo = {},
                onUninstall = {},
                settings = currentSettings,
                onSettingsChange = { change -> currentSettings = change(currentSettings) },
                nowProvider = { wednesday10am },
                onFyraftenZenRule = { false },
            )
        }

        rule.onNodeWithTag("fyraftenError").assertDoesNotExist()
        goTo(5)
        rule.onNodeWithTag("fyraftenButton").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("fyraftenError").assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.work_fyraften_error)).assertIsDisplayed()
    }

    private val wednesdayMorning = ZonedDateTime.of(2026, 11, 18, 10, 0, 0, 0, ZoneId.of("Europe/Copenhagen"))
    private val wednesdayNight = wednesdayMorning.withHour(20)

    private fun goTo(page: Int) {
        rule.onNodeWithTag("pageDot$page").performClick()
        rule.waitForIdle()
    }

    /** Hjemmet med et ur, testen kan stille: ny nowProvider får skærmen til at læse tiden igen. */
    @Composable
    private fun Home(now: ZonedDateTime, settings: Settings = Settings(), filter: Int = NotificationManager.INTERRUPTION_FILTER_ALL) {
        HomeScreen(
            apps = splitApps(emptyList(), emptySet()),
            hintSeen = true,
            onHintSeen = {},
            onLaunch = {},
            onSetHidden = { _, _ -> },
            onSetFavorites = {},
            onSetCategory = { _, _ -> },
            onAppInfo = {},
            onUninstall = {},
            settings = settings,
            nowProvider = { now },
            interruptionFilterProvider = { filter },
        )
    }

    @Test
    fun workPageDisappearingWhileShownGoesToFirstPage() {
        var now by mutableStateOf(wednesdayMorning)
        rule.setContent { Home(now) }
        goTo(5)
        rule.onNodeWithTag("page5").assertIsDisplayed()

        now = wednesdayNight
        rule.waitForIdle()

        rule.onNodeWithTag("page0").assertIsDisplayed()
        rule.onNodeWithTag("pageDot0").assertIsSelected()
        rule.onNodeWithTag("pageDot5").assertDoesNotExist()
    }

    @Test
    fun noFyraftenButtonOnWorkPageInBedtime() {
        // Nattevagt: arbejdstid og Sengetid på samme tid.
        val nightShift = Settings(workStartMinutes = 20 * 60, workEndMinutes = 6 * 60)
        var filter by mutableStateOf(NotificationManager.INTERRUPTION_FILTER_ALL)
        rule.setContent { Home(wednesdayMorning.withHour(23), settings = nightShift, filter = filter) }
        goTo(5)
        rule.onNodeWithTag("fyraftenButton").assertIsDisplayed()

        filter = NotificationManager.INTERRUPTION_FILTER_PRIORITY
        rule.waitForIdle()
        rule.onNodeWithTag("page5").assertIsDisplayed()
        rule.onNodeWithTag("fyraftenButton").assertDoesNotExist()
    }

    @Test
    fun workHoursStartingAndEndingDoesNotMoveAnotherPage() {
        var now by mutableStateOf(wednesdayNight)
        rule.setContent { Home(now) }
        goTo(4)
        listOf(wednesdayMorning, wednesdayNight).forEach {
            now = it
            rule.waitForIdle()
            rule.onNodeWithTag("page4").assertIsDisplayed()
            rule.onNodeWithTag("pageDot4").assertIsSelected()
        }
    }

    @Test
    fun restoredWorkPageOutsideWorkHoursShowsFirstPage() {
        var now = wednesdayMorning
        val restoration = StateRestorationTester(rule)
        restoration.setContent { Home(now) }
        goTo(5)

        now = wednesdayNight
        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithTag("page0").assertIsDisplayed()
        rule.onNodeWithTag("pageDot0").assertIsSelected()
    }
}
