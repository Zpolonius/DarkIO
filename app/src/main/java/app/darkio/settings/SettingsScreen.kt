package app.darkio.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.darkio.R
import app.darkio.dashboard.CALORIES_PERMISSIONS
import app.darkio.dashboard.DeviceCalendar
import app.darkio.dashboard.STEPS_PERMISSIONS
import app.darkio.dashboard.checkCaloriesPermission
import app.darkio.dashboard.checkStepsPermission
import app.darkio.dashboard.formatStepNumber
import app.darkio.dashboard.hasUsageStatsPermission
import app.darkio.dashboard.openUsageAccessSettings
import app.darkio.dashboard.queryDeviceCalendars
import app.darkio.data.AccentChoice
import app.darkio.data.HomeCard
import app.darkio.data.SCRIM_TOP_STEP
import app.darkio.data.STEP_GOAL_STEP
import app.darkio.data.Settings
import app.darkio.data.ensureFyraftenZenRule
import app.darkio.data.formatWorkTime
import app.darkio.data.isNotificationPolicyAccessGranted
import app.darkio.data.openFyraftenRuleSettings
import app.darkio.data.openNotificationPolicyAccessSettings
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType
import java.time.DayOfWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Indstillinger (F13): accentfarve, kort til/fra, skridtmål og links. Ændringer gælder med det samme via [onChange].
 * Slås et kort til, kaldes [requestAccess] (standard: spørger kun hvis adgang mangler, N4); slås det fra, spørges aldrig.
 */
