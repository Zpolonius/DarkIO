package app.darkio

import android.view.ViewGroup
import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.darkio.data.AppEntry
import app.darkio.data.AppLists
import app.darkio.data.MediaNow
import app.darkio.data.NowPlaying
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** F7, F9, F15: med tastaturet oppe sidder skuffen (og medie-vælgeren) lige over det og under statuslinjen. */
class DrawerImeUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val apps = (1..200).map { AppEntry("id$it", "App %03d".format(it)) }

    /**
     * Tastaturet kan ikke åbnes pålideligt i instrumentering, så insets for statuslinje (top) og tastatur (bund)
     * sendes direkte til Compose-viewet. Ingen rigtig IME-animation eller fokus testes.
     */
    private fun setInsets(statusPx: Int, imePx: Int) {
        val view = rule.activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        rule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
                .setVisible(WindowInsetsCompat.Type.ime(), imePx > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        rule.waitForIdle()
    }

    /** Kategori-baren ligger højst 8 dp over tastaturet, skuffen under statuslinjen; uden tastatur gælder de 70 % og F15. */
    private fun assertAboveKeyboard(drawerTag: String?) {
        val density = rule.density.density
        val rootHeight = rule.onRoot().fetchSemanticsNode().boundsInRoot.height
        val status = 100
        val ime = (rootHeight * 0.45f).toInt()
        setInsets(status, ime)
        val keyboardTop = rootHeight - ime
        val bar = rule.onNodeWithTag("categoryBar").fetchSemanticsNode().boundsInRoot
        val grip = rule.onNodeWithTag("drawerGrip").fetchSemanticsNode().boundsInRoot
        val drawerTop = drawerTag?.let { rule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot.top } ?: grip.top
        val gap = keyboardTop - bar.bottom
        val msgs = mutableListOf<String>()
        if (gap < -1f || gap > 8 * density) msgs += "tastaturhul: kategori-bar bund ${bar.bottom}, tastatur top $keyboardTop, hul $gap px (maks ${8 * density})"
        if (grip.top < status || drawerTop < status) msgs += "statuslinje: håndtag top ${grip.top}, skuffe top $drawerTop, statuslinje $status"
        assertTrue(msgs.joinToString("; "), msgs.isEmpty())
        setInsets(0, 0)
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val categoryBar = rule.onNodeWithTag("categoryBar").fetchSemanticsNode().boundsInRoot
        assertTrue("kategori-baren ligger over midten: $categoryBar", categoryBar.top >= root.center.y)
        val grip0 = rule.onNodeWithTag("drawerGrip").fetchSemanticsNode().boundsInRoot
        assertTrue("skuffen er højere end 70 %: $grip0", grip0.top >= root.height * (1f - DarkIOSize.DrawerMaxFraction) - 1f)
    }

    @Test
    fun drawerSitsAboveKeyboardAndBelowStatusBar() {
        rule.setContent {
            HomeScreen(apps = AppLists(apps, emptyList()), hintSeen = true, onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {})
        }
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
        assertAboveKeyboard(null)
    }

    @Test
    fun mediaPickerSitsAboveKeyboardAndBelowStatusBar() {
        rule.setContent {
            HomeScreen(apps = AppLists(apps, emptyList()), hintSeen = true, onHintSeen = {}, onLaunch = {}, onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {}, onToggleMedia = { _, _ -> }, mediaOverride = MediaNow(NowPlaying.Idle), onGrantMediaAccess = {})
        }
        rule.onNodeWithTag("pageDot3").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("mediaAdd").performClick()
        rule.onNodeWithTag("mediaPicker").assertIsDisplayed()
        assertAboveKeyboard("mediaPicker")
    }

    /**
     * Rod-årsagen til hullet over tastaturet: uden angivet tilstand panorerer systemet (hjemmevinduet viser baggrunden)
     * vinduet op, oven i Compose' imePadding. Med adjustNothing leverer systemet kun IME-insets, og Compose placerer selv.
     */
    @Test
    fun mainActivityLetsComposeHandleKeyboardInsteadOfSystemPanning() {
        val declared = InstrumentationRegistry.getInstrumentation().targetContext.packageManager
            .getActivityInfo(android.content.ComponentName("app.darkio", "app.darkio.MainActivity"), 0).softInputMode
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING, declared and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING, it.window.attributes.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST)
            }
        }
    }
}
