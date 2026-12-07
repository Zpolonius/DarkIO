package app.darkio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import app.darkio.data.AppEntry
import app.darkio.home.Dock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** UI-tests for [Dock] når `dragAfterLongPress = true` (genvejsrækken i pageren). */
class DockUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val alfa = AppEntry("alfa/A#0", "Alfa")
    private val bravo = AppEntry("bravo/A#0", "Bravo")

    @Test
    fun cancelledDragAfterLongPressDoesNotInvokeMenu() {
        var menuCount = 0
        var launchCount = 0
        rule.setContent {
            Dock(
                slots = listOf(alfa, bravo, null, null),
                onLaunch = { launchCount++ },
                onMenu = { menuCount++ },
                onMove = { _, _ -> },
                tag = "shortcuts",
                dragAfterLongPress = true,
            )
        }
        val node = rule.onNodeWithTag("shortcuts_${alfa.id}")
        node.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1000)
        node.performTouchInput { cancel() }
        rule.waitForIdle()
        assertEquals(0, menuCount)
        assertEquals(0, launchCount)
    }

    @Test
    fun horizontalSwipeInPagerAcrossShortcutDoesNotInvokeMenu() {
        var menuCount = 0
        var launchCount = 0
        rule.setContent {
            val pagerState = rememberPagerState { 2 }
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    if (page == 0) {
                        Dock(
                            slots = listOf(alfa, bravo, null, null),
                            onLaunch = { launchCount++ },
                            onMenu = { menuCount++ },
                            onMove = { _, _ -> },
                            tag = "shortcuts",
                            dragAfterLongPress = true,
                        )
                    }
                }
            }
        }
        rule.onNodeWithTag("shortcuts_${bravo.id}").performTouchInput {
            swipeLeft(startX = centerX, endX = centerX - 600f)
        }
        rule.waitForIdle()
        assertEquals(0, menuCount)
        assertEquals(0, launchCount)
    }

    @Test
    fun cleanLongPressStillInvokesMenu() {
        var menuCount = 0
        var launchCount = 0
        rule.setContent {
            Dock(
                slots = listOf(alfa, bravo, null, null),
                onLaunch = { launchCount++ },
                onMenu = { menuCount++ },
                onMove = { _, _ -> },
                tag = "shortcuts",
                dragAfterLongPress = true,
            )
        }
        rule.onNodeWithTag("shortcuts_${alfa.id}").performTouchInput { longClick() }
        rule.waitForIdle()
        assertEquals(1, menuCount)
        assertEquals(0, launchCount)
    }
}