@Composable
fun SettingsScreen(
    settings: Settings,
    onChange: ((Settings) -> Settings) -> Unit,
    onOpenHidden: () -> Unit,
    onOpenWorkout: () -> Unit,
    modifier: Modifier = Modifier,
    onResetAll: () -> Unit = {},
    requestAccess: ((HomeCard) -> Unit)? = null,
    calendarsOverride: List<DeviceCalendar>? = null,
    scrollToWorkHours: Boolean = false,
    onOpenCategories: () -> Unit = {},
    hasUsageAccess: (() -> Boolean)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var workHoursY by remember { mutableIntStateOf(0) }
    val request = requestAccess ?: rememberAccessRequester()
    var confirmingReset by rememberSaveable { mutableStateOf(false) }
    var deviceCalendars by remember { mutableStateOf<List<DeviceCalendar>?>(calendarsOverride) }
    LaunchedEffect(scrollToWorkHours, workHoursY) {
        if (scrollToWorkHours && workHoursY > 0) {
            scrollState.scrollTo(workHoursY)
        }
    }
    LaunchedEffect(calendarsOverride) {
        if (calendarsOverride != null) {
            deviceCalendars = calendarsOverride
        } else {
            val hasCalPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
            if (hasCalPermission) {
                deviceCalendars = queryDeviceCalendars(context)
            } else {
                deviceCalendars = emptyList()
            }
        }
    }
    Box(modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .background(DarkIOColors.Bg)
            .verticalScroll(scrollState)
            .padding(start = DarkIOSpace.S4, end = DarkIOSpace.S4, top = DarkIOSpace.TopInset, bottom = DarkIOSpace.S5),
    ) {
        BasicText(stringResource(R.string.settings_title), style = DarkIOType.Title.copy(color = DarkIOColors.Ink))
        Spacer(Modifier.height(DarkIOSpace.S5))
        SectionLabel(R.string.settings_accent_label)
        Row(horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S3)) {
            AccentChoice.entries.forEach { choice ->
                val name = stringResource(choice.label)
                val selected = choice == settings.accent
                Box(
                    Modifier
                        .testTag("accent_${choice.name}")
                        .size(DarkIOSize.TouchTarget)
                        .clip(DarkIOShapes.Md)
                        .background(choice.color)
                        .then(if (selected) Modifier.border(DarkIOSize.SwatchRing, DarkIOColors.Ink, DarkIOShapes.Md) else Modifier)
                        .selectable(selected, role = Role.RadioButton) { onChange { it.copy(accent = choice) } }
                        .semantics { contentDescription = name },
                )
            }
        }
        Spacer(Modifier.height(DarkIOSpace.S5))
        SectionLabel(R.string.settings_cards_label)
        Group {
            HomeCard.entries.forEach { card ->
                val on = card in settings.cards
                Row(
                    Modifier
                        .testTag("toggle_${card.name}")
                        .fillMaxWidth()
                        .heightIn(min = DarkIOSize.TouchTarget)
                        .toggleable(on, role = Role.Switch) {
                            onChange { s -> s.copy(cards = if (it) s.cards + card else s.cards - card) }
                            if (it) request(card)
                        }
                        .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(stringResource(card.title), style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
                        BasicText(stringResource(card.sub), style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted))
                    }
                    Spacer(Modifier.width(DarkIOSpace.S3))
                    Toggle(on, card.name)
                }
            }
        }
        Spacer(Modifier.height(DarkIOSpace.S5))
        Group {
            LinkRow(R.string.settings_workout_program, DarkIOColors.Ink, Modifier.testTag("link_workout").clickable(role = Role.Button, onClick = onOpenWorkout))
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(stringResource(R.string.settings_step_goal), Modifier.weight(1f), style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
                StepButton(R.string.settings_step_minus, R.string.settings_step_goal_down, "stepGoalDown") {
                    onChange { it.withStepGoal(it.stepGoal - STEP_GOAL_STEP) }
                }
                BasicText(
                    formatStepNumber(settings.stepGoal),
                    Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("settingsStepGoal"),
                    style = DarkIOType.Data.copy(color = DarkIOColors.Ink, textAlign = TextAlign.Center),
                )
                StepButton(R.string.settings_step_plus, R.string.settings_step_goal_up, "stepGoalUp") {
                    onChange { it.withStepGoal(it.stepGoal + STEP_GOAL_STEP) }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(stringResource(R.string.settings_background), Modifier.weight(1f), style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
                StepButton(R.string.settings_step_minus, R.string.settings_scrim_down, "scrimTopDown") {
                    onChange { it.withScrimTop(it.scrimTop - SCRIM_TOP_STEP) }
                }
                BasicText(
                    stringResource(R.string.settings_scrim_value, settings.scrimTop),
                    Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("settingsScrimTop"),
                    style = DarkIOType.Data.copy(color = DarkIOColors.Ink, textAlign = TextAlign.Center),
                )
                StepButton(R.string.settings_step_plus, R.string.settings_scrim_up, "scrimTopUp") {
                    onChange { it.withScrimTop(it.scrimTop + SCRIM_TOP_STEP) }
                }
            }
            LinkRow(R.string.hidden_apps_title, DarkIOColors.Ink, Modifier.clickable(role = Role.Button, onClick = onOpenHidden))
            LinkRow(R.string.categories_title, DarkIOColors.Ink, Modifier.testTag("link_categories").clickable(role = Role.Button, onClick = onOpenCategories))
            LinkRow(
                R.string.settings_reset_all,
                DarkIOColors.Danger,
                Modifier.testTag("link_reset_all").clickable(role = Role.Button) { confirmingReset = true },
            )
        }
        Spacer(Modifier.height(DarkIOSpace.S5))
        DrawerSettings(settings, onChange, hasUsageAccess ?: { hasUsageStatsPermission(context) })
        Spacer(Modifier.height(DarkIOSpace.S5))
        SectionLabel(
            R.string.settings_work_hours_label,
            Modifier.onGloballyPositioned { workHoursY = it.positionInParent().y.toInt() },
        )
        Group {
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    stringResource(R.string.work_days_label),
                    Modifier.weight(1f),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
            }
            val days = listOf(
                DayOfWeek.MONDAY to R.string.work_day_mon,
                DayOfWeek.TUESDAY to R.string.work_day_tue,
                DayOfWeek.WEDNESDAY to R.string.work_day_wed,
                DayOfWeek.THURSDAY to R.string.work_day_thu,
                DayOfWeek.FRIDAY to R.string.work_day_fri,
                DayOfWeek.SATURDAY to R.string.work_day_sat,
                DayOfWeek.SUNDAY to R.string.work_day_sun,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S1),
            ) {
                days.forEach { (day, labelRes) ->
                    val on = day in settings.workDays
                    val label = stringResource(labelRes)
                    Box(
                        Modifier
                            .testTag("workDay_${day.name}")
                            .weight(1f)
                            .heightIn(min = DarkIOSize.TouchMin)
                            .clip(DarkIOShapes.Md)
                            .background(if (on) DarkIOColors.Accent else DarkIOColors.Bg)
                            .clickable(role = Role.Checkbox) {
                                onChange { it.copy(workDays = if (on) it.workDays - day else it.workDays + day) }
                            }
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            label,
                            style = DarkIOType.Button.copy(color = if (on) DarkIOColors.Bg else DarkIOColors.InkMuted),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    stringResource(R.string.work_start_label),
                    Modifier.weight(1f),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
                StepButton(R.string.settings_step_minus, R.string.work_start_down_desc, "workStartMinus") {
                    onChange { it.copy(workStartMinutes = (it.workStartMinutes - 30 + 1440) % 1440) }
                }
                BasicText(
                    formatWorkTime(settings.workStartMinutes),
                    Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("workStartTime"),
                    style = DarkIOType.Data.copy(color = DarkIOColors.Ink, textAlign = TextAlign.Center),
                )
                StepButton(R.string.settings_step_plus, R.string.work_start_up_desc, "workStartPlus") {
                    onChange { it.copy(workStartMinutes = (it.workStartMinutes + 30) % 1440) }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    stringResource(R.string.work_end_label),
                    Modifier.weight(1f),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
                StepButton(R.string.settings_step_minus, R.string.work_end_down_desc, "workEndMinus") {
                    onChange { it.copy(workEndMinutes = (it.workEndMinutes - 30 + 1440) % 1440) }
                }
                BasicText(
                    formatWorkTime(settings.workEndMinutes),
                    Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("workEndTime"),
                    style = DarkIOType.Data.copy(color = DarkIOColors.Ink, textAlign = TextAlign.Center),
                )
                StepButton(R.string.settings_step_plus, R.string.work_end_up_desc, "workEndPlus") {
                    onChange { it.copy(workEndMinutes = (it.workEndMinutes + 30) % 1440) }
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    stringResource(R.string.work_calendars_label),
                    Modifier.weight(1f),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
            }
            val cals = deviceCalendars.orEmpty()
            if (cals.isEmpty()) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchMin).padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(
                        stringResource(R.string.work_calendars_empty),
                        style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted),
                    )
                }
            } else {
                cals.forEach { cal ->
                    val selected = cal.id in settings.workCalendarIds
                    val suggested = settings.workCalendarIds.isEmpty() && cal.isSuggestedOutlook
                    Row(
                        Modifier
                            .testTag("workCalendar_${cal.id}")
                            .fillMaxWidth()
                            .heightIn(min = DarkIOSize.TouchMin)
                            .toggleable(selected, role = Role.Checkbox) {
                                onChange { s ->
                                    s.copy(workCalendarIds = if (it) s.workCalendarIds + cal.id else s.workCalendarIds - cal.id)
                                }
                            }
                            .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(
                                cal.displayName.ifBlank { cal.accountName },
                                style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                            )
                            if (suggested) {
                                BasicText(
                                    stringResource(R.string.work_calendar_suggested),
                                    style = DarkIOType.Data.copy(color = DarkIOColors.Accent),
                                )
                            } else if (cal.accountName.isNotBlank() && cal.accountName != cal.displayName) {
                                BasicText(
                                    cal.accountName,
                                    style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted),
                                )
                            }
                        }
                        Spacer(Modifier.width(DarkIOSpace.S3))
                        Toggle(selected, "workCalendar_${cal.id}")
                    }
                }
            }
            LinkRow(
                res = R.string.settings_work_zen_rule,
                color = DarkIOColors.Ink,
                modifier = Modifier
                    .testTag("link_work_zen_rule")
                    .clickable(role = Role.Button) {
                        scope.launch {
                            val (granted, ruleId) = withContext(Dispatchers.IO) {
                                if (isNotificationPolicyAccessGranted(context)) {
                                    true to ensureFyraftenZenRule(context, settings.workZenRuleId)
                                } else {
                                    false to null
                                }
                            }
                            if (granted) {
                                if (ruleId != null && ruleId != settings.workZenRuleId) {
                                    onChange { it.copy(workZenRuleId = ruleId) }
                                }
                                openFyraftenRuleSettings(context, ruleId)
                            } else {
                                openNotificationPolicyAccessSettings(context)
                            }
                        }
                    },
            )
        }
        Spacer(Modifier.height(DarkIOSpace.S5))
        SectionLabel(R.string.settings_bedtime_label)
        Group {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = DarkIOSize.TouchTarget)
                    .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    stringResource(R.string.bedtime_start_label),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton(R.string.settings_step_minus, R.string.bedtime_start_down_desc, "bedtimeStartMinus") {
                        onChange { it.copy(bedtimeStartMinutes = (it.bedtimeStartMinutes - 30 + 1440) % 1440) }
                    }
                    BasicText(
                        formatWorkTime(settings.bedtimeStartMinutes),
                        style = DarkIOType.Data.copy(color = DarkIOColors.Ink),
                        modifier = Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("bedtimeStartTime"),
                    )
                    StepButton(R.string.settings_step_plus, R.string.bedtime_start_up_desc, "bedtimeStartPlus") {
                        onChange { it.copy(bedtimeStartMinutes = (it.bedtimeStartMinutes + 30) % 1440) }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = DarkIOSize.TouchTarget)
                    .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText(
                    stringResource(R.string.bedtime_end_label),
                    style = DarkIOType.Item.copy(color = DarkIOColors.Ink),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepButton(R.string.settings_step_minus, R.string.bedtime_end_down_desc, "bedtimeEndMinus") {
                        onChange { it.copy(bedtimeEndMinutes = (it.bedtimeEndMinutes - 30 + 1440) % 1440) }
                    }
                    BasicText(
                        formatWorkTime(settings.bedtimeEndMinutes),
                        style = DarkIOType.Data.copy(color = DarkIOColors.Ink),
                        modifier = Modifier.padding(horizontal = DarkIOSpace.S3).widthIn(min = DarkIOSize.IconTile).testTag("bedtimeEndTime"),
                    )
                    StepButton(R.string.settings_step_plus, R.string.bedtime_end_up_desc, "bedtimeEndPlus") {
                        onChange { it.copy(bedtimeEndMinutes = (it.bedtimeEndMinutes + 30) % 1440) }
                    }
                }
            }
        }
    }
    if (confirmingReset) {
        ConfirmationSheet(
            title = stringResource(R.string.settings_reset_confirm_title),
            text = stringResource(R.string.settings_reset_confirm_desc),
            confirmLabel = R.string.settings_reset_confirm_action,
            sheetTag = "resetConfirmationSheet",
            confirmTag = "confirmReset",
            cancelTag = "cancelReset",
            onConfirm = {
                confirmingReset = false
                onResetAll()
            },
            onDismiss = { confirmingReset = false },
        )
    }
    }
}

