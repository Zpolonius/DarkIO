package app.darkio.dashboard

import android.content.Context
import android.content.pm.LauncherApps
import android.media.session.MediaController
import android.os.Process
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.darkio.R
import app.darkio.data.AppEntry
import app.darkio.data.MediaNow
import app.darkio.data.NowPlaying
import app.darkio.data.mediaNowFlow
import app.darkio.data.openFromCard
import app.darkio.data.openMediaAccessSettings
import app.darkio.drawer.AppIcon
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Medier-siden (F25): "Spiller nu"-kortet øverst, hvor et tryk åbner afspilleren; medie-apps og afspilningsknapper nederst, under skærmens midte (F15).
 * Siden er komponeret, når den vises eller er nabo til den viste side (pageren forudkomponerer); sessionen læses kun, mens hjem er RESUMED. [nowOverride] og [onGrantAccess] bruges af tests.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPage(
    apps: List<AppEntry>,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    nowOverride: MediaNow? = null,
    onGrantAccess: (() -> Unit)? = null,
    lowerHalfTop: Dp = 0.dp,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableStateOf(nowOverride) }
    LaunchedEffect(lifecycle, nowOverride) {
        if (nowOverride != null) {
            now = nowOverride
        } else {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { mediaNowFlow(context).collect { now = it } }
        }
    }
    val scope = rememberCoroutineScope()
    val control = { block: MediaController.TransportControls.() -> Unit ->
        val controller = now?.controller
        scope.launch(Dispatchers.IO) { controller?.transportControls?.block() }
        Unit
    }
    // Øverst: "Spiller nu". Nederst: medie-apps og knapper, aldrig højere end [lowerHalfTop] (F15), uanset skærmhøjde.
    val lowerTopPx = with(LocalDensity.current) { lowerHalfTop.roundToPx() }
    Layout(
        content = { MediaPageTop(now, onLongClick); MediaPageLabel(apps.isEmpty()); MediaPageBottom(apps, now, onLaunch, onMenu, onAdd, onGrantAccess, control) },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val loose = Constraints(maxWidth = constraints.maxWidth)
        val top = measurables[0].measure(loose)
        val label = measurables[1].measure(loose)
        val bottom = measurables[2].measure(loose)
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Kun det trykbare (række og knapper) skal under midten; teksten over rækken må stå lidt højere.
            val bottomY = maxOf(constraints.maxHeight - bottom.height, lowerTopPx)
            top.place(0, 0)
            label.place(0, bottomY - label.height)
            bottom.place(0, bottomY)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaPageTop(now: MediaNow?, onLongClick: (() -> Unit)?) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val tap = if (now != null && now.state is NowPlaying.Playing) {
        Modifier.combinedClickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.media_open, now.state.appLabel),
            onLongClickLabel = if (onLongClick != null) stringResource(R.string.clock_open_settings) else null,
            onLongClick = onLongClick,
            onClick = { now.controller?.let { scope.launch(Dispatchers.IO) { openPlayer(context, it) } } },
        )
    } else {
        Modifier
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DarkIOSpace.S4).padding(top = DarkIOSpace.TopInset)
            .testTag("mediaCard").heightIn(min = DarkIOSize.TouchMin).clip(DarkIOShapes.Lg).background(DarkIOColors.SurfaceGlass).border(DarkIOSize.LineStroke, DarkIOColors.Line, DarkIOShapes.Lg)
            .then(tap).padding(DarkIOSpace.S3),
    ) {
        BasicText(stringResource(R.string.media_now_playing), style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted))
        when (val state = now?.state) {
            is NowPlaying.Playing -> {
                BasicText(state.title, style = DarkIOType.Title.copy(color = DarkIOColors.Ink), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("mediaTitle"))
                BasicText(
                    listOf(state.artist, state.appLabel).filter { it.isNotBlank() }.joinToString(" · "),
                    style = DarkIOType.Data.copy(color = DarkIOColors.InkSoft),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("mediaSource"),
                )
            }
            NowPlaying.Idle -> BasicText(stringResource(R.string.media_idle), style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft), modifier = Modifier.testTag("mediaIdle"))
            NowPlaying.NoAccess -> BasicText(stringResource(R.string.media_no_access), style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft), modifier = Modifier.testTag("mediaNoAccess"))
            null -> {}
        }
    }
}

/** Tryk på kortet (F25): som notifikationskortet, men intet fjernes. */
private fun openPlayer(context: Context, controller: MediaController) {
    runCatching {
        val intent = controller.sessionActivity
        // MediaController oplyser ikke profilen, men intentets ejer gør. Uden intent prøves DarkIOs egen profil
        // (dér hører de aktive sessioner til) før de øvrige.
        val users = intent?.creatorUserHandle?.let { listOf(it) }
            ?: (listOf(Process.myUserHandle()) + context.getSystemService(LauncherApps::class.java).profiles)
        openFromCard(context, controller.packageName, users, intent)
    }
}

