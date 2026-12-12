package com.spartan.ui.screens

import android.os.Build
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.spartan.BuildConfig
import com.spartan.R
import com.spartan.data.profile.ProfileCrop
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.GoalType
import com.spartan.domain.engine.PlanConstraints
import com.spartan.domain.engine.SexAtBirth
import com.spartan.domain.engine.StressPatterns
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.IconTile
import com.spartan.ui.components.ListRow
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.WellnessFooter
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import java.util.Locale

/**
 * You: who Spartan is coaching, then five groups in a fixed order — Your plan, Data and devices,
 * Display, Privacy, About. The goal is row one: with no goal yet it opens [GoalWizardSheet] (a
 * custom goal still opens [GoalSetupSheet]); with an active or paused goal it goes to Progress.
 * Plan settings edit only the plan's constraints and never touch the goal. The window row
 * explains its reminder timing. About is
 * one row: the version, the full disclaimer and licences live on [AboutScreen], not in this list.
 */
@Composable
fun YouScreen(
    state: MainUiState,
    onSaveDemographics: (Int?, SexAtBirth) -> Unit,
    onSaveGoal: (GoalType, Double, Int) -> Unit,
    onOpenProgress: () -> Unit,
    onOpenTraining: () -> Unit,
    onOpenWindows: () -> Unit,
    onOpenRanges: () -> Unit,
    onOpenConnections: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenDiagnostics: (() -> Unit)?,
    onOpenAbout: () -> Unit,
    onStartGoalPlan: (GoalPreset, Double, Int, PlanConstraints) -> Unit = { _, _, _, _ -> },
    onSavePlanConstraints: (PlanConstraints) -> Unit = {},
    onSetCalmerTheme: (Boolean) -> Unit = {},
    onSetWallpaperColours: (Boolean) -> Unit = {},
    onPickProfilePhoto: (Uri) -> Unit = {},
    onSaveProfilePhotoCrop: (ProfileCrop) -> Unit = {},
    onCancelProfilePhotoCrop: () -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    onSaveProfile: ((String, Double?, Int?, SexAtBirth) -> Unit)? = null,
) {
    // Saveable, so a sheet open mid-edit survives rotation and process recreation.
    var showProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showGoalSheet by rememberSaveable { mutableStateOf(false) }
    var showWizard by rememberSaveable { mutableStateOf(false) }
    var showPlanSettings by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        // Cancellation is a no-op; the URI is consumed immediately by the private-copy operation.
        if (uri != null) onPickProfilePhoto(uri)
    }
    var planExpanded by rememberSaveable { mutableStateOf(false) }
    var displayExpanded by rememberSaveable { mutableStateOf(false) }
    val rows = PaddingValues(horizontal = Spacing.md, vertical = Spacing.xs)
    val openGoal = {
        if (state.activeGoal != null || state.pausedGoal != null) onOpenProgress() else showWizard = true
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 600.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = PageGutter, end = PageGutter, bottom = Spacing.section),
        ) {
            item {
                DaybreakHeader(stringResource(R.string.you_title), showSample = state.showsSampleData)
            }
            item {
                ProfileHeader(state,
                    onGoal = openGoal,
                    onEdit = { showProfileSheet = true },
                    onPickPhoto = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    onRemovePhoto = onRemoveProfilePhoto,
                )
            }

            item {
                ProfileGroup(
                    Icons.Outlined.Flag,
                    stringResource(R.string.you_section_plan),
                    stringResource(R.string.daybreak_plan_summary),
                    expanded = planExpanded,
                    onClick = { planExpanded = !planExpanded },
                )
            }
            if (planExpanded) item {
                SpartanCard(contentPadding = rows) {
                    val activeGoal = state.activeGoal
                    val pausedGoal = state.pausedGoal
                    ListRow(
                        Icons.Outlined.Flag,
                        stringResource(R.string.you_goal),
                        when {
                            activeGoal != null -> profileGoalName(activeGoal.type)
                            pausedGoal != null -> stringResource(R.string.profile_photo_paused_goal, profileGoalName(pausedGoal.type))
                            else -> stringResource(R.string.you_goal_none)
                        },
                        onClick = openGoal,
                    )
                    ListRow(Icons.AutoMirrored.Outlined.EventNote, stringResource(R.string.plan_title), stringResource(R.string.you_training_subtitle), onOpenTraining)
                    ListRow(
                        Icons.Outlined.Settings,
                        stringResource(R.string.wizard_plan_settings_title),
                        stringResource(R.string.wizard_plan_settings_subtitle),
                        onClick = { showPlanSettings = true },
                    )
                    ListRow(Icons.Outlined.Notifications, stringResource(R.string.settings_reminders), stringResource(R.string.settings_reminders_subtitle), onOpenReminders)
                    // The subtitle states exactly what fires and when: a notification a few minutes before
                    // the window, on days the app is opened (MainViewModel arms it; the 04:00 worker does not).
                    val leadMinutes = StressPatterns.PRE_WINDOW_LEAD_MINUTES
                    val lead = pluralStringResource(R.plurals.you_windows_lead, leadMinutes, leadMinutes)
                    val windows = state.pressureWindows.size
                    ListRow(
                        Icons.Outlined.Schedule,
                        stringResource(R.string.you_windows),
                        if (windows == 0) stringResource(R.string.you_windows_none, lead)
                        else pluralStringResource(R.plurals.you_windows_set, windows, windows, lead),
                        onOpenWindows,
                        showDivider = false,
                    )
                }
            }

            item {
                ProfileGroup(
                    Icons.Outlined.Link,
                    stringResource(R.string.you_section_data),
                    stringResource(if (state.showsSampleData) R.string.daybreak_sample_summary else R.string.daybreak_data_summary),
                    onClick = onOpenConnections,
                )
                ProfileGroup(
                    Icons.Outlined.Contrast,
                    stringResource(R.string.more_section_display),
                    stringResource(R.string.daybreak_display_summary),
                    expanded = displayExpanded,
                    onClick = { displayExpanded = !displayExpanded },
                )
            }
            if (displayExpanded) item {
                // Dynamic colour needs Android 12 (API 31); below that the row would do nothing.
                val wallpaperAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                SpartanCard(contentPadding = rows) {
                    SwitchRow(
                        Icons.Outlined.Contrast,
                        stringResource(R.string.more_calmer_theme),
                        stringResource(calmerThemeBodyRes(wallpaperAvailable, state.wallpaperColours)),
                        checked = state.calmerTheme,
                        onCheckedChange = onSetCalmerTheme,
                        showDivider = wallpaperAvailable,
                    )
                    if (wallpaperAvailable) {
                        SwitchRow(
                            Icons.Outlined.Palette,
                            stringResource(R.string.more_wallpaper_colours),
                            stringResource(R.string.more_wallpaper_colours_body),
                            checked = state.wallpaperColours,
                            onCheckedChange = onSetWallpaperColours,
                            showDivider = false,
                        )
                    }
                }
            }

            item {
                Column(Modifier.testTag(YOU_PRIVACY_CARD_TAG).padding(vertical = Spacing.xs)) {
                    ProfileGroup(
                        Icons.Outlined.PrivacyTip,
                        stringResource(R.string.you_section_privacy),
                        stringResource(R.string.settings_privacy_subtitle),
                        showDivider = onOpenDiagnostics != null,
                        onClick = onOpenPrivacy,
                    )
                    onOpenDiagnostics?.let { openDiagnostics ->
                        ProfileGroup(
                            Icons.Outlined.BugReport,
                            stringResource(R.string.settings_diagnostics),
                            stringResource(R.string.settings_diagnostics_subtitle),
                            showDivider = false,
                            isHeading = false,
                            onClick = openDiagnostics,
                        )
                    }
                }
            }
            item {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ProfileGroup(
                    Icons.Outlined.Info,
                    stringResource(R.string.you_section_about),
                    stringResource(R.string.you_about_subtitle),
                    showDivider = false,
                    onClick = onOpenAbout,
                )
            }
        }
    }
    state.profilePhoto.cropSource?.let { source ->
        ProfilePhotoCropDialog(source, state.profilePhoto.isWorking, onSaveProfilePhotoCrop, onCancelProfilePhotoCrop)
    }
    if (showProfileSheet) {
        ProfileSheet(state, onSave = { name, height, age, sex ->
            if (onSaveProfile != null) onSaveProfile(name, height, age, sex) else onSaveDemographics(age, sex)
            showProfileSheet = false
        }, onDismiss = { showProfileSheet = false })
    }
    if (showWizard) {
        GoalWizardSheet(
            state = state,
            onStart = { preset, target, weeks, constraints ->
                onStartGoalPlan(preset, target, weeks, constraints)
                showWizard = false
            },
            onCustomGoal = {
                showWizard = false
                showGoalSheet = true
            },
            onDismiss = { showWizard = false },
        )
    }
    if (showGoalSheet) {
        GoalSetupSheet(onSave = { type, target, weeks -> onSaveGoal(type, target, weeks); showGoalSheet = false }, onDismiss = { showGoalSheet = false })
    }
    if (showPlanSettings) {
        PlanConstraintsSheet(
            state = state,
            onSave = { constraints ->
                onSavePlanConstraints(constraints)
                showPlanSettings = false
            },
            onDismiss = { showPlanSettings = false },
        )
    }
}

