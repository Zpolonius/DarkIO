package app.darkio.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.darkio.R
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import java.time.LocalDate
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay

/** Et korts tre tilstande: indhold, mangler adgang, eller fejl (N3). */
sealed interface CardState<out T> {
    data class Content<T>(val value: T) : CardState<T>
    data object NeedsAccess : CardState<Nothing>
    data object Error : CardState<Nothing>
}

/**
 * Kortenes sidste indhold, kun i hukommelsen (N5) og kun som værdier, aldrig Context/Activity (N2).
 * Hver værdi hører til den dag, den blev hentet; en værdi fra en anden dag returneres aldrig.
 * Fejl og manglende adgang huskes ikke, så de hverken skjuler friske data eller smitter andre kort (N3).
 */
class CardCache {
    private class Entry(val content: CardState.Content<*>, val day: LocalDate)

    private val entries = HashMap<String, Entry>()

    @Synchronized
    fun put(key: String, state: CardState<*>, today: LocalDate) {
        if (state is CardState.Content) entries[key] = Entry(state, today)
    }

    @Synchronized
    fun clear() = entries.clear()

    @Suppress("UNCHECKED_CAST")
    @Synchronized
    fun <T> get(key: String, today: LocalDate): CardState.Content<T>? =
        entries[key]?.takeIf { it.day == today }?.content as CardState.Content<T>?
}

val dashboardCardCache = CardCache()

/** Kører [load]; en fejl bliver til [CardState.Error] så resten af skærmen er upåvirket. Annullering forplanter sig. */
suspend fun <T> loadCard(load: suspend () -> CardState<T>): CardState<T> =
    try {
        load()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        CardState.Error
    }

/**
 * Kort med fælles ramme. Data hentes kun mens hjemskærmen er synlig (STARTED); der kører intet, når den er skjult (N10).
 * Er [refreshAfterMs] sat, hentes der igen efter så mange ms, så længe skærmen er synlig.
 * Med [cacheKey] vises kortets sidste indhold fra i dag straks, til frisk data erstatter det; [today] kan udskiftes i tests.
 * [below] tegnes efter rammen, når der er indhold (et selvstændigt kort på samme data).
 * Med [initial] tegnes kortet synkront i første frame uden indlæsningstilstand.
 */
@Composable
fun <T> LoadedCard(
    load: suspend () -> CardState<T>,
    modifier: Modifier = Modifier,
    refreshAfterMs: (() -> Long)? = null,
    onGrantAccess: () -> Unit = {},
    needsAccessTitle: String? = null,
    needsAccessExplanation: String? = null,
    reloadTrigger: Any? = null,
    verticalPadding: Dp = DarkIOSpace.S4,
    cacheKey: String? = null,
    today: () -> LocalDate = LocalDate::now,
    initial: (() -> CardState<T>)? = null,
    contentModifier: (T) -> Modifier = { Modifier },
    below: @Composable (T) -> Unit = {},
    content: @Composable (T) -> Unit,
) {
    var state by remember {
        mutableStateOf<CardState<T>?>(
            initial?.invoke() ?: cacheKey?.let { dashboardCardCache.get<T>(it, today()) },
        )
    }
    var attempt by remember { mutableIntStateOf(0) }
    val currentLoad by rememberUpdatedState(load)
    val currentRefresh by rememberUpdatedState(refreshAfterMs)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(attempt, reloadTrigger) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val day = today() // dagen før hentningen, så en hentning over midnat ikke mærkes som i dag
                val fresh = loadCard(currentLoad)
                if (cacheKey != null) dashboardCardCache.put(cacheKey, fresh, day)
                state = fresh
                delay(currentRefresh?.invoke() ?: break)
            }
        }
    }
    val activeModifier = (state as? CardState.Content<T>)?.let { contentModifier(it.value) } ?: Modifier
    Column(
        modifier
            .fillMaxWidth()
            .clip(DarkIOShapes.Lg)
            .background(DarkIOColors.SurfaceGlass)
            .border(DarkIOSize.LineWidth, DarkIOColors.Line, DarkIOShapes.Lg)
            .then(activeModifier)
            .padding(horizontal = DarkIOSpace.S4, vertical = verticalPadding),
    ) {
        when (val s = state) {
            is CardState.Content -> content(s.value)
            CardState.NeedsAccess -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (needsAccessTitle != null) {
                        BasicText(
                            needsAccessTitle,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = DarkIOSpace.S2),
                            style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                        )
                    }
                    BasicText(
                        stringResource(R.string.card_grant_access),
                        modifier = Modifier
                            .heightIn(min = DarkIOSize.TouchMin)
                            .clickable(role = Role.Button, onClick = onGrantAccess)
                            .padding(vertical = DarkIOSpace.S2),
                        style = DarkIOType.Button.copy(color = DarkIOColors.Accent),
                    )
                }
                if (needsAccessExplanation != null) {
                    BasicText(
                        needsAccessExplanation,
                        style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted),
                    )
                }
            }
            CardState.Error -> CardMessage(stringResource(R.string.card_error), stringResource(R.string.card_retry)) { attempt++ }
            null -> Unit
        }
    }
    (state as? CardState.Content<T>)?.let { below(it.value) }
}

@Composable
private fun ColumnScope.CardMessage(message: String?, action: String, onClick: () -> Unit) {
    if (message != null) BasicText(message, style = DarkIOType.Data.copy(color = DarkIOColors.Danger))
    BasicText(
        action,
        modifier = Modifier
            .heightIn(min = DarkIOSize.TouchMin)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = DarkIOSpace.S2)
            .align(Alignment.Start),
        style = DarkIOType.Button.copy(color = DarkIOColors.Accent),
    )
}
