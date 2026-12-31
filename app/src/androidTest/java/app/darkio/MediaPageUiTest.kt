package app.darkio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.session.MediaController
import android.media.session.MediaSession
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTopPositionInRootIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.height
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppEntry
import app.darkio.data.MediaNow
import app.darkio.data.NowPlaying
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** F25, F15: medier-siden med Spiller nu og brugerens egne medie-apps. */
class MediaPageUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val alfa = AppEntry("alfa/A#0", "Alfa")
    private val bravo = AppEntry("bravo/B#0", "Bravo")
    private val installed = listOf(alfa, bravo)
    private var media by mutableStateOf(emptyList<String>())
    private var launched = emptyList<String>()
    private var grantTaps = 0

    private var receiver: BroadcastReceiver? = null
    private var session: MediaSession? = null
    private val sent = AtomicInteger()

    @After
    fun tearDown() {
        receiver?.let(context::unregisterReceiver)
        session?.release()
    }

    /** Controlleren til en rigtig medie-session, hvis sessionActivity tæller sine afsendelser i [sent]. */
    private fun controller(): MediaController {
        val action = "app.darkio.test.MEDIA_TAP"
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                sent.incrementAndGet()
            }
        }.also { context.registerReceiver(it, IntentFilter(action), Context.RECEIVER_NOT_EXPORTED) }
        val activity = PendingIntent.getBroadcast(context, 0, Intent(action).setPackage(context.packageName), PendingIntent.FLAG_IMMUTABLE)
        return MediaSession(context, "test").also { session = it; it.setSessionActivity(activity) }.controller
    }

    private fun show(now: NowPlaying, controller: MediaController? = null) {
        rule.setContent {
            HomeScreen(
                apps = splitApps(installed, emptySet()).copy(mediaApps = media.mapNotNull { id -> installed.firstOrNull { it.id == id } }),
                hintSeen = true,
                onHintSeen = {}, onLaunch = { launched = launched + it.id }, onSetHidden = { _, _ -> }, onSetFavorites = {},
                onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                onToggleMedia = { app, add -> media = if (add) media + app.id else media - app.id },
                mediaOverride = MediaNow(now, controller),
                onGrantMediaAccess = { grantTaps++ },
            )
        }
    }

    private fun swipeToMedia() = repeat(3) {
        rule.onNodeWithTag("homePager").performTouchInput { swipeLeft() }
        rule.waitForIdle()
    }

    private fun assertBelowMiddle(tag: String) {
        val middle = rule.onRoot().getUnclippedBoundsInRoot().height / 2
        val top: Dp = rule.onNodeWithTag(tag).getUnclippedBoundsInRoot().top
        assertTrue("$tag (top $top) skal ligge under skærmens midte ($middle)", top >= middle)
    }

    @Test
    fun swipeReachesMediaPageWithEmptyHintAndDiscreetGrantButton() {
        show(NowPlaying.NoAccess)
        swipeToMedia()
        rule.onNodeWithTag("page3").assertDoesNotExist()
        rule.onNodeWithText(context.getString(R.string.page_media)).assertDoesNotExist()
        rule.onNodeWithTag("mediaCard").assertTopPositionInRootIsEqualTo(DarkIOSpace.TopInset).assertHasNoClickAction()
        rule.onNodeWithTag("pageDot3").assertIsSelected().assertContentDescriptionEquals(context.getString(R.string.page_media))
        rule.onNodeWithTag("mediaEmptyHint").assertIsDisplayed()
        rule.onNodeWithTag("shortcuts").assertIsDisplayed()
        listOf("mediaAdd", "mediaGrant").forEach { assertBelowMiddle(it) }
        assertTrue(rule.onNodeWithTag("mediaGrant").getUnclippedBoundsInRoot().height >= DarkIOSize.TouchMin)
        rule.onNodeWithTag("mediaGrant").performClick()
        assertEquals(1, grantTaps)
    }

    @Test
    fun addAppFromPickerAndMenuLaunchItAndRemoveItAgain() {
        show(NowPlaying.Idle)
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mediaIdle").assertIsDisplayed()
        rule.onNodeWithTag("mediaCard").assertHasNoClickAction()
        // Tilføj fra siden: knappen åbner app-listen, et tryk vælger appen.
        rule.onNodeWithTag("mediaAdd").performClick()
        rule.onNodeWithTag("mediaPicker").assertIsDisplayed()
        rule.onNodeWithText("Alfa").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mediaPicker").assertDoesNotExist()
        rule.onNodeWithTag("mediaApp_${alfa.id}").assertIsDisplayed()
        rule.onNodeWithTag("mediaEmptyHint").assertDoesNotExist()
        assertBelowMiddle("mediaApp_${alfa.id}")
        rule.onNodeWithTag("mediaApp_${alfa.id}").performClick()
        assertEquals(listOf(alfa.id), launched)
        // Tilføj via app-menuen fra skuffen.
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        rule.onNodeWithText("Bravo").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.menu_media)).performClick()
        rule.onNodeWithTag("appMenu").assertDoesNotExist()
        rule.onNodeWithTag("drawerGrip").performTouchInput { swipe(Offset(width / 2f, height / 2f), Offset(width / 2f, height / 2f + 200f)) }
        rule.waitForIdle()
        rule.onNodeWithTag("mediaApp_${bravo.id}").assertIsDisplayed()
        // Fjern fra siden: langt tryk åbner menuen, som nu tilbyder at fjerne.
        rule.onNodeWithTag("mediaApp_${alfa.id}").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.menu_unmedia)).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mediaApp_${alfa.id}").assertDoesNotExist()
        rule.onNodeWithTag("mediaApp_${bravo.id}").assertIsDisplayed()
        assertEquals(listOf(bravo.id), media)
    }

    @Test
    fun playingCardShowsTextAndHasThumbReachableControls() {
        show(NowPlaying.Playing("Hvidt støj", "Podcast Dansk", "Spotify", isPlaying = true))
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Hvidt støj").assertIsDisplayed()
        rule.onNodeWithText("Podcast Dansk · Spotify").assertIsDisplayed()
        rule.onNodeWithTag("mediaPrev").assertContentDescriptionEquals(context.getString(R.string.media_previous))
        rule.onNodeWithTag("mediaPlayPause").assertContentDescriptionEquals(context.getString(R.string.media_pause))
        rule.onNodeWithTag("mediaNext").assertContentDescriptionEquals(context.getString(R.string.media_next))
        listOf("mediaPrev", "mediaPlayPause", "mediaNext", "mediaAdd").forEach { assertBelowMiddle(it) }
        listOf("mediaPrev", "mediaPlayPause", "mediaNext").forEach {
            rule.onNodeWithTag(it).assertHeightIsAtLeast(DarkIOSize.TouchTarget).assertWidthIsAtLeast(DarkIOSize.TouchTarget)
        }
        // Knapperne fylder kun 60 % af indholdets bredde og står midt på siden.
        val content = rule.onNodeWithTag("mediaApps").getUnclippedBoundsInRoot()
        val left = rule.onNodeWithTag("mediaPrev").getUnclippedBoundsInRoot().left
        val right = rule.onNodeWithTag("mediaNext").getUnclippedBoundsInRoot().right
        assertEquals(0.6f, (right - left) / (content.right - content.left), 0.01f)
        assertEquals((content.left + content.right).value / 2, (left + right).value / 2, 1f)
    }

    @Test
    fun tapOnPlayingCardSendsTheSessionActivity() {
        show(NowPlaying.Playing("Hvidt støj", "Podcast Dansk", "Spotify", isPlaying = false), controller())
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("mediaPlayPause").assertContentDescriptionEquals(context.getString(R.string.media_play))
        val card = rule.onNodeWithTag("mediaCard")
        card.assertHeightIsAtLeast(DarkIOSize.TouchMin)
        val config = card.fetchSemanticsNode().config
        assertEquals(Role.Button, config[SemanticsProperties.Role])
        assertEquals(context.getString(R.string.media_open, "Spotify"), config[SemanticsActions.OnClick].label)
        card.assert(hasText("Hvidt støj") and hasText("Podcast Dansk · Spotify"))

        card.performClick()
        rule.waitUntil(10_000) { sent.get() == 1 }
    }

    @Test
    fun swipeAndLongPressOnPlayingCardStillReachHome() {
        show(NowPlaying.Playing("Hvidt støj", "Podcast Dansk", "Spotify", isPlaying = true), controller())
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("mediaCard").performTouchInput { swipeRight() }
        rule.waitForIdle()
        rule.onNodeWithTag("page2").assertIsDisplayed()
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()

        rule.onNodeWithTag("mediaCard").performTouchInput { longClick() }
        rule.onNodeWithText(context.getString(R.string.settings_title)).assertIsDisplayed()
        assertEquals(0, sent.get())
    }
}
