package app.darkio.dashboard

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Build
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.darkio.R
import app.darkio.data.LatestNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.data.NotificationTarget
import app.darkio.data.performNotificationTap
import app.darkio.ui.TypewriterText
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Seneste aktive notifikation på side 1 (kun i RAM, N5).
 * Uden en notifikation tegnes intet; lytteren tømmer lageret, når adgangen forsvinder.
 * Et tryk åbner notifikationen som i Androids panel (#107).
 */
@Composable
fun NotificationCard(
    modifier: Modifier = Modifier,
    latestNotificationFlow: StateFlow<LatestNotification?> = LatestNotificationStore.latest,
    visible: Boolean = true,
    onLongClick: (() -> Unit)? = null,
) {
    val latest by latestNotificationFlow.collectAsStateWithLifecycle()
    val item = latest ?: return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()

    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = DarkIOSize.TouchMin)
            .clip(DarkIOShapes.Lg)
            .background(DarkIOColors.SurfaceGlass)
            .border(DarkIOSize.LineWidth, DarkIOColors.Line, DarkIOShapes.Lg)
            .combinedClickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.notification_open, item.appName),
                onLongClickLabel = if (onLongClick != null) stringResource(R.string.clock_open_settings) else null,
                onLongClick = onLongClick,
                onClick = { item.target?.let { scope.launch(Dispatchers.IO) { openNotification(context, it) } } },
            )
            .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S3)
            .testTag("tipNotificationContent"),
        verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S1),
    ) {
        Row {
            val nameStyle = DarkIOType.Label.copy(color = DarkIOColors.Accent)
            BasicText(
                text = item.appName,
                style = nameStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).testTag("tipNotificationApp"),
            )
            // For sig selv, så den ikke klippes væk sammen med et langt navn; TalkBack læser kun navnet.
            BasicText(
                text = "_",
                style = nameStyle,
                modifier = Modifier.semantics { hideFromAccessibility() }.testTag("tipNotificationCursor"),
            )
        }
        // Teksten skrives frem (F19), eller titlen hvis der ingen tekst er; kun én markør ad gangen.
        // Nøglen er uden indhold, så intet fra notifikationen huskes (N5).
        val key = "notification:${item.postTime}"
        val titleStyle = DarkIOType.Item.copy(color = DarkIOColors.Ink)
        if (item.text.isBlank()) {
            TypewriterText(
                text = item.title,
                style = titleStyle,
                key = key,
                visible = visible,
                maxLines = 1,
                tapToSkip = false,
                modifier = Modifier.testTag("tipNotificationTitle"),
            )
        } else {
            if (item.title.isNotBlank()) {
                BasicText(
                    text = item.title,
                    style = titleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("tipNotificationTitle"),
                )
            }
            TypewriterText(
                text = item.text,
                style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft),
                key = key,
                visible = visible,
                maxLines = 2,
                tapToSkip = false,
                modifier = Modifier.testTag("tipNotificationText"),
            )
        }
    }
}

/** Sender notifikationens intent eller åbner kildeappen (#107). Fejl sluges uden log (N5). */
private fun openNotification(context: Context, target: NotificationTarget) {
    runCatching {
        performNotificationTap(
            send = target.contentIntent?.let { intent -> { sendFromForeground(intent) } },
            autoCancel = target.autoCancel,
            cancel = { LatestNotificationStore.canceller?.invoke(target.key) },
            findApp = {
                val launcher = context.getSystemService(LauncherApps::class.java)
                val user = target.user ?: Process.myUserHandle()
                launcher.getActivityList(target.packageName, user).firstOrNull()?.let { activity ->
                    { launcher.startMainActivity(activity.componentName, user, null, null) }
                }
            },
        )
    }
}

/** Lader modtageren starte en aktivitet, fordi DarkIO er synlig; false, hvis intentet er annulleret. */
private fun sendFromForeground(intent: PendingIntent): Boolean {
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
    } else {
        @Suppress("DEPRECATION")
        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
    }
    val options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(mode).toBundle()
    return try {
        intent.send(options)
        true
    } catch (_: PendingIntent.CanceledException) {
        false
    }
}