@Composable
private fun MediaPageLabel(empty: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = DarkIOSpace.S4).padding(bottom = DarkIOSpace.S1), verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S1)) {
        BasicText(stringResource(R.string.media_apps_label), style = DarkIOType.Label.copy(color = DarkIOColors.InkSoft))
        if (empty) {
            BasicText(stringResource(R.string.media_apps_empty), style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft), modifier = Modifier.testTag("mediaEmptyHint"))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaPageBottom(
    apps: List<AppEntry>,
    now: MediaNow?,
    onLaunch: (AppEntry) -> Unit,
    onMenu: (AppEntry) -> Unit,
    onAdd: () -> Unit,
    onGrantAccess: (() -> Unit)?,
    control: (MediaController.TransportControls.() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = DarkIOSpace.S4),
        verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S1),
    ) {
        LazyRow(
            Modifier.fillMaxWidth().testTag("mediaApps"),
            horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(apps, key = { it.id }) { app ->
                Box(
                    Modifier
                        .testTag("mediaApp_${app.id}")
                        .semantics { contentDescription = app.label }
                        .combinedClickable(role = Role.Button, onLongClickLabel = stringResource(R.string.drawer_app_menu), onLongClick = { onMenu(app) }, onClick = { onLaunch(app) }),
                ) { AppIcon(app, DarkIOSize.IconTileSm) }
            }
            item(key = "add") {
                val add = stringResource(R.string.media_add_app)
                Box(
                    Modifier
                        .size(DarkIOSize.IconTileSm)
                        .testTag("mediaAdd")
                        .border(DarkIOSize.LineStroke, DarkIOColors.LineStrong, DarkIOShapes.Lg)
                        .semantics { contentDescription = add }
                        .clickable(role = Role.Button, onClick = onAdd),
                    contentAlignment = Alignment.Center,
                ) { BasicText("+", style = DarkIOType.Item.copy(color = DarkIOColors.InkSoft)) }
            }
        }
        when (val state = now?.state) {
            NowPlaying.NoAccess -> PillButton("mediaGrant", Modifier.fillMaxWidth(), { if (onGrantAccess != null) onGrantAccess() else openMediaAccessSettings(context) }) {
                BasicText(stringResource(R.string.media_grant_access), style = DarkIOType.Button.copy(color = DarkIOColors.Ink))
            }
            is NowPlaying.Playing -> Row(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(DarkIOSize.MediaControlsFraction), horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S2)) {
                val button = Modifier.weight(1f).heightIn(min = DarkIOSize.TouchTarget)
                MediaButton(MediaGlyph.PREVIOUS, "mediaPrev", button) { control { skipToPrevious() } }
                MediaButton(if (state.isPlaying) MediaGlyph.PAUSE else MediaGlyph.PLAY, "mediaPlayPause", button) {
                    control { if (state.isPlaying) pause() else play() }
                }
                MediaButton(MediaGlyph.NEXT, "mediaNext", button) { control { skipToNext() } }
            }
            else -> {}
        }
    }
}

@Composable
internal fun PillButton(tag: String, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .testTag(tag)
            .heightIn(min = DarkIOSize.TouchMin)
            .clip(DarkIOShapes.Pill)
            .background(DarkIOColors.SurfaceGlass)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
        contentAlignment = Alignment.Center,
    ) { content() }
}

private enum class MediaGlyph(val labelRes: Int) {
    PREVIOUS(R.string.media_previous), PLAY(R.string.media_play), PAUSE(R.string.media_pause), NEXT(R.string.media_next)
}

/** Knap med et klassisk medieikon: streg på et 24-gitter som [app.darkio.drawer.CategoryIcon]. Navnet læses af TalkBack. */
@Composable
private fun MediaButton(glyph: MediaGlyph, tag: String, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(glyph.labelRes)
    PillButton(tag, modifier.semantics { contentDescription = label }, onClick) {
        Canvas(Modifier.size(DarkIOSize.GlyphSize)) {
            val s = size.width / 24f
            val stroke = Stroke(DarkIOSize.GlyphStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun bar(x: Float) = drawLine(DarkIOColors.Ink, Offset(x * s, 5.5f * s), Offset(x * s, 18.5f * s), stroke.width, StrokeCap.Round)
            fun triangle(base: Float, tip: Float) = drawPath(Path().apply {
                moveTo(base * s, 5.5f * s); lineTo(tip * s, 12f * s); lineTo(base * s, 18.5f * s); close()
            }, DarkIOColors.Ink, style = stroke)
            when (glyph) {
                MediaGlyph.PREVIOUS -> { bar(5.5f); triangle(base = 18.5f, tip = 9f) }
                MediaGlyph.PLAY -> triangle(base = 7.5f, tip = 18.5f)
                MediaGlyph.PAUSE -> { bar(8.5f); bar(15.5f) }
                MediaGlyph.NEXT -> { triangle(base = 5.5f, tip = 15f); bar(18.5f) }
            }
        }
    }
}