/** Valgene for "mest brugte" i skuffen (F8). Uden adgang til brugsdata bevares de, men virker først med adgang. */
@Composable
private fun DrawerSettings(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, hasAccess: () -> Boolean) {
    val context = LocalContext.current
    // Spørges igen, når man kommer tilbage fra systemets indstillinger.
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }
    var access by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(resumeTick) { access = withContext(Dispatchers.IO) { hasAccess() } }
    SectionLabel(R.string.settings_drawer_label)
    Group {
        Choice(R.string.settings_app_sort, listOf(
            ChoiceOption(R.string.settings_most_used, "sortApps_usage", settings.sortByUsage) { onChange { it.copy(sortByUsage = true) } },
            ChoiceOption(R.string.settings_alphabetical, "sortApps_alphabetical", !settings.sortByUsage) { onChange { it.copy(sortByUsage = false) } },
        ))
        Choice(R.string.settings_category_order, listOf(
            ChoiceOption(R.string.settings_own_order, "categoryOrder_own", !settings.categoriesByUsage) { onChange { it.copy(categoriesByUsage = false) } },
            ChoiceOption(R.string.settings_most_used, "categoryOrder_usage", settings.categoriesByUsage) { onChange { it.copy(categoriesByUsage = true) } },
        ))
        Row(
            Modifier
                .testTag("toggle_mostUsed")
                .fillMaxWidth()
                .heightIn(min = DarkIOSize.TouchTarget)
                .toggleable(settings.showMostUsed, role = Role.Switch) { on -> onChange { it.copy(showMostUsed = on) } }
                .padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(stringResource(R.string.settings_show_most_used), Modifier.weight(1f), style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
            Spacer(Modifier.width(DarkIOSpace.S3))
            Toggle(settings.showMostUsed, "mostUsed")
        }
        if (settings.usesUsage) {
            Choice(R.string.settings_usage_period, listOf(
                ChoiceOption(R.string.settings_period_week, "usagePeriod_7", settings.usagePeriodDays == 7) { onChange { it.copy(usagePeriodDays = 7) } },
                ChoiceOption(R.string.settings_period_month, "usagePeriod_30", settings.usagePeriodDays == 30) { onChange { it.copy(usagePeriodDays = 30) } },
            ))
        }
        if (access == false) {
            BasicText(
                stringResource(R.string.settings_usage_missing),
                Modifier.padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2).testTag("usageMissing"),
                style = DarkIOType.Data.copy(color = DarkIOColors.InkMuted),
            )
            LinkRow(
                R.string.card_grant_access,
                DarkIOColors.Accent,
                Modifier.testTag("usageGrant").clickable(role = Role.Button) { openUsageAccessSettings(context) },
            )
        }
    }
}

