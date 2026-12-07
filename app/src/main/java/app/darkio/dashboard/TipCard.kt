package app.darkio.dashboard

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.darkio.R
import app.darkio.data.LatestNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.data.darkIoPrefs
import app.darkio.data.getOrChooseDailyTip
import app.darkio.data.isMediaAccessGranted
import app.darkio.data.openMediaAccessSettings
import app.darkio.data.setTipShowNotification
import app.darkio.data.tipShowNotification
import app.darkio.ui.TypewriterText
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class TipCardMode { Tip, Notification }

sealed interface TipCardDisplay {
    data class Tip(val text: String) : TipCardDisplay
    data class Notification(val item: LatestNotification) : TipCardDisplay
    data object NotificationEmpty : TipCardDisplay
}

/** Afgør hvad TipCard viser ud fra valgt tilstand, notifikationsadgang og seneste notifikation i RAM. */
fun resolveTipCardDisplay(
    mode: TipCardMode,
    hasNotificationAccess: Boolean,
    tip: String,
    latestNotification: LatestNotification?,
): TipCardDisplay {
    if (mode == TipCardMode.Tip || !hasNotificationAccess) {
        return TipCardDisplay.Tip(tip)
    }
    return if (latestNotification != null) {
        TipCardDisplay.Notification(latestNotification)
    } else {
        TipCardDisplay.NotificationEmpty
    }
}

/**
 * TipCard displayed on Page 1 ("i dag") below ClockCard.
 * Kan skifte mellem dagens udviklertip og seneste aktive notifikation (kun i RAM, N5).
 * Uden notifikationsadgang vises dagens tip sikkert uden nedbrud.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TipCard(
    modifier: Modifier = Modifier,
    now: () -> LocalDate = LocalDate::now,
    hasNotificationAccess: (Context) -> Boolean = ::isMediaAccessGranted,
    latestNotificationFlow: StateFlow<LatestNotification?> = LatestNotificationStore.latest,
    initialMode: TipCardMode? = null,
    onGrantNotificationAccess: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val tips = stringArrayResource(R.array.vibe_tips).toList()
    val tipCopiedText = stringResource(R.string.tip_copied)

    var accessGranted by remember(context, hasNotificationAccess) {
        mutableStateOf(runCatching { hasNotificationAccess(context) }.getOrDefault(false))
    }
    DisposableEffect(lifecycleOwner, context, hasNotificationAccess) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessGranted = runCatching { hasNotificationAccess(context) }.getOrDefault(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val persistedShowNotification by remember(context) {
        context.darkIoPrefs.tipShowNotification()
    }.collectAsStateWithLifecycle(initialValue = false)

    var overrideMode by remember(initialMode) { mutableStateOf(initialMode) }
    val mode = overrideMode ?: if (persistedShowNotification) TipCardMode.Notification else TipCardMode.Tip

    val latestNotification by latestNotificationFlow.collectAsStateWithLifecycle()

    var copiedMessage by remember { mutableStateOf(false) }
    LaunchedEffect(copiedMessage) {
        if (copiedMessage) {
            delay(2500)
            copiedMessage = false
        }
    }

    val actualOnGrantAccess = onGrantNotificationAccess ?: {
        runCatching { openMediaAccessSettings(context) }
        Unit
    }

    val onToggleClick: () -> Unit = {
        if (!accessGranted) {
            actualOnGrantAccess()
        } else {
            val next = if (mode == TipCardMode.Tip) TipCardMode.Notification else TipCardMode.Tip
            if (overrideMode != null) {
                overrideMode = next
            } else {
                scope.launch(Dispatchers.IO) {
                    context.darkIoPrefs.setTipShowNotification(next == TipCardMode.Notification)
                }
            }
        }
    }

    LoadedCard(
        load = {
            val index = getOrChooseDailyTip(context.darkIoPrefs, tips, now())
            val tip = tips.getOrNull(index) ?: tips.firstOrNull() ?: ""
            CardState.Content(tip)
        },
        modifier = modifier,
        refreshAfterMs = { 86_400_000L },
        verticalPadding = DarkIOSpace.S3,
    ) { tip ->
        val display = resolveTipCardDisplay(
            mode = mode,
            hasNotificationAccess = accessGranted,
            tip = tip,
            latestNotification = latestNotification,
        )

        val headerLabel = when (display) {
            is TipCardDisplay.Tip -> stringResource(R.string.tip_today_label)
            is TipCardDisplay.Notification,
            TipCardDisplay.NotificationEmpty,
            -> stringResource(R.string.tip_notification_label)
        }
        val toggleLabel = when (display) {
            is TipCardDisplay.Tip -> stringResource(R.string.tip_switch_to_notification)
            is TipCardDisplay.Notification,
            TipCardDisplay.NotificationEmpty,
            -> stringResource(R.string.tip_switch_to_tip)
        }
        val toggleDescription = when {
            !accessGranted -> stringResource(R.string.tip_notification_grant_desc)
            display is TipCardDisplay.Tip -> stringResource(R.string.tip_mode_to_notification_desc)
            else -> stringResource(R.string.tip_mode_to_tip_desc)
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = headerLabel,
                    style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .widthIn(min = DarkIOSize.TouchMin)
                        .heightIn(min = DarkIOSize.TouchMin)
                        .clickable(role = Role.Button, onClick = onToggleClick)
                        .semantics { contentDescription = toggleDescription }
                        .padding(horizontal = DarkIOSpace.S2)
                        .testTag("tipModeToggle"),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    BasicText(
                        text = toggleLabel,
                        style = DarkIOType.Label.copy(color = DarkIOColors.InkSoft),
                    )
                }
            }

            when (display) {
                is TipCardDisplay.Tip -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                role = Role.Button,
                                onClick = {},
                                onLongClickLabel = stringResource(R.string.tip_copy),
                                onLongClick = {
                                    clipboardManager.setText(AnnotatedString(display.text))
                                    copiedMessage = true
                                },
                            ),
                    ) {
                        TypewriterText(
                            text = display.text,
                            prefix = "$ ",
                            prefixColor = DarkIOColors.Accent,
                            style = DarkIOType.Data.copy(color = DarkIOColors.Ink),
                            now = now,
                            modifier = Modifier.testTag("tipTodayText"),
                        )
                        if (copiedMessage) {
                            Spacer(Modifier.height(DarkIOSpace.S2))
                            BasicText(
                                "// ${tipCopiedText}_",
                                style = DarkIOType.Data.copy(color = DarkIOColors.Accent),
                            )
                        }
                    }
                }

                is TipCardDisplay.Notification -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("tipNotificationContent"),
                        verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S1),
                    ) {
                        BasicText(
                            text = display.item.appName,
                            style = DarkIOType.Label.copy(color = DarkIOColors.Accent),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("tipNotificationApp"),
                        )
                        if (display.item.title.isNotBlank()) {
                            BasicText(
                                text = display.item.title,
                                style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("tipNotificationTitle"),
                            )
                        }
                        if (display.item.text.isNotBlank()) {
                            BasicText(
                                text = display.item.text,
                                style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("tipNotificationText"),
                            )
                        }
                    }
                }

                TipCardDisplay.NotificationEmpty -> {
                    BasicText(
                        text = stringResource(R.string.tip_notification_empty),
                        style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted),
                        modifier = Modifier.testTag("tipNotificationEmpty"),
                    )
                }
            }
        }
    }
}
