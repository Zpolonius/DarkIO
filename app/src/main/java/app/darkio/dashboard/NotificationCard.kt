package app.darkio.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.darkio.data.LatestNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.ui.TypewriterText
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import kotlinx.coroutines.flow.StateFlow

/**
 * Seneste aktive notifikation på side 1 (kun i RAM, N5).
 * Uden en notifikation tegnes intet; lytteren tømmer lageret, når adgangen forsvinder.
 */
@Composable
fun NotificationCard(
    modifier: Modifier = Modifier,
    latestNotificationFlow: StateFlow<LatestNotification?> = LatestNotificationStore.latest,
    visible: Boolean = true,
) {
    val latest by latestNotificationFlow.collectAsStateWithLifecycle()
    val item = latest ?: return

    Column(
        modifier
            .fillMaxWidth()
            .clip(DarkIOShapes.Lg)
            .background(DarkIOColors.SurfaceGlass)
            .border(DarkIOSize.LineWidth, DarkIOColors.Line, DarkIOShapes.Lg)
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
                modifier = Modifier.testTag("tipNotificationText"),
            )
        }
    }
}