private class ChoiceOption(val label: Int, val tag: String, val selected: Boolean, val onSelect: () -> Unit)

/** Et navn og under det valgmulighederne side om side, hvoraf én er valgt. TalkBack læser navnet med, for to valg har ens muligheder. */
@Composable
private fun Choice(title: Int, options: List<ChoiceOption>) {
    val name = stringResource(title)
    Column(Modifier.fillMaxWidth().padding(horizontal = DarkIOSpace.S4, vertical = DarkIOSpace.S2)) {
        BasicText(name, style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
        Spacer(Modifier.height(DarkIOSpace.S2))
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S2)) {
            options.forEach { option ->
                val label = stringResource(option.label)
                Box(
                    Modifier
                        .testTag(option.tag)
                        .weight(1f)
                        .heightIn(min = DarkIOSize.TouchTarget)
                        .clip(DarkIOShapes.Md)
                        .background(if (option.selected) DarkIOColors.Accent else DarkIOColors.Bg)
                        .selectable(option.selected, role = Role.RadioButton, onClick = option.onSelect)
                        .semantics { contentDescription = "$name: $label" },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        label,
                        style = DarkIOType.Button.copy(color = if (option.selected) DarkIOColors.Bg else DarkIOColors.InkMuted),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(res: Int, modifier: Modifier = Modifier) {
    BasicText(stringResource(res), modifier = modifier, style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted))
    Spacer(Modifier.height(DarkIOSpace.S3))
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(DarkIOShapes.Lg).background(DarkIOColors.Surface)) { content() }
}

@Composable
private fun LinkRow(res: Int, color: Color, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = DarkIOSize.TouchTarget).padding(horizontal = DarkIOSpace.S4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(stringResource(res), style = DarkIOType.Item.copy(color = color))
    }
}

@Composable
internal fun StepButton(glyph: Int, description: Int, tag: String, onClick: () -> Unit) {
    StepButton(glyph, stringResource(description), tag, onClick = onClick)
}

@Composable
internal fun StepButton(glyph: Int, label: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .testTag(tag)
            .size(DarkIOSize.TouchTarget)
            .clip(DarkIOShapes.Md)
            .background(DarkIOColors.Bg)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(stringResource(glyph), style = DarkIOType.Button.copy(color = if (enabled) DarkIOColors.Ink else DarkIOColors.LineStrong))
    }
}

