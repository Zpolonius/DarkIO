package app.darkio

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performTouchInput

/**
 * Langt tryk uden træk på en dock-/genvejsknap: detectDragGesturesAfterLongPress venter på testuret, så uret skal
 * køres frem mellem ned og op; `longClick()` flytter kun begivenhedstiden og udløser derfor ikke tiden.
 */
fun ComposeContentTestRule.longPress(node: SemanticsNodeInteraction) {
    node.performTouchInput { down(center) }
    mainClock.advanceTimeBy(1_000)
    node.performTouchInput { up() }
    waitForIdle()
}
