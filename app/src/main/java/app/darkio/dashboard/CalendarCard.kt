package app.darkio.dashboard

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.core.content.ContextCompat
import app.darkio.R
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CalendarEvent(
    val title: String,
    val startMillis: Long,
    val endMillis: Long = startMillis,
    val allDay: Boolean = false,
    val calendarId: Long = 0L,
)

/**
 * Filtrerer kalenderbegivenheder ud fra arbejdstid:
 * - I arbejdstiden: kun begivenheder hvor [calendarId] er i [workCalendarIds].
 * - Uden for arbejdstiden: kun begivenheder hvor [calendarId] IKKE er i [workCalendarIds].
 */
fun filterCalendarEvents(
    events: List<CalendarEvent>,
    isWorkHours: Boolean,
    workCalendarIds: Set<Long>,
): List<CalendarEvent> {
    return if (isWorkHours) {
        events.filter { it.calendarId in workCalendarIds }
    } else {
        events.filter { it.calendarId !in workCalendarIds }
    }
}

data class DeviceCalendar(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val isSuggestedOutlook: Boolean = false,
)

/** Henter enhedens kalendere på Dispatchers.IO. Gemmer intet (N5). */
suspend fun queryDeviceCalendars(context: Context): List<DeviceCalendar> = withContext(Dispatchers.IO) {
    val uri = CalendarContract.Calendars.CONTENT_URI
    val projection = arrayOf(
        CalendarContract.Calendars._ID,
        CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
        CalendarContract.Calendars.ACCOUNT_NAME,
        CalendarContract.Calendars.ACCOUNT_TYPE,
    )
    val list = mutableListOf<DeviceCalendar>()
    try {
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndex(CalendarContract.Calendars._ID)
            val nameIdx = cursor.getColumnIndex(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
            val accountIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_NAME)
            val typeIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_TYPE)
            while (cursor.moveToNext()) {
                val id = if (idIdx >= 0) cursor.getLong(idIdx) else 0L
                val displayName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                val accountName = if (accountIdx >= 0) cursor.getString(accountIdx).orEmpty() else ""
                val accountType = if (typeIdx >= 0) cursor.getString(typeIdx).orEmpty() else ""
                val isSuggested = accountType.contains("outlook", ignoreCase = true) ||
                    accountType.contains("exchange", ignoreCase = true) ||
                    accountName.contains("outlook", ignoreCase = true) ||
                    accountName.contains("office365", ignoreCase = true) ||
                    displayName.contains("outlook", ignoreCase = true)
                list.add(DeviceCalendar(id = id, displayName = displayName, accountName = accountName, isSuggestedOutlook = isSuggested))
            }
        }
    } catch (_: SecurityException) {
    } catch (_: Throwable) {
    }
    list
}

/** Vælger næste aftale de næste 24 timer: ikke afsluttet endnu, tidsfæstet før heldags, tidligste start først (F3). */
fun selectNextEvent(
    events: List<CalendarEvent>,
    nowMillis: Long,
    windowMillis: Long = 24 * 60 * 60 * 1000L,
): CalendarEvent? {
    val windowEnd = nowMillis + windowMillis
    return events
        .filter { it.endMillis > nowMillis && it.startMillis <= windowEnd }
        .minWithOrNull(compareBy({ it.allDay }, { it.startMillis }, { it.endMillis }))
}

/** Formaterer tidspunkt for aftale (fx "14:30", "i morgen 09:15" eller "hele dagen"). */
fun formatEventTime(
    event: CalendarEvent,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
    allDayLabel: String = "hele dagen",
    tomorrowLabel: ((String) -> String) = { "i morgen $it" },
): String {
    if (event.allDay) return allDayLabel
    val start = Instant.ofEpochMilli(event.startMillis).atZone(zoneId).toLocalDateTime()
    val now = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDateTime()
    val timeStr = DateTimeFormatter.ofPattern("HH:mm").format(start)
    return if (start.toLocalDate().isAfter(now.toLocalDate())) {
        tomorrowLabel(timeStr)
    } else {
        timeStr
    }
}

