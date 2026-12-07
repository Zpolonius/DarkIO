package app.darkio.dashboard

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.darkio.R
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShadow
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOType
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da")

internal data class ClockIntentSpec(val action: String)

internal fun clockIntentSpecs(): List<ClockIntentSpec> = listOf(
    ClockIntentSpec(AlarmClock.ACTION_SHOW_ALARMS),
    ClockIntentSpec(AlarmClock.ACTION_SET_ALARM),
    ClockIntentSpec(AlarmClock.ACTION_SHOW_TIMERS),
)

internal fun buildClockIntent(spec: ClockIntentSpec): Intent =
    Intent(spec.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

internal fun <T> tryLaunchClock(
    specs: List<ClockIntentSpec> = clockIntentSpecs(),
    build: (ClockIntentSpec) -> T,
    launch: (T) -> Unit,
): Boolean {
    for (spec in specs) {
        if (runCatching { launch(build(spec)) }.isSuccess) return true
    }
    return false
}

/** Åbner telefonens ur- eller alarm-app med sikkert fallback hvis ingen er installeret. */
fun openClockApp(context: Context): Boolean =
    tryLaunchClock(build = ::buildClockIntent, launch = { context.startActivity(it) })

fun formatTime(t: LocalDateTime): String = DateTimeFormatter.ofPattern("HH:mm").format(t)

/** Fx "søndag 8. november". */
fun formatDate(t: LocalDateTime, locale: Locale = DANISH): String =
    DateTimeFormatter.ofPattern("EEEE d. MMMM", locale).format(t)

/** Millisekunder til næste minutskift (aldrig 0). */
fun millisToNextMinute(t: LocalDateTime): Long = 60_000L - (t.second * 1_000L + t.nano / 1_000_000)

/** Ur og dato; skifter ved minutskift mens hjemskærmen er synlig. [now] kan udskiftes i tests. */
@Composable
fun ClockCard(
    modifier: Modifier = Modifier,
    now: () -> LocalDateTime = LocalDateTime::now,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val openClockLabel = stringResource(R.string.clock_open_app)
    val openSettingsLabel = stringResource(R.string.clock_open_settings)
    LoadedCard(
        load = { CardState.Content(now()) },
        modifier = modifier
            .heightIn(min = DarkIOSize.TouchMin)
            .clip(DarkIOShapes.Lg)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = openClockLabel,
                onLongClickLabel = if (onLongClick != null) openSettingsLabel else null,
                onClick = { if (onClick != null) onClick() else openClockApp(context) },
                onLongClick = onLongClick,
            ),
        refreshAfterMs = { millisToNextMinute(now()) },
        initial = { CardState.Content(now()) },
    ) { t ->
        BasicText(
            buildAnnotatedString {
                append(formatTime(t))
                withStyle(SpanStyle(color = DarkIOColors.Accent)) { append("_") }
            },
            style = DarkIOType.Clock.copy(color = DarkIOColors.Ink, shadow = DarkIOShadow.Text),
        )
        BasicText(formatDate(t), style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted, shadow = DarkIOShadow.Text))
    }
}
