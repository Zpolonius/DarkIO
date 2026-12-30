package app.darkio

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.darkio.data.LatestNotificationStore
import app.darkio.data.NotificationSnapshot
import app.darkio.data.NotificationTarget
import app.darkio.data.extractLatestNotification
import app.darkio.data.resolveNotificationText
import app.darkio.data.selectLatestNotification
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

/**
 * F25 + #91: Lytter efter aktive medie-sessioner og holder seneste notifikation udelukkende i RAM (N5).
 * Indhold gemmes aldrig på disk og logges aldrig.
 */
class MediaListener : NotificationListenerService() {
    private val listenerJob = SupervisorJob()
    private val scope = CoroutineScope(listenerJob + Dispatchers.IO.limitedParallelism(1))
    private val appLabelCache = ConcurrentHashMap<String, String>()

    @Volatile
    private var isConnected = false

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        LatestNotificationStore.canceller = { key -> cancelNotification(key) }
        scope.launch {
            if (!isConnected) return@launch
            refreshFromActiveNotifications()
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        listenerJob.cancelChildren()
        LatestNotificationStore.canceller = null
        LatestNotificationStore.clear()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        if (!isConnected) return
        val raw = sbn?.let(::extractRawSnapshot)
        scope.launch {
            if (!isConnected) return@launch
            if (!refreshFromActiveNotifications() && raw != null && isConnected) {
                val snapshot = resolveAppName(raw)
                val extracted = extractLatestNotification(snapshot)
                if (isConnected && extracted != null) {
                    LatestNotificationStore.update(extracted)
                }
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        if (!isConnected) return
        scope.launch {
            if (!isConnected) return@launch
            if (!refreshFromActiveNotifications()) {
                LatestNotificationStore.clear()
            }
        }
    }

    override fun onDestroy() {
        isConnected = false
        scope.cancel()
        LatestNotificationStore.canceller = null
        LatestNotificationStore.clear()
        appLabelCache.clear()
        super.onDestroy()
    }

    private fun refreshFromActiveNotifications(): Boolean {
        if (!isConnected) return false
        val active = try {
            activeNotifications
        } catch (_: Throwable) {
            null
        } ?: return false

        val snapshots = active.mapNotNull { sbn ->
            extractRawSnapshot(sbn)?.let(::resolveAppName)
        }
        val selected = selectLatestNotification(snapshots)
        if (!isConnected) {
            LatestNotificationStore.clear()
            return false
        }
        LatestNotificationStore.update(selected)
        return true
    }

    private fun extractRawSnapshot(sbn: StatusBarNotification): RawSnapshot? {
        val notification = sbn.notification ?: return null
        val pkg = sbn.packageName?.takeIf { it.isNotBlank() } ?: return null
        if (pkg == packageName) return null

        val extras = notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val text = resolveNotificationText(
            text = extras?.getCharSequence(Notification.EXTRA_TEXT),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT),
        )
        val flags = notification.flags
        val isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        val isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0
        val isMedia = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true ||
            notification.category == Notification.CATEGORY_TRANSPORT

        return RawSnapshot(
            packageName = pkg,
            title = title,
            text = text,
            postTime = sbn.postTime,
            isOngoing = isOngoing,
            isGroupSummary = isGroupSummary,
            isMedia = isMedia,
            target = NotificationTarget(
                packageName = pkg,
                key = sbn.key,
                user = sbn.user,
                contentIntent = notification.contentIntent,
                autoCancel = (flags and Notification.FLAG_AUTO_CANCEL) != 0,
            ),
        )
    }

    private fun resolveAppName(raw: RawSnapshot): NotificationSnapshot {
        val appName = appLabelCache[raw.packageName] ?: runCatching {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(raw.packageName, 0)).toString()
        }.getOrDefault(raw.packageName).also { resolved ->
            appLabelCache[raw.packageName] = resolved
        }

        return NotificationSnapshot(
            packageName = raw.packageName,
            appName = appName,
            title = raw.title,
            text = raw.text,
            postTime = raw.postTime,
            isOngoing = raw.isOngoing,
            isGroupSummary = raw.isGroupSummary,
            isMedia = raw.isMedia,
            target = raw.target,
        )
    }

    private data class RawSnapshot(
        val packageName: String,
        val title: String?,
        val text: String?,
        val postTime: Long,
        val isOngoing: Boolean,
        val isGroupSummary: Boolean,
        val isMedia: Boolean,
        val target: NotificationTarget,
    )
}
