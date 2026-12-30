package app.darkio.data

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import app.darkio.ui.theme.DarkIOSize
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [info] er null kun i tests med falske apps. */
data class AppEntry(
    val id: String,
    val label: String,
    val info: LauncherActivityInfo? = null,
    /** Kategori-id: den automatiske, indtil [withCustomCategories] har lagt brugerens valg og kategorier på. */
    val category: String = appCategoryOf(info?.applicationInfo).slug,
)

fun appId(packageName: String, activity: String, userSerial: Long): String =
    "$packageName/$activity#$userSerial"

/** Launchable apps of the current profile, split into visible and hidden by the user's choices in [choices]. */
fun buildAppLists(
    installed: List<AppEntry>,
    choices: List<AppChoice>,
    shortcuts: List<PageShortcut>,
    mediaRows: List<MediaApp> = emptyList(),
    categories: List<Category> = DEFAULT_CATEGORIES,
): AppLists {
    val installedIds = installed.map { it.id }.toSet()
    fun AppChoice.id() = appId(packageName, activity, userSerial)
    val validChoices = choices.filter { it.id() in installedIds }
    val custom = validChoices.filter { it.customCategory != null }.associate { it.id() to it.customCategory!! }
    val slots = validChoices.filter { it.favoriteSlot != null }.associate { it.id() to it.favoriteSlot!! }
    val validShortcuts = shortcuts.filter { appId(it.packageName, it.activity, it.userSerial) in installedIds }
    val shortcutPages = (0 until PAGE_COUNT) + WORK_SHORTCUTS_PAGE
    val split = splitApps(withCustomCategories(installed, custom, categories), validChoices.filter { it.hidden }.map { it.id() }.toSet())
    return split.copy(
        favoriteSlots = slots,
        shortcutSlots = shortcutPages.associateWith { shortcutSlotsOnPage(validShortcuts, it) },
        mediaApps = mediaAppList(split.visible, mediaRows),
        categories = categories,
    )
}

