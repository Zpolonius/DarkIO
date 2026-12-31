package app.darkio.drawer

import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.core.graphics.drawable.toBitmap
import app.darkio.R
import app.darkio.data.AppCategory
import app.darkio.data.AppEntry
import app.darkio.data.AppIconCache
import app.darkio.data.Category
import app.darkio.data.DEFAULT_CATEGORIES
import app.darkio.data.MOST_USED_ID
import app.darkio.data.Settings
import app.darkio.data.appOrder
import app.darkio.data.categoriesByUsage
import app.darkio.data.mostUsedApps
import app.darkio.data.packageName
import app.darkio.data.usageOrder
import app.darkio.ui.onVerticalSwipe
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** App-skuffe: 4-kolonners gitter, søgning og kategori-bar, bundforankret. Gitteret scroller i hele sin højde og krymper til indholdet. [onDismiss] kaldes ved swipe ned, [onMenu] ved langt tryk på en app. [usage] (pr. pakkenavn; null = ikke hentet endnu) bruges efter valgene i [settings]: rækkefølgen af apps og kategorier og kategorien "mest brugte". */
@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    elapsedRealtime: () -> Long = SystemClock::elapsedRealtime,
    categories: List<Category> = DEFAULT_CATEGORIES,
    usage: Map<String, Long>? = emptyMap(),
    settings: Settings = Settings(),
) {
    // Svaret fra da skuffen åbnede holdes, så apps ikke flytter sig under fingeren.
    // En skuffe, som Android genskaber åben, kommer før brugsdata og overtager derfor det første svar.
    var opened by rememberSaveable { mutableStateOf(false) }
    val restored = remember { opened }
    LaunchedEffect(Unit) { opened = true }
    var heldUsage by remember { mutableStateOf(usage) }
    if (restored && heldUsage == null && usage != null) heldUsage = usage
    val openedUsage = heldUsage.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(AppCategory.ALL.slug) }
    val mostUsed = remember(apps, openedUsage) { mostUsedApps(apps, openedUsage) }
    val showMostUsed = settings.showMostUsed && mostUsed.isNotEmpty()
    // Apps er kun med i nøglen som tom/ikke tom, så en app, der flyttes i en åben skuffe, ikke bytter om på ikonerne.
    val orderedCategories = remember(categories, openedUsage, settings.categoriesByUsage, apps.isEmpty()) {
        if (settings.categoriesByUsage) categoriesByUsage(categories, apps, openedUsage) else categories
    }
    // En slettet kategori sender skuffen til "alle". En tom liste er ikke indlæst endnu og må ikke nulstille valget,
    // og "mest brugte" må ikke forsvinde fra en genskabt skuffe, før apps og brugsdata er hentet.
    val selectionGone = when (selectedCategory) {
        AppCategory.ALL.slug -> false
        MOST_USED_ID -> !settings.showMostUsed || (heldUsage != null && apps.isNotEmpty() && mostUsed.isEmpty())
        else -> categories.isNotEmpty() && categories.none { it.id == selectedCategory }
    }
    if (selectionGone) selectedCategory = AppCategory.ALL.slug
    val selected = categories.firstOrNull { it.id == selectedCategory }
    val selectedName = when {
        selected != null -> categoryName(selected)
        selectedCategory == MOST_USED_ID -> stringResource(R.string.category_most_used)
        else -> stringResource(AppCategory.ALL.labelRes)
    }
    val filteredApps = remember(apps, selectedCategory, openedUsage, settings.sortByUsage) {
        when (selectedCategory) {
            AppCategory.ALL.slug -> apps
            MOST_USED_ID -> mostUsed
            else -> apps.filter { it.category == selectedCategory }
                .sortedWith(if (settings.sortByUsage) usageOrder(openedUsage) else appOrder)
        }
    }
    // En kategori sorteret efter brug åbner i bunden ved de mest brugte; "alle" og resten beholder deres egen position.
    val sortedByUsage = selectedCategory == MOST_USED_ID || (selectedCategory != AppCategory.ALL.slug && settings.sortByUsage)
    val mostUsedLast = sortedByUsage && filteredApps.any { (openedUsage[it.packageName] ?: 0L) > 0L }
    val results = remember(query, apps) { searchApps(apps, query) }
    val swipePx = with(LocalDensity.current) { DarkIOSize.TouchMin.toPx() }
    val latestDismiss by rememberUpdatedState(onDismiss)
    val pullToClose = remember(swipePx, query.isBlank()) {
        object : NestedScrollConnection {
            var pulled = 0f
            var listScrolled = false

            // Træk op i samme bevægelse fortryder træk ned, også når overscroll eller listen æder det senere.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0f) pulled = (pulled + available.y).coerceAtLeast(0f)
                return Offset.Zero
            }

            // Kun træk ned, som listen ikke bruger, tæller; har listen scrollet i bevægelsen, lukker den ikke.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y != 0f) listScrolled = true else if (available.y > 0f) pulled += available.y
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!listScrolled && pulled > swipePx) latestDismiss()
                pulled = 0f
                listScrolled = false
                return Velocity.Zero
            }
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(DarkIOColors.Bg)
            .windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Bottom)),
    ) {
        // Skuffen lukkes ved swipe ned på håndtaget eller ved træk ned i en liste, der allerede står øverst.
        Box(
            Modifier
                .fillMaxWidth()
                .height(DarkIOSize.TouchMin)
                .testTag("drawerGrip")
                .onVerticalSwipe { if (it > swipePx) onDismiss() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(width = DarkIOSize.GripWidth, height = DarkIOSize.GripHeight).clip(DarkIOShapes.Pill).background(DarkIOColors.LineStrong))
        }
        if (query.isBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S1)
                    .testTag("drawerHeader"),
            ) {
                BasicText(
                    stringResource(R.string.drawer_header, selectedName.lowercase(), filteredApps.size),
                    style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted),
                )
            }
            val topGridState = rememberLazyGridState()
            val bottomGridState = remember(selectedCategory, mostUsedLast) { LazyGridState(filteredApps.lastIndex.coerceAtLeast(0)) }
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                state = if (mostUsedLast) bottomGridState else topGridState,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).nestedScroll(pullToClose).testTag("drawerGrid"),
                contentPadding = PaddingValues(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S4),
                verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S3),
            ) {
                items(filteredApps, key = { it.id }) { app ->
                    AppTile(app, onClick = { onLaunch(app) }, onLongClick = { onMenu(app) })
                }
            }
        } else {
            SearchResultsPane(results, onLaunch, onMenu, Modifier.weight(1f, fill = false).nestedScroll(pullToClose))
        }
        SearchField(
            query = query,
            onQueryChange = { query = it },
            onSearch = { results.firstOrNull()?.let(onLaunch) },
            modifier = Modifier.padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
            elapsedRealtime = elapsedRealtime,
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(DarkIOSize.LineStroke)
                .background(DarkIOColors.Line),
        )
        CategoryBar(
            categories = orderedCategories,
            selectedId = selectedCategory,
            showMostUsed = showMostUsed,
            onSelectCategory = { selectedCategory = it },
            modifier = Modifier.fillMaxWidth().testTag("categoryBar"),
        )
    }
}

