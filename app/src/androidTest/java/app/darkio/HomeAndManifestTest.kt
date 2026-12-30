package app.darkio

import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAndManifestTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val pm = context.packageManager

    @Test
    fun homeIntentResolvesToDarkIO() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val found = pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.packageName == "app.darkio" && it.activityInfo.name == "app.darkio.MainActivity" }
        assertTrue(found)
    }

    @Test
    fun noInternetNorQueryAllPackages() {
        val perms = pm.getPackageInfo("app.darkio", PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            .requestedPermissions.orEmpty().toList()
        assertFalse(perms.contains("android.permission.INTERNET"))
        assertFalse(perms.contains("android.permission.QUERY_ALL_PACKAGES"))
        // N4: kun de tilladte tilladelser indtil nu
        assertEquals(
            setOf(
                "android.permission.REQUEST_DELETE_PACKAGES",
                "android.permission.EXPAND_STATUS_BAR",
                "com.android.alarm.permission.SET_ALARM",
                "android.permission.READ_CALENDAR",
                "android.permission.health.READ_STEPS",
                "android.permission.health.READ_TOTAL_CALORIES_BURNED",
                "android.permission.health.READ_HEALTH_DATA_HISTORY",
                "android.permission.PACKAGE_USAGE_STATS",
                "android.permission.ACCESS_NOTIFICATION_POLICY",
            ),
            perms.filter { !it.startsWith("app.darkio.") }.toSet(),
        )
    }

    @Test
    fun noWallpaperOrStoragePermissions() {
        val perms = pm.getPackageInfo("app.darkio", PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            .requestedPermissions.orEmpty().toList()
        listOf("SET_WALLPAPER", "SET_WALLPAPER_HINTS", "READ_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "MANAGE_EXTERNAL_STORAGE")
            .forEach { assertFalse(it, perms.contains("android.permission.$it")) }
    }

    /** F21: Android tegner brugerens baggrund bag hjemskærmen; DarkIO selv rører den ikke. */
    @Test
    fun homeWindowShowsTheSystemWallpaper() {
        androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertTrue((it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0)
            }
        }
    }

    // exported test/tooling activities that exist only in the debug build
    private val debugOnly = setOf("androidx.compose.ui.tooling.PreviewActivity", "androidx.activity.ComponentActivity")

    @Test
    fun dataExtractionRulesConfigured() {
        val appInfo = pm.getApplicationInfo("app.darkio", 0)
        assertTrue(
            "android:allowBackup must be true",
            (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP) != 0,
        )
        val parser = context.assets.openXmlResourceParser("AndroidManifest.xml")
        var dataRulesResId = 0
        while (parser.eventType != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == org.xmlpull.v1.XmlPullParser.START_TAG && parser.name == "application") {
                for (i in 0 until parser.attributeCount) {
                    if (parser.getAttributeName(i) == "dataExtractionRules") {
                        dataRulesResId = parser.getAttributeResourceValue(i, 0)
                    }
                }
                break
            }
            parser.next()
        }
        assertTrue("android:dataExtractionRules must be configured", dataRulesResId != 0)
    }

    @Test
    fun exportedComponentsAreExpectedAndProtected() {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
        val info = pm.getPackageInfo("app.darkio", PackageManager.PackageInfoFlags.of(flags.toLong()))
        val exported = (info.activities.orEmpty().map { it.name to it.exported } +
            info.services.orEmpty().map { it.name to it.exported } +
            info.receivers.orEmpty().map { it.name to it.exported } +
            info.providers.orEmpty().map { it.name to it.exported })
            .filter { it.second }.map { it.first }
            .filterNot { it in debugOnly }
        // HealthRationaleActivity er bevidst offentlig: Health Connect skal kunne åbne den (ACTION_SHOW_PERMISSIONS_RATIONALE).
        assertEquals(
            setOf(
                "app.darkio.MainActivity",
                "app.darkio.HealthRationaleActivity",
                "app.darkio.ViewPermissionUsageActivity",
                "app.darkio.WorkHoursConfigActivity",
                "app.darkio.MediaListener",
            ),
            exported.toSet(),
        )
        val configActivity = info.activities.orEmpty().first { it.name == "app.darkio.WorkHoursConfigActivity" }
        assertEquals("android.permission.MANAGE_NOTIFICATIONS", configActivity.permission)
        val usageAlias = pm.getActivityInfo(android.content.ComponentName("app.darkio", "app.darkio.ViewPermissionUsageActivity"), PackageManager.ComponentInfoFlags.of(0))
        assertEquals("android.permission.START_VIEW_PERMISSION_USAGE", usageAlias.permission)
        // F25: MediaListener er eksporteret, fordi systemet binder den; kun systemet har BIND-tilladelsen
        val mediaListener = info.services.orEmpty().first { it.name == "app.darkio.MediaListener" }
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", mediaListener.permission)
    }

    @Test
    fun installedAppsAreListedOnFirstLoad() = kotlinx.coroutines.runBlocking {
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, app.darkio.data.AppDatabase::class.java).build()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
        val repo = app.darkio.data.AppRepository(context, scope, db.choices())
        InstrumentationRegistry.getInstrumentation().runOnMainSync { repo.start() }
        val apps = kotlinx.coroutines.withTimeout(10_000) { repo.lists.first { it.visible.isNotEmpty() }.visible }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { repo.stop() }
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        scope.coroutineContext[kotlinx.coroutines.Job]!!.join()
        db.close()
        assertTrue(apps.any { it.id.startsWith("app.darkio/app.darkio.MainActivity#") })
        assertTrue(apps.map { it.id }.distinct().size == apps.size)
    }
}
