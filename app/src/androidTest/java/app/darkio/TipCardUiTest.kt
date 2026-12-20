package app.darkio

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.TipCard
import app.darkio.dashboard.TipCardMode
import app.darkio.data.LatestNotification
import app.darkio.data.darkIoPrefs
import app.darkio.data.setTipShowNotification
import app.darkio.data.tipShowNotification
import app.darkio.ui.TypewriterPlayed
import app.darkio.ui.theme.DarkIOSize
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class TipCardUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testDate = LocalDate.of(2026, 12, 7)

    @Before
    fun setUp() {
        TypewriterPlayed.resetForTest()
    }

    @After
    fun tearDown() {
        runBlocking { context.darkIoPrefs.setTipShowNotification(false) }
    }

    /** Kortet henter dagens tip asynkront (DataStore på IO), som Compose ikke venter på. */
    private fun awaitTip() = rule.waitUntil(10_000) {
        rule.onAllNodesWithTag("tipTodayText", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun showsDailyTipAndCopiesOnLongClick() {
        rule.setContent {
            TipCard(
                now = { testDate },
                hasNotificationAccess = { false },
                initialMode = TipCardMode.Tip,
            )
        }

        awaitTip()
        rule.onNodeWithText(context.getString(R.string.tip_today_label)).assertIsDisplayed()
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).assertIsDisplayed()

        // Mens skrivemaskinen skriver (max 1,5 s, F19), tager dens tryk-lytter berøringen; kopiér først bagefter.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.autoAdvance = true
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("// ${context.getString(R.string.tip_copied)}_").assertIsDisplayed()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            assertNotNull("Udklipsholder må ikke være tom", clip)
            assertTrue(clip!!.itemCount > 0)
            assertTrue(clip.getItemAt(0).text.toString().isNotBlank())
        }
    }

    @Test
    fun togglesBetweenDailyTipAndLatestNotificationWhenAccessGranted() {
        val notifFlow = MutableStateFlow<LatestNotification?>(
            LatestNotification("Slack", "Anna", "Har du set PR #91?", 1000L),
        )

        rule.setContent {
            TipCard(
                now = { testDate },
                hasNotificationAccess = { true },
                latestNotificationFlow = notifFlow,
                initialMode = TipCardMode.Tip,
            )
        }

        awaitTip()
        rule.onNodeWithText(context.getString(R.string.tip_today_label)).assertIsDisplayed()
        rule.onNodeWithTag("tipModeToggle")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(DarkIOSize.TouchMin)

        rule.onNodeWithTag("tipModeToggle").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(context.getString(R.string.tip_notification_label)).assertIsDisplayed()
        rule.onNodeWithText("Slack").assertIsDisplayed()
        rule.onNodeWithText("Anna").assertIsDisplayed()
        rule.onNodeWithText("Har du set PR #91?").assertIsDisplayed()

        rule.onNodeWithTag("tipModeToggle").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(context.getString(R.string.tip_today_label)).assertIsDisplayed()
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun showsDanishEmptyStateAndUpdatesLiveWhenNotificationArrives() {
        val notifFlow = MutableStateFlow<LatestNotification?>(null)

        rule.setContent {
            TipCard(
                now = { testDate },
                hasNotificationAccess = { true },
                latestNotificationFlow = notifFlow,
                initialMode = TipCardMode.Notification,
            )
        }

        rule.waitForIdle()
        rule.onNodeWithText(context.getString(R.string.tip_notification_empty)).assertIsDisplayed()

        notifFlow.value = LatestNotification("Signal", "Bo", "Ny besked", 2000L)
        rule.waitForIdle()

        rule.onNodeWithText("Signal").assertIsDisplayed()
        rule.onNodeWithText("Bo").assertIsDisplayed()
        rule.onNodeWithText("Ny besked").assertIsDisplayed()
    }

    @Test
    fun fallsBackSafelyToTipWhenNotificationAccessNotGranted() {
        val notifFlow = MutableStateFlow<LatestNotification?>(
            LatestNotification("Mail", "Hemmelig", "Privat indhold", 1000L),
        )
        var grantCalls = 0

        rule.setContent {
            TipCard(
                now = { testDate },
                hasNotificationAccess = { false },
                latestNotificationFlow = notifFlow,
                initialMode = TipCardMode.Notification,
                onGrantNotificationAccess = { grantCalls++ },
            )
        }

        awaitTip()
        rule.onNodeWithText(context.getString(R.string.tip_today_label)).assertIsDisplayed()
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Hemmelig").assertDoesNotExist()
        rule.onNodeWithText("Privat indhold").assertDoesNotExist()

        rule.onNodeWithTag("tipModeToggle").performClick()
        assertEquals(1, grantCalls)
    }

    @Test
    fun persistsModeInDataStoreWhenInitialModeIsNull() {
        runBlocking { context.darkIoPrefs.setTipShowNotification(false) }
        val notifFlow = MutableStateFlow<LatestNotification?>(
            LatestNotification("Slack", "Anna", "DataStore test", 3000L),
        )

        rule.setContent {
            TipCard(
                now = { testDate },
                hasNotificationAccess = { true },
                latestNotificationFlow = notifFlow,
            )
        }

        rule.waitForIdle()
        rule.onNodeWithText(context.getString(R.string.tip_today_label)).assertIsDisplayed()

        rule.onNodeWithTag("tipModeToggle").performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText(context.getString(R.string.tip_notification_label)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Slack").assertIsDisplayed()
        assertTrue(runBlocking { context.darkIoPrefs.tipShowNotification().first() })

        rule.onNodeWithTag("tipModeToggle").performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasText(context.getString(R.string.tip_today_label))).fetchSemanticsNodes().isNotEmpty()
        }
        assertFalse(runBlocking { context.darkIoPrefs.tipShowNotification().first() })
    }
}