/** Slukket: ink-muted knop på line-strong-spor. Tændt: bg-knop på accent-spor. */
@Composable
private fun Toggle(on: Boolean, name: String) {
    Box(
        Modifier
            .testTag("track_$name")
            .size(DarkIOSize.ToggleTrackWidth, DarkIOSize.ToggleTrackHeight)
            .clip(DarkIOShapes.Pill)
            .background(if (on) DarkIOColors.Accent else DarkIOColors.LineStrong)
            .padding((DarkIOSize.ToggleTrackHeight - DarkIOSize.ToggleKnob) / 2),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .testTag("knob_$name")
                .size(DarkIOSize.ToggleKnob)
                .clip(DarkIOShapes.Pill)
                .background(if (on) DarkIOColors.Bg else DarkIOColors.InkMuted),
        )
    }
}

/** Spørger først om adgang, når kortet slås til: kalender, brugsdata og Health Connect. Givet adgang spørges ikke igen. */
@Composable
private fun rememberAccessRequester(): (HomeCard) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val health = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {}
    return { card ->
        when (card) {
            HomeCard.Calendar ->
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                    calendar.launch(Manifest.permission.READ_CALENDAR)
                }
            HomeCard.Focus -> if (!hasUsageStatsPermission(context)) openUsageAccessSettings(context)
            HomeCard.Steps -> scope.launch { if (!checkStepsPermission(context)) runCatching { health.launch(STEPS_PERMISSIONS) } }
            HomeCard.Calories -> scope.launch { if (!checkCaloriesPermission(context)) runCatching { health.launch(CALORIES_PERMISSIONS) } }
            else -> Unit
        }
    }
}

