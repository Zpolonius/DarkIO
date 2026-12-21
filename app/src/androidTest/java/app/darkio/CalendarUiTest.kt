package app.darkio

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.CalendarCard
import app.darkio.dashboard.CalendarEvent
import app.darkio.dashboard.openCalendarApp
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class CalendarUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val zone = ZoneId.of("UTC")
    private val now = LocalDateTime.of(2026, 11, 16, 10, 0, 0)
    private val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
    private val oneHour = 60 * 60 * 1000L

    @Test
    fun eventDisplayShowsTitleAndTime() {
        val event = CalendarEvent(
            title = "Design review",
            startMillis = nowMillis + 2 * oneHour, // 12:00
        )
        rule.setContent {
            CalendarCard(
                loadEvent = { event },
                hasPermission = { true },
                nowMillis = { nowMillis },
            )
        }

        rule.onNodeWithText("Design review").assertExists()
        rule.onNodeWithText("12:00", substring = true).assertExists()
    }

    @Test
    fun emptyStateShowsIngenAftaler() {
        rule.setContent {
            CalendarCard(
                loadEvent = { null },
                hasPermission = { true },
                nowMillis = { nowMillis },
            )
        }

        val emptyText = context.getString(R.string.calendar_empty)
        rule.onNodeWithText(emptyText, substring = true).assertExists()
        rule.onNodeWithText("_", substring = true).assertExists()
    }

    @Test
    fun permissionMissingShowsGrantAccessTitleExplanationAndButton() {
        rule.setContent {
            CalendarCard(
                loadEvent = { null },
                hasPermission = { false },
                nowMillis = { nowMillis },
            )
        }

        val title = context.getString(R.string.calendar_grant_access_title)
        val explanation = context.getString(R.string.calendar_grant_access_explanation)
        val grant = context.getString(R.string.card_grant_access)

        rule.onNodeWithText(title).assertExists()
        rule.onNodeWithText(explanation).assertExists()
        rule.onNodeWithText(grant).assertExists()
    }

    @Test
    fun tappingGrantAccessRequestsPermissionOnceAndKeepsNeedsAccessState() {
        var permissionGranted = false
        var grantTaps = 0
        rule.setContent {
            CalendarCard(
                loadEvent = { null },
                hasPermission = { permissionGranted },
                nowMillis = { nowMillis },
                // Uden denne ville tryk åbne systemets rigtige tilladelsesdialog, som tager fokus fra testen (afhænger af emulatorens tilladelsestilstand).
                onGrantAccess = { grantTaps++ },
            )
        }

        val grant = context.getString(R.string.card_grant_access)
        val title = context.getString(R.string.calendar_grant_access_title)

        // Tryk på "giv adgang" beder om tilladelsen én gang; selve dialogen/afvisningen testes ikke her (kræver systemets dialog), tilladelsen forbliver false
        rule.waitUntil(5_000) { rule.onAllNodesWithText(grant).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(grant).performClick()
        assertEquals(1, grantTaps)

        // Intet crasher, og "Giv adgang til kalender" vises stadig
        rule.onNodeWithText(title).assertExists()
        rule.onNodeWithText(grant).assertExists()
    }

    @Test
    fun calendarCardIsPresentOnHomeScreenPageZero() {
        rule.setContent {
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
            )
        }

        // På side 0 ("i dag") findes kalenderkortet (hvor der som udgangspunkt mangler adgang eller vises tom tilstand)
        val title = context.getString(R.string.calendar_grant_access_title)
        rule.onNodeWithText(title).assertExists()
    }

    @Test
    fun emptyStateTapOpensCalendarWithButtonRoleDanishLabelAndMinTouchTarget() {
        var openCount = 0
        rule.setContent {
            CalendarCard(
                modifier = Modifier.testTag("card_Calendar"),
                loadEvent = { null },
                hasPermission = { true },
                nowMillis = { nowMillis },
                onOpenCalendar = { openCount++ },
            )
        }

        val expectedLabel = context.getString(R.string.calendar_open_app)
        val emptyText = context.getString(R.string.calendar_empty)
        val card = rule.onNodeWithTag("card_Calendar")

        card.assertExists()
        card.assertHasClickAction()
        card.assertHeightIsAtLeast(DarkIOSize.TouchMin)
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        card.assert(
            SemanticsMatcher("har dansk onClickLabel '$expectedLabel'") { node ->
                node.config.getOrNull(SemanticsActions.OnClick)?.label == expectedLabel
            },
        )

        card.performClick()
        rule.waitForIdle()
        assertEquals(1, openCount)

        rule.onNodeWithText(emptyText, substring = true).performClick()
        rule.waitForIdle()
        assertEquals(2, openCount)
    }

    @Test
    fun eventStateDoesNotOpenCalendarOnCardTap() {
        var openCount = 0
        val event = CalendarEvent(
            title = "Standup",
            startMillis = nowMillis + oneHour,
        )
        rule.setContent {
            CalendarCard(
                modifier = Modifier.testTag("card_Calendar"),
                loadEvent = { event },
                hasPermission = { true },
                nowMillis = { nowMillis },
                onOpenCalendar = { openCount++ },
            )
        }

        rule.onNodeWithText("Standup").assertExists()
        rule.onNodeWithTag("card_Calendar").assertHasNoClickAction()
        assertEquals(0, openCount)
    }

    @Test
    fun openCalendarAppUsesFallbackAndNeverCrashesWhenNoCalendarInstalled() {
        val launchedIntents = mutableListOf<Intent>()
        val noCalendarContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                launchedIntents.add(intent)
                throw ActivityNotFoundException("Ingen kalender-app")
            }
        }

        val opened = openCalendarApp(noCalendarContext, nowMillis)

        assertFalse(opened)
        assertEquals(2, launchedIntents.size)
        val primary = launchedIntents[0]
        assertEquals(Intent.ACTION_MAIN, primary.action)
        assertTrue(primary.selector?.hasCategory(Intent.CATEGORY_APP_CALENDAR) == true)
        assertTrue((primary.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)

        val fallback = launchedIntents[1]
        assertEquals(Intent.ACTION_VIEW, fallback.action)
        assertEquals(
            CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(nowMillis.toString()).build(),
            fallback.data,
        )
        assertTrue((fallback.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun openCalendarAppSucceedsOnFallbackWhenSelectorFails() {
        var calls = 0
        val fallbackOnlyContext = object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                calls++
                if (calls == 1) throw ActivityNotFoundException("Ingen selector-kalender")
            }
        }

        val opened = openCalendarApp(fallbackOnlyContext, nowMillis)

        assertTrue(opened)
        assertEquals(2, calls)
    }
}