/** Tags the Privacy group's card, so a test can see that release builds leave no divider in it. */
internal const val YOU_PRIVACY_CARD_TAG = "you-privacy-card"

/** Keep the provenance chip on its own line when there is no room beside the date. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DaybreakHeader(title: String, showSample: Boolean, subtitle: String? = null) {
    FlowRow(
        Modifier.fillMaxWidth().padding(top = Spacing.md).heightIn(min = MinTouchTarget),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically),
    ) {
        Column(Modifier.align(Alignment.CenterVertically)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { heading() })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (showSample) SampleDataChip(Modifier.align(Alignment.CenterVertically))
    }
}

/** Profile identity only: large private photo/initials, name and the user's selected goal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileHeader(state: MainUiState, onGoal: () -> Unit, onEdit: () -> Unit, onPickPhoto: () -> Unit, onRemovePhoto: () -> Unit) {
    val name = state.profile?.displayName?.takeIf { it.isNotBlank() && it != "You" }
    val colors = MaterialTheme.colorScheme
    val photo = state.profilePhoto
    val goal = state.activeGoal ?: state.pausedGoal
    val editLabel = stringResource(R.string.you_profile_a11y)
    Column(
        Modifier.fillMaxWidth().padding(vertical = Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val avatarSize = if (LocalDensity.current.fontScale >= 1.7f) 136.dp else 108.dp
        Box(
            Modifier.size(avatarSize).clip(CircleShape).background(colors.primaryContainer).clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            if (photo.photo != null && !photo.hasError) {
                Image(photo.photo.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(profileInitials(name), style = MaterialTheme.typography.headlineLarge, color = colors.onPrimaryContainer)
            }
        }
        Text(name ?: stringResource(R.string.you_profile_unnamed), style = MaterialTheme.typography.headlineLarge,
            color = colors.onSurface, textAlign = TextAlign.Center, modifier = Modifier.padding(top = Spacing.md))
        Text(
            if (goal == null) stringResource(R.string.profile_photo_goal_prompt)
            else if (state.activeGoal == null) stringResource(R.string.profile_photo_paused_goal, profileGoalName(goal.type))
            else stringResource(R.string.daybreak_your_goal, profileGoalName(goal.type)),
            style = MaterialTheme.typography.bodyLarge, color = colors.primary, textAlign = TextAlign.Center,
            modifier = Modifier.clickable(role = Role.Button, onClick = onGoal)
                .heightIn(min = MinTouchTarget).padding(vertical = Spacing.md),
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            val action = Modifier.heightIn(min = MinTouchTarget).widthIn(min = MinTouchTarget)
            val padding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs)
            TextButton(onClick = onPickPhoto, enabled = !photo.isWorking, modifier = action, contentPadding = padding) {
                Text(stringResource(if (photo.hasSavedPhoto) R.string.profile_photo_change else R.string.profile_photo_add))
            }
            if (photo.hasSavedPhoto) {
                TextButton(onClick = onRemovePhoto, enabled = !photo.isWorking, modifier = action, contentPadding = padding) {
                    Text(stringResource(R.string.profile_photo_remove))
                }
            }
            TextButton(
                onClick = onEdit,
                modifier = action.semantics { this.onClick(label = editLabel, action = null) },
                contentPadding = padding,
            ) {
                Text(stringResource(R.string.profile_photo_edit_profile))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = Spacing.sm)
                .background(colors.primaryContainer, MaterialTheme.shapes.small).padding(Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(18.dp))
            Text(stringResource(when {
                photo.isWorking -> R.string.profile_photo_working
                photo.hasError -> R.string.profile_photo_error
                else -> R.string.profile_photo_local
            }), style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer)
        }
    }
}

internal fun profileInitials(name: String?): String = name?.trim()?.takeIf { it.isNotEmpty() }
    ?.split(Regex("\\s+"))?.take(2)?.joinToString("") { it.take(1) }?.uppercase(Locale.getDefault()) ?: "SP"

private fun profileGoalName(type: GoalType): String = GoalPreset.forGoalType(type)?.label ?: "Manage weight"

/** One focus target per group. Only Plan and Display disclose more controls in place. */
@Composable
private fun ProfileGroup(
    icon: ImageVector,
    title: String,
    summary: String,
    expanded: Boolean? = null,
    showDivider: Boolean = true,
    isHeading: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val action = expanded?.let { stringResource(if (it) R.string.daybreak_collapse else R.string.daybreak_expand) }
    val state = expanded?.let { stringResource(if (it) R.string.daybreak_open else R.string.daybreak_closed) }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
            .semantics { if (state != null) stateDescription = state }
            .heightIn(min = 62.dp).padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = colors.onSurface, modifier = Modifier.semantics { if (isHeading) heading() })
            Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(
            when (expanded) {
                true -> Icons.Outlined.KeyboardArrowUp
                false -> Icons.Outlined.KeyboardArrowDown
                null -> Icons.AutoMirrored.Outlined.KeyboardArrowRight
            },
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(20.dp),
        )
    }
    if (showDivider && expanded != true) HorizontalDivider(color = colors.outlineVariant)
}