/** Henter kalenderbegivenheder i et tidsinterval uden for main-tråden (Dispatchers.IO). Gemmer intet (N5). */
suspend fun queryCalendarEvents(
    context: Context,
    startMillis: Long = System.currentTimeMillis(),
    endMillis: Long = startMillis + 24 * 60 * 60 * 1000L,
): List<CalendarEvent> = withContext(Dispatchers.IO) {
    val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(builder, startMillis)
    ContentUris.appendId(builder, endMillis)
    val uri = builder.build()

    val projection = arrayOf(
        CalendarContract.Instances.TITLE,
        CalendarContract.Instances.BEGIN,
        CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY,
        CalendarContract.Instances.CALENDAR_ID,
    )

    val events = mutableListOf<CalendarEvent>()
    try {
        context.contentResolver.query(
            uri,
            projection,
            null,
            null,
            "${CalendarContract.Instances.BEGIN} ASC",
        )?.use { cursor ->
            val titleIdx = cursor.getColumnIndex(CalendarContract.Instances.TITLE)
            val beginIdx = cursor.getColumnIndex(CalendarContract.Instances.BEGIN)
            val endIdx = cursor.getColumnIndex(CalendarContract.Instances.END)
            val allDayIdx = cursor.getColumnIndex(CalendarContract.Instances.ALL_DAY)
            val calIdIdx = cursor.getColumnIndex(CalendarContract.Instances.CALENDAR_ID)

            while (cursor.moveToNext()) {
                val title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else ""
                val begin = if (beginIdx >= 0) cursor.getLong(beginIdx) else 0L
                val end = if (endIdx >= 0) cursor.getLong(endIdx) else begin
                val allDay = if (allDayIdx >= 0) cursor.getInt(allDayIdx) == 1 else false
                val calendarId = if (calIdIdx >= 0) cursor.getLong(calIdIdx) else 0L
                events.add(CalendarEvent(title = title, startMillis = begin, endMillis = end, allDay = allDay, calendarId = calendarId))
            }
        }
    } catch (_: SecurityException) {
    } catch (_: Throwable) {
    }
    events
}

/** Henter næste kalenderbegivenhed, filtreret efter arbejdstid (F3, F23). */
suspend fun queryNextCalendarEvent(
    context: Context,
    nowMillis: Long = System.currentTimeMillis(),
    isWorkHours: Boolean = false,
    workCalendarIds: Set<Long> = emptySet(),
): CalendarEvent? {
    val events = queryCalendarEvents(context, nowMillis)
    val filtered = filterCalendarEvents(events, isWorkHours, workCalendarIds)
    return selectNextEvent(filtered, nowMillis)
}

/** Indlæser korttilstand for kalender. Tjekker tilladelse før hentning (F3, N4). */
suspend fun loadCalendarCardState(
    hasPermission: () -> Boolean,
    queryEvent: suspend () -> CalendarEvent?,
): CardState<CalendarEvent?> {
    if (!hasPermission()) return CardState.NeedsAccess
    return try {
        CardState.Content(queryEvent())
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        CardState.NeedsAccess
    } catch (_: Throwable) {
        CardState.Error
    }
}

internal fun openCalendarWithFallback(
    openPrimary: () -> Unit,
    openFallback: () -> Unit,
): Boolean =
    try {
        openPrimary()
        true
    } catch (_: Throwable) {
        try {
            openFallback()
            true
        } catch (_: Throwable) {
            false
        }
    }

/**
 * Åbner telefonens standard kalender-app.
 * Prøver først med `CATEGORY_APP_CALENDAR`, derefter `CalendarContract.CONTENT_URI` (time),
 * og ignorerer fejl sikkert hvis ingen kalender-app er installeret.
 */
