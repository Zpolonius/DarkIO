package app.darkio

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.dashboard.AiAppCardData
import app.darkio.dashboard.AiPageData
import app.darkio.dashboard.AiShortcut
import app.darkio.dashboard.BuildPage
import app.darkio.data.AppEntry
import app.darkio.data.darkIoPrefs
import app.darkio.data.splitApps
import app.darkio.home.HomeScreen
import app.darkio.ui.TypewriterPlayed
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * F15, F17, F20: Side 3 ("byg") viser:
 * - Øverst: dagens tip
 * - Nederst: AI-kort for installerede AI-apps (Claude, ChatGPT, Gemini)
 * - Knapper med mindst 44 dp højde og TalkBack-labels som "Ny chat i Claude"
 * - Ingen genvejsrække på side 3
 */
class BuildPageUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val claude = AppEntry("com.anthropic.claude/MainActivity#0", "Claude")
    private val chatgpt = AppEntry("com.openai.chatgpt/MainActivity#0", "ChatGPT")
    private val gemini = AppEntry("com.google.android.apps.bard/MainActivity#0", "Gemini")

    @Test
    fun side3InHomeScreenShowsDailyTipWithoutAiTodayOrShortcutsRow() {
        rule.setContent {
            HomeScreen(
                apps = splitApps(listOf(claude), emptySet()).copy(favoriteSlots = mapOf(claude.id to 0)),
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
        // Skift til side 3 ("byg")
        rule.onNodeWithTag("pageDot2").performClick()
        rule.waitForIdle()

        // Tippet hentes asynkront (DataStore på IO), som Compose ikke venter på.
        rule.waitUntil(10_000) {
            rule.onAllNodesWithTag("tipTodayText", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("// dagens tip").assertIsDisplayed()
        rule.onNodeWithTag("aiTodayCard").assertDoesNotExist()

        // Side 3 har ingen genvejsrække
        // Nabosiderne er forudkomponeret, men skjult for semantikken, så rækken findes ikke her
        rule.onNodeWithTag("shortcuts").assertDoesNotExist()
    }

    @Test
    fun aiCardsDisplayContentFixedOrderAndButtonsWithTalkBack() {
        val s1 = AiShortcut("s1", "com.anthropic.claude", "Ny chat", isDynamic = false, rank = 0)
        val s2 = AiShortcut("s2", "com.anthropic.claude", "Søg", isDynamic = false, rank = 1)
        val g1 = AiShortcut("g1", "com.google.android.apps.bard", "Prompt", isDynamic = false, rank = 0)

        val pageData = AiPageData(
            cards = listOf(
                AiAppCardData(claude, "Projekt Alpha", listOf(s1, s2), 1700000000000L, 25 * 60 * 1000L),
                AiAppCardData(chatgpt, null, emptyList(), 1700000000000L, 10 * 60 * 1000L),
                AiAppCardData(gemini, "Brainstorm", listOf(g1), 0L, 0L),
            ),
            hasUsageAccess = true,
        )

        var launchedApp: AppEntry? = null
        var startedShortcut: Pair<String, String>? = null

        rule.setContent {
            BuildPage(
                apps = listOf(gemini, chatgpt, claude), // Uordnet input
                onLaunch = { launchedApp = it },
                loadData = { pageData },
                onStartShortcut = { pkg, id -> startedShortcut = pkg to id },
            )
        }

        // Tjek rækkefølge og indhold for Claude
        rule.onNodeWithTag("aiAppName_${claude.id}", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Claude").assertIsDisplayed()
        rule.onNodeWithText("Projekt Alpha").assertIsDisplayed()

        // Tjek TalkBack label på Claude genvej
        rule.onNodeWithTag("aiShortcut_s1").assertContentDescriptionEquals("Ny chat i Claude")
        rule.onNodeWithTag("aiShortcut_s2").assertContentDescriptionEquals("Søg i Claude")

        // Tjek ChatGPT uden samtaler
        rule.onNodeWithTag("aiAppName_${chatgpt.id}", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.ai_no_conversations)).assertIsDisplayed()

        // Tjek Gemini
        rule.onNodeWithTag("aiAppName_${gemini.id}", useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Gemini").assertIsDisplayed()
        rule.onNodeWithText("Brainstorm").assertIsDisplayed()

        // Tjek tryk på app-række åbner app
        rule.onNodeWithTag("aiAppRow_${claude.id}").performClick()
        assertEquals(claude, launchedApp)

        // Tjek tryk på genvej åbner genvej
        rule.onNodeWithTag("aiShortcut_s1").performClick()
        assertEquals("com.anthropic.claude" to "s1", startedShortcut)
    }

    @Test
    fun aiCardsAreRightBelowTipAndButtonsAreAtLeast44dp() {
        val s1 = AiShortcut("s1", "com.anthropic.claude", "Ny chat", isDynamic = false, rank = 0)
        val s2 = AiShortcut("s2", "com.anthropic.claude", "Søg", isDynamic = false, rank = 1)

        val pageData = AiPageData(
            cards = listOf(
                AiAppCardData(claude, "Seneste chat", listOf(s1, s2), 1700000000000L, 1000L),
            ),
            hasUsageAccess = true,
        )

        rule.setContent {
            BuildPage(
                apps = listOf(claude),
                loadData = { pageData },
            )
        }

        // AI-kortene ligger lige under tippet, og den ledige plads er nederst (F15, F20)
        val tip = rule.onNodeWithTag("buildTipCard").getUnclippedBoundsInRoot()
        val card = rule.onNodeWithTag("aiCard_${claude.id}").getUnclippedBoundsInRoot()
        assertEquals("afstand fra tip til kort", DarkIOSpace.S2.value, (card.top - tip.bottom).value, 0.5f)

        // Navn og tid deler linje, så kortet fylder mindre
        val name = rule.onNodeWithTag("aiAppName_${claude.id}", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val usage = rule.onNodeWithTag("aiUsage_${claude.id}", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("tiden ($usage) skal stå til højre for navnet ($name)", usage.left >= name.right && usage.top < name.bottom)

        // Knapper mindst 44 dp (DarkIOSize.TouchMin)
        val buttonBounds = rule.onNodeWithTag("aiShortcut_s1").getUnclippedBoundsInRoot()
        assertTrue(
            "Knap højde (${buttonBounds.height.value}) skal være mindst 44 dp",
            buttonBounds.height.value >= 43.9f
        )
    }

    /**
     * Tip og tre AI-kort med to genveje hver må aldrig overlappe. HomeScreen kan ikke få genveje udefra, så først måles,
     * hvor langt ned den lader byg-siden nå (prikker, dock og søgefelt reserveret), og så vises BuildPage i samme højde.
     */
    private fun assertTipAboveAiCards(fontScale: Float) {
        val apps = listOf(claude, chatgpt, gemini)
        val tips = context.resources.getStringArray(R.array.vibe_tips)
        val longest = tips.indices.maxBy { tips[it].length }
        runBlocking {
            context.darkIoPrefs.edit {
                it[stringPreferencesKey("vibe_tip_date")] = LocalDate.now().toString()
                it[stringPreferencesKey("vibe_tip_index")] = longest.toString()
            }
        }
        TypewriterPlayed.resetForTest()
        val cards = apps.map { app ->
            val shortcuts = (1..2).map { AiShortcut("${app.label}$it", app.id.substringBefore('/'), "Ny chat", isDynamic = false, rank = it) }
            AiAppCardData(app, "Seneste chat", shortcuts, 1700000000000L, 1000L)
        }
        var pageHeight by mutableStateOf<Dp?>(null)
        rule.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                val height = pageHeight
                if (height == null) {
                    HomeScreen(
                        apps = splitApps(apps, emptySet()), hintSeen = true, onHintSeen = {}, onLaunch = {},
                        onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
                    )
                } else {
                    Box(Modifier.fillMaxWidth().height(height)) {
                        BuildPage(apps = apps, loadData = { AiPageData(cards, hasUsageAccess = true) })
                    }
                }
            }
        }
        rule.onNodeWithTag("pageDot2").performClick()
        rule.waitForIdle()
        pageHeight = rule.onNodeWithTag("buildPage").getUnclippedBoundsInRoot().bottom
        rule.waitUntil(10_000) {
            rule.onAllNodesWithTag("tipTodayText", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithTag("aiShortcut_Claude1").fetchSemanticsNodes().isNotEmpty()
        }

        rule.mainClock.advanceTimeBy(2_000) // Hele tippet skal være skrevet, før højden måles.
        rule.waitForIdle()

        val tip = rule.onNodeWithTag("buildTipCard").getUnclippedBoundsInRoot()
        val first = rule.onNodeWithTag("aiCard_${claude.id}").getUnclippedBoundsInRoot()
        val last = rule.onNodeWithTag("aiCard_${gemini.id}").getUnclippedBoundsInRoot()
        val button = rule.onNodeWithTag("aiShortcut_Claude1").getUnclippedBoundsInRoot()
        Log.i(
            "Tip102",
            "scale=$fontScale page=$pageHeight tip=${tip.top}..${tip.bottom} first=${first.top} last=${last.bottom} button=${button.height}",
        )
        assertTrue("tip (${tip.bottom}) må ikke overlappe AI-kortene (${first.top})", tip.bottom <= first.top)
        assertTrue("knap lavere end 44 dp: ${button.height}", button.height >= DarkIOSize.TouchMin - 0.5.dp)
        if (fontScale == 1f) {
            val scroll = rule.onNodeWithTag("aiCards").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertEquals("kortene må ikke skulle rulles", 0f, scroll.maxValue())
            assertTrue("sidste kort er skåret af", last.bottom <= pageHeight!! - DarkIOSpace.S6 + 0.5.dp)
        }
    }

    @Test fun tipStaysAboveAiCards() = assertTipAboveAiCards(1f)
    @Test fun tipStaysAboveAiCardsWithLargeFont() = assertTipAboveAiCards(1.3f)
    @Test fun tipStaysAboveAiCardsWithLargestFont() = assertTipAboveAiCards(1.5f)

    @Test
    fun swipeUpOnBuildPageOpensDrawerWhenCardsFit() {
        rule.setContent {
            HomeScreen(
                apps = splitApps(listOf(claude, chatgpt, gemini), emptySet()), hintSeen = true, onHintSeen = {}, onLaunch = {},
                onSetHidden = { _, _ -> }, onSetFavorites = {}, onSetCategory = { _, _ -> }, onAppInfo = {}, onUninstall = {},
            )
        }
        rule.onNodeWithTag("pageDot2").performClick()
        rule.waitForIdle()
        // Start på et kort: det er dér, rulningen ellers ville tage swipet.
        rule.onNodeWithTag("aiCard_${gemini.id}").performTouchInput { swipeUp(startY = centerY, endY = centerY - 900f) }
        rule.onNodeWithTag("drawerGrid").assertIsDisplayed()
    }

    @Test
    fun emptyStateShownWhenNoAiAppsInstalled() {
        rule.setContent {
            BuildPage(
                apps = emptyList(),
            )
        }

        rule.onNodeWithTag("aiEmptyState").assertIsDisplayed()
        rule.onNodeWithText(context.getString(R.string.ai_empty)).assertIsDisplayed()
    }
}