/** Bundark til handlinger, der ikke kan fortrydes. */
@Composable
internal fun ConfirmationSheet(
    title: String,
    text: String,
    confirmLabel: Int,
    sheetTag: String,
    confirmTag: String,
    cancelTag: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(DarkIOColors.ScrimSheet)
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .testTag(sheetTag)
                .clip(DarkIOShapes.Sheet)
                .background(DarkIOColors.Bg)
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.systemGestures.only(WindowInsetsSides.Bottom))
                .padding(DarkIOSpace.S4),
        ) {
            BasicText(
                title,
                style = DarkIOType.Label.copy(color = DarkIOColors.InkMuted),
            )
            Spacer(Modifier.height(DarkIOSpace.S2))
            BasicText(
                text,
                style = DarkIOType.Body.copy(color = DarkIOColors.InkSoft),
            )
            Spacer(Modifier.height(DarkIOSpace.S4))
            SheetActionButton(confirmTag, confirmLabel, DarkIOColors.Danger, onConfirm)
            Spacer(Modifier.height(DarkIOSpace.S2))
            SheetActionButton(cancelTag, R.string.settings_reset_cancel, DarkIOColors.Ink, onDismiss)
        }
    }
}

@Composable
private fun SheetActionButton(
    tag: String,
    labelRes: Int,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .testTag(tag)
            .fillMaxWidth()
            .heightIn(min = DarkIOSize.TouchTarget)
            .clip(DarkIOShapes.Md)
            .background(DarkIOColors.Surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = DarkIOSpace.S4),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(stringResource(labelRes), style = DarkIOType.Button.copy(color = color))
    }
}
