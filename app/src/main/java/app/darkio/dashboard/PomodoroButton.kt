package app.darkio.dashboard

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.darkio.R
import app.darkio.data.AppEntry
import app.darkio.data.ClockStamp
import app.darkio.data.Pomodoro
import app.darkio.data.millisToNextPomodoroMinute
import app.darkio.data.pomodoroIntent
import app.darkio.data.pomodoroMinutes
import app.darkio.data.pomodoroRemaining
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Balance-sidens Pomodoro (F26): starter Ur-appens timer på 25 minutter og viser resten, mens siden er [visible].
 * Kan ingen app starte en timer, vælger brugeren selv en app ([onPickTimerApp]), som knappen derefter åbner.
 * [canSetTimer] og [startTimer] kan udskiftes i tests.
 */
@Composable
fun PomodoroButton(
    pomodoro: Pomodoro,
    apps: List<AppEntry>,
    visible: Boolean,
    now: () -> ClockStamp,
    onStarted: (ClockStamp) -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onPickTimerApp: () -> Unit,
    canSetTimer: ((Intent) -> Boolean)? = null,
    startTimer: ((Intent) -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val start = pomodoro.start
    var remaining by remember(start) { mutableStateOf(start?.let { pomodoroRemaining(it, now()) }) }
    LaunchedEffect(lifecycle, visible, start) {
        if (!visible || start == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            do {
                val left = pomodoroRemaining(start, now())
                remaining = left
                if (left != null) delay(millisToNextPomodoroMinute(left))
            } while (left != null)
        }
    }
    var hasTimer by remember { mutableStateOf(true) }
    LaunchedEffect(lifecycle, visible) {
        if (!visible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            hasTimer = withContext(Dispatchers.IO) {
                val intent = pomodoroIntent()
                canSetTimer?.invoke(intent) ?: (intent.resolveActivity(context.packageManager) != null)
            }
        }
    }

    val left = remaining
    if (left != null) {
        Box(
            Modifier
                .testTag("pomodoroCountdown")
                .heightIn(min = DarkIOSize.TouchMin)
                .clip(DarkIOShapes.Pill)
                .background(DarkIOColors.SurfaceGlass)
                .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(stringResource(R.string.pomodoro_remaining, pomodoroMinutes(left)), style = DarkIOType.Data.copy(color = DarkIOColors.Ink))
        }
        return
    }
    val chosen = if (hasTimer) null else apps.firstOrNull { it.id == pomodoro.timerApp }
    val text = when {
        hasTimer -> stringResource(R.string.pomodoro_start)
        chosen != null -> stringResource(R.string.pomodoro_open_app, chosen.label)
        else -> stringResource(R.string.pomodoro_pick_app)
    }
    val startLabel = stringResource(R.string.pomodoro_start_label)
    val modifier = if (hasTimer) Modifier.semantics { contentDescription = startLabel } else Modifier
    PillButton("pomodoroButton", modifier, onClick = {
        when {
            // Starttiden gemmes kun, når timeren blev sendt af sted.
            hasTimer -> runCatching {
                val intent = pomodoroIntent()
                if (startTimer != null) startTimer(intent) else context.startActivity(intent)
            }.onSuccess { onStarted(now()) }
            chosen != null -> onLaunch(chosen)
            else -> onPickTimerApp()
        }
    }) {
        // Startknappen har sin egen label, så TalkBack ikke også skal læse teksten.
        BasicText(text, if (hasTimer) Modifier.clearAndSetSemantics {} else Modifier, style = DarkIOType.Button.copy(color = DarkIOColors.Ink))
    }
}