@Composable
private fun AppTile(app: AppEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.drawer_app_menu), onLongClick = onLongClick, onClick = onClick)
            .padding(vertical = DarkIOSpace.S1),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon(app)
        Spacer(Modifier.height(DarkIOSpace.S1))
        BasicText(
            app.label,
            style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Ikonet hentes uden for main-tråden; læser synkront fra cachen som initial værdi før evt. fallback på IO. */
@Composable
internal fun AppIcon(
    app: AppEntry,
    size: Dp = DarkIOSize.IconTile,
    cache: AppIconCache = AppIconCache,
    loader: (AppEntry, Int, Int) -> ImageBitmap? = ::loadAppIcon,
) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val dpi = LocalConfiguration.current.densityDpi
    val cached = remember(app.id, px) { cache.get(app.id, px) }
    val icon by produceState(cached, app.id, px) {
        value = cached ?: withContext(Dispatchers.IO) {
            loader(app, px, dpi)?.also { cache.put(app.id, px, it) }
        }
    }
    Box(
        Modifier
            .size(size)
            .clip(DarkIOShapes.Lg)
            .background(DarkIOColors.Surface)
            .testTag("appIcon:${app.id}"),
    ) {
        icon?.let {
            Image(
                it,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("appIconBitmap:${app.id}"),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

internal fun loadAppIcon(app: AppEntry, px: Int, dpi: Int): ImageBitmap? {
    return app.info?.getIcon(dpi)?.toBitmap(px, px)?.asImageBitmap()
}
