package app.darkio.data

import android.app.PendingIntent
import android.os.UserHandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Seneste aktive notifikation; holdes udelukkende i RAM (N5). */
data class LatestNotification(
    val appName: String,
    val title: String,
    val text: String,
    val postTime: Long,
    val target: NotificationTarget? = null,
)

/** Det, et tryk på kortet skal bruge (#107); holdes kun i RAM og logges aldrig (N5). */
data class NotificationTarget(
    val packageName: String,
    val key: String,
    val user: UserHandle? = null,
    val contentIntent: PendingIntent? = null,
    val autoCancel: Boolean = false,
)

/** Ren inddata-model til testbar udtrækning og filtrering af notifikationer. */
data class NotificationSnapshot(
    val packageName: String,
    val appName: String,
    val title: String?,
    val text: String?,
    val postTime: Long,
    val isOngoing: Boolean,
    val isGroupSummary: Boolean,
    val isMedia: Boolean = false,
    val target: NotificationTarget? = null,
)

/** Vælger notifikationstekst og falder tilbage til bigText, hvis text er null eller blank. */
fun resolveNotificationText(text: CharSequence?, bigText: CharSequence?): String? =
    text?.toString()?.takeIf { it.isNotBlank() } ?: bigText?.toString()

/** Udtrækker en visningsklar notifikation eller returnerer null, hvis den skal ignoreres. */
fun extractLatestNotification(snapshot: NotificationSnapshot): LatestNotification? {
    if (snapshot.isOngoing || snapshot.isGroupSummary || snapshot.isMedia) return null
    val cleanTitle = snapshot.title?.trim().orEmpty()
    val cleanText = snapshot.text?.trim().orEmpty()
    if (cleanTitle.isEmpty() && cleanText.isEmpty()) return null
    val cleanAppName = snapshot.appName.trim().ifEmpty { snapshot.packageName }
    return LatestNotification(
        appName = cleanAppName,
        title = cleanTitle,
        text = cleanText,
        postTime = snapshot.postTime,
        target = snapshot.target,
    )
}

/** Vælger den nyeste gyldige notifikation blandt aktive notifikationer. */
fun selectLatestNotification(snapshots: Iterable<NotificationSnapshot>): LatestNotification? =
    snapshots.mapNotNull(::extractLatestNotification).maxByOrNull { it.postTime }

/**
 * Tryk på kortet (#107): send notifikationens intent ([send] er null uden intent og false, hvis den er annulleret),
 * ellers åbn kildeappen; findes den heller ikke ([findApp] giver null), sker intet.
 */
fun performNotificationTap(
    send: (() -> Boolean)?,
    autoCancel: Boolean,
    cancel: () -> Unit,
    findApp: () -> (() -> Unit)?,
) {
    if (send?.invoke() == true) {
        if (autoCancel) cancel()
    } else {
        findApp()?.invoke()
    }
}

/** In-memory holder til seneste notifikation. Skriver aldrig til disk og logger aldrig indhold (N5). */
object LatestNotificationStore {
    private val _latest = MutableStateFlow<LatestNotification?>(null)
    val latest: StateFlow<LatestNotification?> = _latest.asStateFlow()

    /** Fjerner en notifikation via lytteren; null, når den ikke er forbundet. */
    @Volatile
    var canceller: ((key: String) -> Unit)? = null

    fun update(notification: LatestNotification?) {
        _latest.value = notification
    }

    fun clear() {
        _latest.value = null
    }
}
