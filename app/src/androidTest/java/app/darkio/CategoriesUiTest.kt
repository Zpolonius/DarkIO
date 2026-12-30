package app.darkio

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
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
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.darkio.data.AppEntry
import app.darkio.data.Category
import app.darkio.data.DEFAULT_CATEGORIES
import app.darkio.data.movedCategories
import app.darkio.data.splitApps
import app.darkio.data.withCustomCategories
import app.darkio.drawer.AppDrawer
import app.darkio.home.HomeScreen
import app.darkio.ui.theme.DarkIOSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** F8, F13: Indstillinger → Kategorier, og at ændringerne slår igennem i skuffen og app-menuen. */
class CategoriesUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val installed = listOf(AppEntry("a/A#0", "Alfa", category = "spil"), AppEntry("b/B#0", "Bravo"))
    private var categories by mutableStateOf(DEFAULT_CATEGORIES)
    private var custom by mutableStateOf(emptyMap<String, String>())
    private var homeSignal by mutableIntStateOf(0)
    private var nextId = 0

    private fun text(res: Int, vararg args: Any) = context.getString(res, *args)

    /** Samme funktioner, som AppRepository og Room bruger. */
    private var hostView: View? = null

    private fun show() = rule.setContent {
        hostView = LocalView.current
        HomeScreen(
            apps = splitApps(withCustomCategories(installed, custom, categories), emptySet()).copy(categories = categories),
            hintSeen = true,
            onHintSeen = {},
            onLaunch = {},
            onSetHidden = { _, _ -> },
            onSetFavorites = {},
            onSetCategory = { app, id -> custom = custom + (app.id to id) },
            onAppInfo = {},
            onUninstall = {},
            homeSignal = homeSignal,
            onAddCategory = { categories = categories + Category("egen${nextId++}", it, categories.size) },
            onRenameCategory = { id, name -> categories = categories.map { if (it.id == id) it.copy(name = name) else it } },
            onDeleteCategory = { id -> categories = categories.filter { it.id != id } },
            onMoveCategory = { id, up -> categories = movedCategories(categories, id, up) },
        )
    }

    private fun openCategories() {
        rule.onNodeWithTag("homePager").performTouchInput { longClick(Offset(10.dp.toPx(), height / 2f)) }
        rule.onNodeWithTag("link_categories").performScrollTo().performClick()
        rule.onNodeWithTag("categories").assertIsDisplayed()
    }

    private fun back() {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        rule.waitForIdle()
    }

    /** Hjem-knappen i stedet for Tilbage, som tastaturet ellers kan æde. */
    private fun openDrawer() {
        rule.runOnIdle { homeSignal++ }
        rule.onNodeWithTag("homePager").performTouchInput { swipeUp() }
    }

    private fun tap(tag: String) = rule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun typeAndSave(name: String) {
        rule.onNodeWithTag("categoryName").performTextReplacement(name)
        rule.onNodeWithTag("categoryName").performImeAction()
    }

    @Test
    fun renameShowsInBarHeaderAndMenuAndKeepsTheApps() {
        show()
        openCategories()
        tap("categoryRename_spil")
        typeAndSave("  Leg  ")
        rule.onNodeWithTag("categoryName").assertDoesNotExist()
        assertEquals("Leg", categories[1].name)
        openDrawer()
        rule.onNodeWithContentDescription("Leg").performClick()
        rule.onNodeWithText(text(R.string.drawer_header, "leg", 1)).assertIsDisplayed()
        rule.onNodeWithText("Alfa").assertIsDisplayed().performTouchInput { longClick() }
        rule.onNodeWithTag("menuMoveCategory").performClick()
        rule.onNodeWithTag("menuCategory_spil").assertIsDisplayed()
        rule.onNodeWithText("Leg").assertExists()
    }

    @Test
    fun newCategoryIsValidatedAndCanReceiveApps() {
        show()
        openCategories()
        tap("categoryAdd")
        listOf(
            "   " to R.string.category_error_empty,
            "a".repeat(21) to R.string.category_error_long,
            "alle" to R.string.category_error_taken,
            "SPIL" to R.string.category_error_taken,
        ).forEach { (name, error) ->
            typeAndSave(name)
            rule.onNodeWithText(text(error)).assertExists()
        }
        assertEquals(DEFAULT_CATEGORIES, categories)
        typeAndSave("Musik")
        assertEquals("Musik", categories.last().name)
        openDrawer()
        rule.onNodeWithText("Bravo").performTouchInput { longClick() }
        rule.onNodeWithTag("menuMoveCategory").performClick()
        rule.onNodeWithTag("menuCategory_egen0").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Musik").performScrollTo().performClick().assertIsSelected()
        rule.onNodeWithText(text(R.string.drawer_header, "musik", 1)).assertIsDisplayed()
        rule.onNodeWithText("Bravo").assertIsDisplayed()
        rule.onNodeWithText("Alfa").assertDoesNotExist()
    }

    @Test
    fun deleteAsksWithTheNumberOfAppsAndMovesThemBack() {
        categories = DEFAULT_CATEGORIES + Category("egen", "Musik", 6)
        custom = mapOf("b/B#0" to "egen")
        show()
        openCategories()
        rule.onNodeWithTag("categoryDelete_andet").assertDoesNotExist()
        rule.onNodeWithTag("categoryDelete_alle").assertDoesNotExist()
        tap("categoryDelete_egen")
        rule.onNodeWithText(context.resources.getQuantityString(R.plurals.category_delete_desc, 1, 1, text(R.string.category_other))).assertIsDisplayed()
        rule.onNodeWithTag("cancelDelete").performClick()
        assertEquals(7, categories.size)
        tap("categoryDelete_egen")
        rule.onNodeWithTag("confirmDelete").performClick()
        rule.onNodeWithTag("deleteCategorySheet").assertDoesNotExist()
        assertEquals(DEFAULT_CATEGORIES, categories)
        openDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_other)).performClick()
        rule.onNodeWithText("Bravo").assertIsDisplayed()
    }

    /** Tastaturet dækkede før både knapper og fejltekst. */
    @Test
    fun editorAndErrorAreAboveTheKeyboard() {
        show()
        openCategories()
        tap("categoryAdd")
        assertAboveKeyboard("categorySave")
        typeAndSave("Spil")
        assertAboveKeyboard("categoryError")
        assertAboveKeyboard("categorySave")
    }

    private fun assertAboveKeyboard(tag: String) = rule.waitUntil("$tag skal ses over tastaturet", 10_000) {
        val keyboard = ViewCompat.getRootWindowInsets(hostView!!)?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
        val node = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().singleOrNull()
        // boundsInRoot er klippet af listen, så hele højden skal være synlig.
        node != null && keyboard > 0 && node.boundsInRoot.height >= node.size.height - 1 && node.boundsInRoot.bottom <= hostView!!.height - keyboard
    }

    @Test
    fun upAndDownReorderTheBarAndHaveLabelsAndTouchTargets() {
        show()
        openCategories()
        rule.onNodeWithTag("categoryUp_social").assertIsNotEnabled()
        rule.onNodeWithTag("categoryDown_andet").performScrollTo().assertIsNotEnabled()
        listOf("categoryUp_spil", "categoryDown_spil", "categoryRename_spil", "categoryDelete_spil").forEach {
            rule.onNodeWithTag(it).performScrollTo().assertHeightIsAtLeast(DarkIOSize.TouchMin).assertWidthIsAtLeast(DarkIOSize.TouchMin)
        }
        val spil = text(R.string.category_game)
        rule.onNodeWithContentDescription(text(R.string.category_move_down, spil)).assertExists()
        rule.onNodeWithContentDescription(text(R.string.category_move_up, spil)).performScrollTo().assertIsEnabled().performClick()
        assertEquals(listOf("spil", "social"), categories.take(2).map { it.id })
        openDrawer()
        fun left(res: Int) = rule.onNodeWithContentDescription(text(res)).fetchSemanticsNode().boundsInRoot.left
        assertTrue(left(R.string.category_all) < left(R.string.category_game))
        assertTrue(left(R.string.category_game) < left(R.string.category_social))
    }

    @Test
    fun backAndHomeButtonLeaveTheScreen() {
        show()
        openCategories()
        back()
        rule.onNodeWithTag("categories").assertDoesNotExist()
        rule.onNodeWithText(text(R.string.settings_title)).assertExists()
        rule.onNodeWithTag("link_categories").performScrollTo().performClick()
        rule.runOnIdle { homeSignal++ }
        rule.onNodeWithTag("categories").assertDoesNotExist()
        rule.onNodeWithTag("homePager").assertIsDisplayed()
    }

    private fun showDrawer() = rule.setContent {
        AppDrawer(apps = withCustomCategories(installed, custom, categories), onLaunch = {}, onMenu = {}, onDismiss = {}, categories = categories)
    }

    @Test
    fun manyCategoriesScrollTheBarSideways() {
        categories = DEFAULT_CATEGORIES + (1..10).map { Category("egen$it", "Egen $it", 5 + it) }
        showDrawer()
        rule.onNodeWithContentDescription("Egen 10").performScrollTo().performClick()
            .assertIsSelected().assertIsDisplayed()
            .assertHeightIsAtLeast(DarkIOSize.TouchTarget).assertWidthIsAtLeast(DarkIOSize.TouchTarget)
    }

    @Test
    fun deletingTheSelectedCategoryShowsAll() {
        showDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_game)).performClick()
        rule.onNodeWithText("Bravo").assertDoesNotExist()
        rule.runOnIdle { categories = categories.filter { it.id != "spil" } }
        rule.onNodeWithContentDescription(text(R.string.category_all)).assertIsSelected()
        rule.onNodeWithText(text(R.string.drawer_header, "alle", 2)).assertIsDisplayed()
    }

    @Test
    fun noDefaultCategoriesAreShownBeforeTheListIsLoaded() {
        categories = emptyList()
        showDrawer()
        rule.onNodeWithContentDescription(text(R.string.category_all)).assertIsDisplayed()
        rule.onNodeWithContentDescription(text(R.string.category_social)).assertDoesNotExist()
    }
}
