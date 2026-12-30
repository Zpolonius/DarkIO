package app.darkio.data

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Build
import android.os.UserHandle

/**
 * Tryk på et kort (#107, #108): send kortets intent ([send] er null uden intent og false, hvis den er annulleret),
 * ellers åbn kildeappen; findes den heller ikke ([findApp] giver null), sker intet.
 */
fun performCardTap(
    send: (() -> Boolean)?,
    autoCancel: Boolean = false,
    cancel: () -> Unit = {},
    findApp: () -> (() -> Unit)?,
) {
    if (send?.invoke() == true) {
        if (autoCancel) cancel()
    } else {
        findApp()?.invoke()
    }
}

/**
 * Sender [intent] eller åbner [packageName] i den første af [users], der har appen. Kaldes væk fra main-tråden.
 * Fejl sluges uden log (N5).
 */
fun openFromCard(
    context: Context,
    packageName: String,
    users: List<UserHandle>,
    intent: PendingIntent?,
    autoCancel: Boolean = false,
    cancel: () -> Unit = {},
) {
    runCatching {
        performCardTap(
            send = intent?.let { pending -> { sendFromForeground(pending) } },
            autoCancel = autoCancel,
            cancel = cancel,
            findApp = {
                val launcher = context.getSystemService(LauncherApps::class.java)
                users.firstNotNullOfOrNull { user ->
                    launcher.getActivityList(packageName, user).firstOrNull()?.let { activity ->
                        { launcher.startMainActivity(activity.componentName, user, null, null) }
                    }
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