/**
 * A settings row that is one full-width switch: the whole row toggles (Role.Switch, so TalkBack
 * announces "on/off" with the title), with a 48dp+ target. Laid out like [ListRow].
 */
@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    showDivider: Boolean,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = 64.dp)
                .padding(vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (LocalDensity.current.fontScale <= 1.3f) {
                IconTile(icon, MaterialTheme.colorScheme.onSurface, size = 40.dp)
                Spacer(Modifier.width(Spacing.md))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(Spacing.md))
            // The row owns the toggle; a null callback keeps the switch from being a second target.
            Switch(checked = checked, onCheckedChange = null)
        }
        if (showDivider) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/**
 * The calmer theme's subtitle. With Wallpaper colours on (Android 12+), the wallpaper palette wins
 * over the quieter colours, so the row promises only what still applies: no celebration motion.
 */
internal fun calmerThemeBodyRes(wallpaperAvailable: Boolean, wallpaperColours: Boolean): Int =
    if (wallpaperAvailable && wallpaperColours) R.string.more_calmer_theme_body_wallpaper else R.string.more_calmer_theme_body

/**
 * About, pushed from You's single About row: the version (its only place in the app), the full
 * wellness disclaimer — the one place it appears — then Today's in-context line, so About never says
 * less than Today ("not medical advice", and when to stop and seek care), where your data lives,
 * and the font licence.
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    DetailPage(stringResource(R.string.settings_about), onBack) {
        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        WellnessFooter()
        Text(stringResource(R.string.today_in_context), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.about_privacy_line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.about_licences_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = Spacing.xl).semantics { heading() },
        )
        Text(stringResource(R.string.you_licenses), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
