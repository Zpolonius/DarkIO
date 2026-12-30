package app.darkio

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.KeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.NotificationCard
import app.darkio.dashboard.TipCard
import app.darkio.data.AppEntry
import app.darkio.data.LatestNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.data.NotificationTarget
import app.darkio.data.darkIoPrefs
import app.darkio.data.getOrChooseDailyTip
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.TypewriterPlayed
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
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

/** F17, F20: dagens tip-kort og notifikationskortet på side 1. */
class TipCardUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testDate = LocalDate.of(2026, 12, 7)

    @Before
    fun setUp() {
        TypewriterPlayed.resetForTest()
        LatestNotificationStore.clear()
    }

    @After
    fun tearDown() {
        LatestNotificationStore.clear()
        LatestNotificationStore.canceller = null
        receiver?.let(context::unregisterReceiver)
    }

    private var receiver: BroadcastReceiver? = null
    private val sent = AtomicInteger()
    private val cancelled = mutableListOf<String>()

    /** En rigtig contentIntent, der tæller sine afsendelser i [sent]; fjernede nøgler samles i [cancelled]. */
    private fun contentIntent(): PendingIntent {
        val action = "app.darkio.test.NOTIFICATION_TAP"
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                sent.incrementAndGet()
            }
        }.also { context.registerReceiver(it, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED) }
        LatestNotificationStore.canceller = { synchronized(cancelled) { cancelled += it } }
        return PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
    }

    private fun notification(intent: PendingIntent?, postTime: Long) = LatestNotification(
        "Signal", "Bo", longText, postTime,
        NotificationTarget("findes.ikke", "nøgle", contentIntent = intent, autoCancel = true),
    )

    @Test
    fun tapOnCardSendsTheNotificationAlsoWhileTyping() {
        val flow = MutableStateFlow<LatestNotification?>(notification(contentIntent(), 6L))
        rule.mainClock.autoAdvance = false
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow) }
        rule.mainClock.advanceTimeByFrame()

        // Midt på den tekst, der stadig skrives.
        rule.onNodeWithTag("tipNotificationText", useUnmergedTree = true).performTouchInput { click() }
        assertFalse(TypewriterPlayed.hasPlayed("notification:6"))
        rule.waitUntil(10_000) { sent.get() == 1 && synchronized(cancelled) { cancelled == listOf("nøgle") } }

        rule.mainClock.advanceTimeBy(3_000)
        rule.onNodeWithTag("tipNotificationApp", useUnmergedTree = true).performTouchInput { click() }
        rule.waitUntil(10_000) { sent.get() == 2 }
    }

    @Test
    fun cancelledIntentForAMissingAppDoesNothing() {
        val intent = contentIntent().apply { cancel() }
        val flow = MutableStateFlow<LatestNotification?>(notification(intent, 7L))
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow) }

        rule.onNodeWithTag("card_Tip").performClick()
        rule.waitForIdle()
        Thread.sleep(500) // Trykket behandles på IO, som Compose ikke venter på.
        assertEquals(0, sent.get())
        assertTrue(synchronized(cancelled) { cancelled.isEmpty() })
        rule.onNodeWithTag("card_Tip").assertIsDisplayed()
    }

    @Test
    fun cardIsALabelledButtonAndKeepsItsContentAndLongPress() {
        var longClicks = 0
        val flow = MutableStateFlow<LatestNotification?>(LatestNotification("Signal", "Bo", "Ny besked", 8L))
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow, onLongClick = { longClicks++ }) }

        val card = rule.onNodeWithTag("card_Tip")
        card.assertHeightIsAtLeast(DarkIOSize.TouchMin)
        val config = card.fetchSemanticsNode().config
        assertEquals(Role.Button, config[SemanticsProperties.Role])
        assertEquals(context.getString(R.string.notification_open, "Signal"), config[SemanticsActions.OnClick].label)
        card.assert(hasText("Signal") and hasText("Bo") and hasContentDescription("Ny besked"))

        card.performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(1, longClicks)
    }

    /** Kortet henter dagens tip asynkront (DataStore på IO), som Compose ikke venter på. */
    private fun awaitTip() = rule.waitUntil(10_000) {
        rule.onAllNodesWithTag("tipTodayText", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun showHome() {
        val alfa = AppEntry("alfa/A#0", "Alfa")
        rule.setContent {
            HomeScreen(
                apps = splitApps(listOf(alfa), emptySet()),
                hintSeen = true,
                onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {},
                onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                interruptionFilterProvider = { NotificationManager.INTERRUPTION_FILTER_ALL },
            )
        }
    }

    @Test
    fun swipeAndLongPressOnTheCardStillReachHome() {
        LatestNotificationStore.update(notification(contentIntent(), 9L))
        showHome()
        rule.onNodeWithTag("card_Tip").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNodeWithTag("page1").assertIsDisplayed()
        rule.onNodeWithTag("pageDot0").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("card_Tip").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.settings_title)).assertIsDisplayed()
        assertEquals(0, sent.get())
    }

    @Test
    fun showsDailyTipAndCopiesOnLongClick() {
        rule.setContent { TipCard(Modifier.testTag("tip"), now = { testDate }) }

        awaitTip()
        rule.onNodeWithText("// dagens tip").assertIsDisplayed()
        rule.onNodeWithTag("tipModeToggle").assertDoesNotExist()

        // Mens skrivemaskinen skriver (max 1,5 s, F19), tager dens tryk-lytter berøringen; kopiér først bagefter.
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.autoAdvance = true
        val before = rule.onNodeWithTag("tip").getUnclippedBoundsInRoot()
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("// ${context.getString(R.string.tip_copied)}_").assertIsDisplayed()
        // "kopieret" står i overskriftslinjen, så kortet må ikke vokse.
        rule.onNodeWithText("// dagens tip").assertDoesNotExist()
        assertEquals(before, rule.onNodeWithTag("tip").getUnclippedBoundsInRoot())

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = clipboard.primaryClip
            assertNotNull("Udklipsholder må ikke være tom", clip)
            assertTrue(clip!!.itemCount > 0)
            assertTrue(clip.getItemAt(0).text.toString().isNotBlank())
        }
    }

    @Test
    fun tipIsNotTypedOnThePrebuiltBuildPageBeforeItIsShown() {
        val dateKey = stringPreferencesKey("vibe_tip_date")
        runBlocking { context.darkIoPrefs.edit { it.remove(dateKey) } }
        showHome()
        rule.onNodeWithTag("pageDot1").performClick()
        // Byg-siden bygges på forhånd som nabo; datoen i DataStore viser, at dens kort har hentet tippet.
        rule.waitUntil(10_000) { runBlocking { dateKey in context.darkIoPrefs.data.first() } }
        Thread.sleep(500) // Hentningen skal nå tilbage til main-tråden.
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3_000) // Mere end skrivemaskinens 1,5 s (F19).

        val tips = context.resources.getStringArray(R.array.vibe_tips).toList()
        val tip = tips[runBlocking { getOrChooseDailyTip(context.darkIoPrefs, tips) }]
        assertFalse("tippet er skrevet, mens siden var skjult", TypewriterPlayed.hasPlayed(tip))

        rule.onNodeWithTag("pageDot2").performClick()
        // Uret spoles frem i ryk; ét tegn pr. ventende frame er for langsomt på en træg emulator.
        rule.waitUntil(10_000) {
            rule.mainClock.advanceTimeBy(500)
            TypewriterPlayed.hasPlayed(tip)
        }
        rule.onNodeWithTag("tipTodayText", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun page1HasNoCardWithoutNotificationAndFollowsTheStore() {
        showHome()
        rule.waitForIdle()
        rule.onNodeWithTag("card_Clock").assertIsDisplayed()
        rule.onNodeWithTag("card_Tip").assertDoesNotExist()
        rule.onNodeWithText("// dagens tip").assertDoesNotExist()

        LatestNotificationStore.update(LatestNotification("Signal", "Bo", "Ny besked", 2000L))
        rule.waitForIdle()
        rule.onNodeWithTag("card_Tip").assertIsDisplayed()
        rule.onNodeWithText("Bo").assertIsDisplayed()
        rule.onNodeWithContentDescription("Ny besked").assertIsDisplayed()

        LatestNotificationStore.clear()
        rule.waitForIdle()
        rule.onNodeWithTag("card_Tip").assertDoesNotExist()
    }

    @Test
    fun page1CardStartsWithFullAppNameAndHasNoHeaderOrToggle() {
        LatestNotificationStore.update(LatestNotification("Messenger", "Anna", "Hej", 1000L))
        rule.mainClock.autoAdvance = false // Skrivemaskine-effekt ville vise et ufuldstændigt navn.
        showHome()
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("tipNotificationApp", useUnmergedTree = true).assertTextEquals("Messenger")
        rule.onNodeWithTag("tipModeToggle").assertDoesNotExist()
        rule.onNodeWithText("// seneste notifikation").assertDoesNotExist()

        val inCard = hasAnyAncestor(hasTestTag("card_Tip")) or hasTestTag("card_Tip")
        val first = rule.onAllNodes(inCard and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes().minBy { it.boundsInRoot.top }
        assertEquals("Messenger", first.config[SemanticsProperties.Text].joinToString { it.text })

        // Ingen overskriftslinje: appnavnet ligger lige under kortets indre margen.
        val card = rule.onNodeWithTag("card_Tip").getUnclippedBoundsInRoot()
        val name = rule.onNodeWithTag("tipNotificationApp", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("appnavn skal stå øverst: ${name.top - card.top}", name.top - card.top <= DarkIOSpace.S3 + 1.dp)
    }

    @Test
    fun longAppNameIsEllipsizedButKeepsStaticCursorHiddenFromTalkBack() {
        val name = "Et meget langt appnavn ".repeat(10)
        val flow = MutableStateFlow<LatestNotification?>(LatestNotification(name, "Bo", "Hej", 1L))
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow) }

        val card = rule.onNodeWithTag("card_Tip").getUnclippedBoundsInRoot()
        val app = rule.onNodeWithTag("tipNotificationApp", useUnmergedTree = true)
        app.assertTextEquals(name) // TalkBack får navnet uden "_".
        val cursor = rule.onNodeWithTag("tipNotificationCursor", useUnmergedTree = true)
        cursor.assertIsDisplayed()
            .assertTextEquals("_")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
        val bounds = cursor.getUnclippedBoundsInRoot()
        assertTrue(bounds.right - bounds.left > 0.dp)
        assertTrue(bounds.left >= app.getUnclippedBoundsInRoot().right - 1.dp)
        assertTrue(bounds.right <= card.right)
    }

    private val longText = "Vi ses klokken otte ved stationen, husk billetterne. ".repeat(6)

    private fun height() = rule.onNodeWithTag("card_Tip").getUnclippedBoundsInRoot().let { it.bottom - it.top }

    @Test
    fun notificationTextIsTypedOncePerNotificationWithoutMovingTheCard() {
        val flow = MutableStateFlow<LatestNotification?>(LatestNotification("Signal", "Bo", longText, 1L))
        rule.mainClock.autoAdvance = false
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow) }
        rule.mainClock.advanceTimeByFrame()

        rule.onNodeWithTag("tipNotificationApp", useUnmergedTree = true).assertTextEquals("Signal")
        rule.onNodeWithTag("tipNotificationTitle", useUnmergedTree = true).assertTextEquals("Bo")
        rule.onNodeWithContentDescription(longText).assertExists() // TalkBack får hele teksten straks.
        assertFalse(TypewriterPlayed.hasPlayed("notification:1"))
        val typingHeight = height()

        rule.mainClock.advanceTimeBy(3_000)
        assertTrue(TypewriterPlayed.hasPlayed("notification:1"))
        assertEquals(typingHeight, height())
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithTag("tipNotificationText", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(2, layouts.first().lineCount)
        assertTrue("lang tekst skal ende i ellipse", layouts.first().isLineEllipsized(1))

        // Samme notifikation igen (fx kortet bygges på ny) skrives ikke forfra.
        flow.value = null
        rule.mainClock.advanceTimeBy(100)
        flow.value = LatestNotification("Signal", "Bo", longText, 1L)
        rule.mainClock.advanceTimeBy(100)
        assertEquals(typingHeight, height())
        assertTrue(shownText().startsWith(longText))

        flow.value = LatestNotification("Signal", "Bo", longText, 2L)
        rule.mainClock.advanceTimeBy(100)
        assertFalse(shownText().startsWith(longText))
        rule.mainClock.advanceTimeBy(3_000)
        assertTrue(TypewriterPlayed.hasPlayed("notification:2"))
    }

    private fun shownText() = rule.onNodeWithTag("tipNotificationText", useUnmergedTree = true)
        .fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { it.text }

    @Test
    fun titleIsTypedWhenThereIsNoText() {
        val flow = MutableStateFlow<LatestNotification?>(LatestNotification("Signal", "Ubesvaret opkald", "", 3L))
        rule.mainClock.autoAdvance = false
        rule.setContent { NotificationCard(Modifier.testTag("card_Tip"), flow) }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithContentDescription("Ubesvaret opkald").assertExists()
        assertFalse(TypewriterPlayed.hasPlayed("notification:3"))
        rule.mainClock.advanceTimeBy(3_000)
        assertTrue(TypewriterPlayed.hasPlayed("notification:3"))
    }

    @Test
    fun notificationIsNotTypedWhilePage1IsHidden() {
        showHome()
        rule.onNodeWithTag("pageDot1").performClick()
        rule.waitForIdle()
        LatestNotificationStore.update(LatestNotification("Signal", "Bo", "Ny besked", 4L))
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3_000)
        assertFalse(TypewriterPlayed.hasPlayed("notification:4"))

        rule.onNodeWithTag("pageDot0").performClick()
        rule.waitUntil(10_000) {
            rule.mainClock.advanceTimeBy(500)
            TypewriterPlayed.hasPlayed("notification:4")
        }
    }

    @Test
    fun notificationIsNotTypedBehindTheDrawer() {
        showHome()
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
        LatestNotificationStore.update(LatestNotification("Signal", "Bo", "Ny besked", 5L))
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(3_000)
        assertFalse(TypewriterPlayed.hasPlayed("notification:5"))

        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitUntil(10_000) {
            rule.mainClock.advanceTimeBy(500)
            TypewriterPlayed.hasPlayed("notification:5")
        }
    }
}