class AppRepository(
    private val context: Context,
    private val scope: CoroutineScope,
    private val choices: AppChoiceDao,
    val iconCache: AppIconCache = AppIconCache,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val launcherApps = try { context.getSystemService(LauncherApps::class.java) } catch (_: Exception) { null }
    private val userManager = try { context.getSystemService(UserManager::class.java) } catch (_: Exception) { null }
    private val installed = MutableStateFlow<List<AppEntry>>(emptyList())
    val lists: StateFlow<AppLists> = combine(installed, choices.all(), choices.shortcuts(), choices.mediaApps(), choices.categories()) { apps, rows, shortcuts, media, categories ->
        buildAppLists(apps, rows, shortcuts, media, categories)
    }
        // Ingen kategorier, før Room har svaret, så standardkategorierne ikke glimter hos en bruger, der har ændret dem.
        .stateIn(scope, SharingStarted.Eagerly, AppLists(emptyList(), emptyList(), categories = emptyList()))
    private var job: Job? = null

    internal val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            iconCache.removePackage(packageName)
            refresh()
        }
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            iconCache.removePackage(packageName)
            refresh()
        }
        override fun onPackageChanged(packageName: String, user: UserHandle) {
            iconCache.removePackage(packageName)
            refresh()
        }
        override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) {
            packageNames.forEach { iconCache.removePackage(it) }
            refresh()
        }
        override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) {
            packageNames.forEach { iconCache.removePackage(it) }
            refresh()
        }
    }

    fun start() {
        launcherApps?.registerCallback(callback)
        refresh()
    }

    fun stop() {
        launcherApps?.unregisterCallback(callback)
    }

    fun launch(app: AppEntry) {
        val info = app.info ?: return
        scope.launch(ioDispatcher) { launcherApps?.startMainActivity(info.componentName, info.user, null, null) }
    }

    fun setHidden(app: AppEntry, hidden: Boolean) {
        val info = app.info ?: return
        scope.launch(ioDispatcher) {
            val serial = userManager?.getSerialNumberForUser(info.user) ?: 0L
            choices.setHidden(info.componentName.packageName, info.componentName.className, serial, hidden)
        }
    }

    /** Skriver dockpladser (null fjerner favoritten) for flere apps i én transaktion. */
    fun setFavoriteSlots(changes: List<Pair<AppEntry, Int?>>) {
        scope.launch(ioDispatcher) {
            choices.setFavoriteSlots(changes.mapNotNull { (app, slot) ->
                val info = app.info ?: return@mapNotNull null
                val name = info.componentName
                val serial = userManager?.getSerialNumberForUser(info.user) ?: 0L
                AppChoice(name.packageName, name.className, serial, favoriteSlot = slot)
            })
        }
    }

    /** Skriver genvejspladser på [page] (null fjerner genvejen) i én transaktion. */
    fun setShortcutSlots(page: Int, changes: List<Pair<AppEntry, Int?>>) {
        scope.launch(ioDispatcher) {
            val rows = changes.mapNotNull { (app, slot) ->
                val info = app.info ?: return@mapNotNull null
                val name = info.componentName
                val serial = userManager?.getSerialNumberForUser(info.user) ?: 0L
                PageShortcut(page, name.packageName, name.className, serial, slot ?: -1)
            }
            choices.setShortcuts(rows.filter { it.slot >= 0 }, rows.filter { it.slot < 0 })
        }
    }

    /** Tilføjer appen sidst på medier-siden, eller fjerner den ([add] = false). */
    fun setMediaApp(app: AppEntry, add: Boolean) {
        val info = app.info ?: return
        scope.launch(ioDispatcher) {
            val name = info.componentName
            val serial = userManager?.getSerialNumberForUser(info.user) ?: 0L
            if (add) choices.addMediaApp(name.packageName, name.className, serial) else choices.removeMediaApp(name.packageName, name.className, serial)
        }
    }

    fun addCategory(name: String) {
        scope.launch(ioDispatcher) { choices.addCategory(UUID.randomUUID().toString(), name) }
    }

    fun renameCategory(id: String, name: String) {
        scope.launch(ioDispatcher) { choices.renameCategory(id, name) }
    }

    fun deleteCategory(id: String) {
        scope.launch(ioDispatcher) { choices.deleteCategory(id) }
    }

    fun moveCategory(id: String, up: Boolean) {
        scope.launch(ioDispatcher) { choices.moveCategory(id, up) }
    }

    fun setCategory(app: AppEntry, categoryId: String) {
        val info = app.info ?: return
        scope.launch(ioDispatcher) {
            val serial = userManager?.getSerialNumberForUser(info.user) ?: 0L
            choices.setCategory(info.componentName.packageName, info.componentName.className, serial, categoryId)
        }
    }

    fun openAppInfo(app: AppEntry) {
        val info = app.info ?: return
        scope.launch(ioDispatcher) { launcherApps?.startAppDetailsActivity(info.componentName, info.user, null, null) }
    }

    fun uninstall(app: AppEntry) {
        val info = app.info ?: return
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", info.componentName.packageName, null))
            .putExtra(Intent.EXTRA_USER, info.user)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    internal fun refresh() {
        job?.cancel()
        job = scope.launch {
            val list = withContext(ioDispatcher) {
                val launcher = launcherApps ?: return@withContext emptyList()
                val user = try {
                    Process.myUserHandle()
                } catch (_: Exception) {
                    return@withContext emptyList()
                }
                val serial = userManager?.getSerialNumberForUser(user) ?: 0L
                val apps = launcher.getActivityList(null, user)
                    ?.map { AppEntry(appId(it.applicationInfo.packageName, it.componentName.className, serial), it.label.toString(), it) }
                    ?.sortedWith(appOrder)
                    ?: emptyList()
                preloadIcons(apps)
                apps
            }
            installed.value = list
        }
    }

    internal fun preloadIcons(
        apps: List<AppEntry>,
        loader: ((AppEntry, Int, Int) -> ImageBitmap?)? = null,
    ) {
        val px = try {
            (DarkIOSize.IconTile.value * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        } catch (_: Exception) {
            1
        }
        val dpi = try {
            context.resources.configuration.densityDpi
        } catch (_: Exception) {
            0
        }
        for (app in apps) {
            if (iconCache.get(app.id, px) == null) {
                val bitmap = if (loader != null) {
                    loader(app, px, dpi)
                } else {
                    app.info?.getIcon(dpi)?.toBitmap(px, px)?.asImageBitmap()
                }
                if (bitmap != null) {
                    iconCache.put(app.id, px, bitmap)
                }
            }
        }
    }
}