fun openCalendarApp(
    context: Context,
    nowMillis: Long = System.currentTimeMillis(),
): Boolean = openCalendarWithFallback(
    openPrimary = {
        val intent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    },
    openFallback = {
        val timeUri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time").let {
            ContentUris.appendId(it, nowMillis)
            it.build()
        }
        val intent = Intent(Intent.ACTION_VIEW, timeUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    },
)

/**
 * Kalenderkort til side 0 ("i dag").
 * Viser næste aftale de næste 24 timer (F3), tom tilstand ("ingen aftaler_"), eller "Giv adgang".
 * Ved tom tilstand åbner tryk på kortet telefonens standard kalender-app.
 */
@Composable
fun CalendarCard(
    modifier: Modifier = Modifier,
    loadEvent: (suspend () -> CalendarEvent?)? = null,
    hasPermission: (() -> Boolean)? = null,
    nowMillis: () -> Long = System::currentTimeMillis,
    isWorkHours: Boolean = false,
    workCalendarIds: Set<Long> = emptySet(),
    testEvents: List<CalendarEvent>? = null,
    onOpenCalendar: (() -> Unit)? = null,
    onGrantAccess: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val actualHasPermission = hasPermission ?: {
        if (testEvents != null) {
            true
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_CALENDAR,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
    val actualLoadEvent = loadEvent ?: {
        if (testEvents != null) {
            val filtered = filterCalendarEvents(testEvents, isWorkHours, workCalendarIds)
            selectNextEvent(filtered, nowMillis())
        } else {
            queryNextCalendarEvent(context, nowMillis(), isWorkHours, workCalendarIds)
        }
    }

    var permissionAttempt by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissionAttempt++
    }

    val tomorrowFormat = stringResource(R.string.calendar_tomorrow)
    val allDayText = stringResource(R.string.calendar_all_day)
    val openCalendarLabel = stringResource(R.string.calendar_open_app)
    val actualOnOpenCalendar: () -> Unit = onOpenCalendar ?: { openCalendarApp(context, nowMillis()) }

    LoadedCard(
        load = {
            loadCalendarCardState(
                hasPermission = actualHasPermission,
                queryEvent = actualLoadEvent,
            )
        },
        modifier = modifier,
        refreshAfterMs = { millisToNextMinute(LocalDateTime.now()) },
        cacheKey = "calendar_$isWorkHours",
        today = { Instant.ofEpochMilli(nowMillis()).atZone(ZoneId.systemDefault()).toLocalDate() },
        reloadTrigger = permissionAttempt,
        onGrantAccess = onGrantAccess ?: { launcher.launch(Manifest.permission.READ_CALENDAR) },
        needsAccessTitle = stringResource(R.string.calendar_grant_access_title),
        needsAccessExplanation = stringResource(R.string.calendar_grant_access_explanation),
        contentModifier = { event ->
            if (event == null) {
                Modifier
                    .heightIn(min = DarkIOSize.TouchMin)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = openCalendarLabel,
                        onClick = actualOnOpenCalendar,
                    )
            } else {
                Modifier
            }
        },
    ) { event ->
        if (event != null) {
            BasicText(
                event.title.ifBlank { stringResource(R.string.calendar_untitled) },
                style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                formatEventTime(
                    event = event,
                    nowMillis = nowMillis(),
                    allDayLabel = allDayText,
                    tomorrowLabel = { String.format(tomorrowFormat, it) },
                ),
                style = DarkIOType.Data.copy(color = DarkIOColors.InkSoft),
            )
        } else {
            BasicText(
                buildAnnotatedString {
                    append(stringResource(R.string.calendar_empty))
                    withStyle(SpanStyle(color = DarkIOColors.Accent)) { append("_") }
                },
                style = DarkIOType.Item.copy(color = DarkIOColors.InkMuted),
            )
        }
    }
}
