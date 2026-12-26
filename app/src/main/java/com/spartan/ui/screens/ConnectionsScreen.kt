package com.spartan.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.DisclosureRow
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.components.TodayButton
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The three ways out. What a dialog described is what runs, even if the source changes meanwhile. */
enum class WhoopDisconnect { SIGN_OUT, REMOVE_IMPORT, STOP_SAMPLE }

/**
 * WHOOP data: whose readings are in use, and how to get one's own in. What Spartan reads and why is
 * always here to be read, and in the open above the button wherever a button asks for access. Least
 * privilege: read-only WHOOP scopes, and free or busy times from a calendar, never its events.
 */
@Composable
fun ConnectionsScreen(
    state: MainUiState,
    onConnectWhoop: () -> Unit,
    onDisconnectWhoop: (WhoopDisconnect) -> Unit,
    onImportWhoopCsv: () -> Unit,
    onDismissImportResult: () -> Unit,
    onConnectCalendar: () -> Unit,
    onDisconnectCalendar: () -> Unit,
    onManagePrivacy: () -> Unit,
    onBack: () -> Unit,
) {
    val personal = state.whoopSignInAvailable
    val signedIn = personal && state.whoopSignedIn
    val files = state.whoopImportInfo
    val inUse = when {
        signedIn -> WhoopDisconnect.SIGN_OUT
        files != null -> WhoopDisconnect.REMOVE_IMPORT
        // The first screen's sample day is in use too, though nothing was ever connected for it.
        !personal && (state.whoopConnected || state.whoopSource == WhoopSource.SAMPLE) -> WhoopDisconnect.STOP_SAMPLE
        else -> null
    }
    // Off mid-import too: a second pick would be silently discarded by the one-at-a-time guard.
    val busy = state.whoopConnecting || state.whoopImport?.inProgress == true
    DetailPage(stringResource(R.string.connections_title), onBack) {
        // How the import went and what is in use now come first, in color, before anything to press.
        state.whoopImport?.let { WhoopImportResultCard(it, onDismissImportResult) }
        if (files != null && inUse == WhoopDisconnect.REMOVE_IMPORT && !state.whoopNeedsReauth) ImportStatusCard(files, rememberCurrentDay())
        else InUse(state, inUse)
        if (personal && !signedIn) {
            SectionHeader(stringResource(R.string.whoop_reads))
            WhatSpartanReads(personal)
            PrimaryButton(
                stringResource(if (state.whoopConnecting) R.string.connections_connecting else R.string.connections_connect_whoop),
                onConnectWhoop, Modifier.padding(top = Spacing.sm).fillMaxWidth(), enabled = !busy,
            )
        }
        when {
            files != null -> TodayButton(stringResource(R.string.whoop_import_newer), onImportWhoopCsv, Modifier.fillMaxWidth(), enabled = !busy)
            personal -> SecondaryButton(stringResource(R.string.whoop_import), onImportWhoopCsv, Modifier.fillMaxWidth(), enabled = !busy)
            else -> PrimaryButton(stringResource(R.string.whoop_import), onImportWhoopCsv, Modifier.fillMaxWidth(), enabled = !busy)
        }

        SectionHeader(stringResource(R.string.whoop_get_files))
        listOf(R.string.whoop_get_files_request, R.string.whoop_get_files_email, R.string.whoop_get_files_choose)
            .forEachIndexed { i, step -> NumberedStep(i + 1, stringResource(step)) }
        RowGroup(Modifier.padding(top = Spacing.md)) {
            if (!personal || signedIn) DisclosureRow(stringResource(R.string.whoop_reads)) { WhatSpartanReads(personal) }
            DisclosureRow(stringResource(R.string.whoop_export_gaps)) { ExportLeavesOut.forEach { DataBullet(stringResource(it)) } }
            DisclosureRow(stringResource(R.string.whoop_export_often)) { DataNote(stringResource(R.string.whoop_export_often_body)) }
        }

        if (!state.calendarIsStub) GoogleCalendar(state.calendarConnected, onConnectCalendar, onDisconnectCalendar)
        RowGroup {
            // A stand-in is never called Google Calendar and never offers to connect to it.
            if (state.calendarIsStub) SwitchRow(
                stringResource(R.string.whoop_sample_calendar), state.calendarConnected,
                { on -> if (on) onConnectCalendar() else onDisconnectCalendar() },
                stringResource(R.string.whoop_sample_calendar_body),
            )
            GroupRow(stringResource(R.string.whoop_to_privacy), onClick = onManagePrivacy, onClickLabel = stringResource(R.string.whoop_open_privacy))
        }
        when {
            inUse != null -> StopUsing(inUse, files, enabled = !busy, onDisconnectWhoop)
            !personal -> LastAction(stringResource(R.string.connections_use_sample_data), enabled = !busy, onConnectWhoop)
        }
    }
}

/**
 * The page's answer. It sits where a page's intro sits, close under the title, but is drawn here
 * because it has to be read out when it changes by itself, as when a sync stops.
 */
@Composable
private fun InUse(state: MainUiState, inUse: WhoopDisconnect?) {
    val files = state.whoopImportInfo?.let { stringResource(R.string.whoop_in_use_files, shortDay(it.lastDayEpoch)) }
    val line = when {
        state.whoopNeedsReauth -> stringResource(R.string.connections_sign_in_again)
        inUse == WhoopDisconnect.SIGN_OUT && state.whoopSource == WhoopSource.IMPORT -> stringResource(R.string.connections_fallback)
        inUse == WhoopDisconnect.SIGN_OUT -> stringResource(R.string.whoop_in_use_signed_in)
        inUse == WhoopDisconnect.STOP_SAMPLE -> stringResource(R.string.whoop_in_use_sample)
        else -> stringResource(R.string.whoop_in_use_nothing)
    }
    Column(Modifier.offset(y = -Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            line, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading), color = MaterialTheme.colorScheme.onSurface,
        )
        // Files standing by say how far they reach.
        files?.let { DataNote(it) }
    }
}

/** Everything Spartan reads and what for, in the words of the consent it asks for. */
@Composable
private fun WhatSpartanReads(personal: Boolean) {
    if (personal) {
        DataNote(stringResource(R.string.connections_whoop_body))
        listOf(R.string.connections_whoop_scope_recovery, R.string.connections_whoop_scope_cycles, R.string.connections_whoop_scope_profile)
            .forEach { DataBullet(stringResource(it)) }
        DataNote(stringResource(R.string.connections_auto_sync))
    }
    DataNote(stringResource(R.string.whoop_reads_files))
    if (!personal) DataNote(stringResource(R.string.whoop_reads_no_sign_in))
}

/** A step with its number hanging beside it. The two are read out together. */
@Composable
private fun NumberedStep(number: Int, text: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            "$number", Modifier.widthIn(min = 28.dp),
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text, style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** A calendar Spartan can really read: what it asks for, then the button that asks. */
@Composable
private fun GoogleCalendar(connected: Boolean, onConnect: () -> Unit, onDisconnect: () -> Unit) {
    SpartanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(
                stringResource(R.string.connections_calendar_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            )
            DataNote(stringResource(R.string.connections_calendar_body))
            DataBullet(stringResource(R.string.connections_calendar_scope_freebusy))
            DataBullet(stringResource(R.string.connections_calendar_scope_events))
            SecondaryButton(
                stringResource(if (connected) R.string.connections_disconnect else R.string.connections_connect_calendar),
                if (connected) onDisconnect else onConnect, Modifier.padding(top = Spacing.sm).fillMaxWidth(),
            )
        }
    }
}

/**
 * Stops what is [inUse]. Sample data goes at once, because nothing is lost with it. The others say
 * what goes and what stays, and nothing happens on the way to that dialog.
 */
@Composable
private fun StopUsing(inUse: WhoopDisconnect, files: WhoopImportInfo?, enabled: Boolean, onStop: (WhoopDisconnect) -> Unit) {
    val warning = when {
        inUse == WhoopDisconnect.STOP_SAMPLE -> null
        inUse == WhoopDisconnect.SIGN_OUT -> stringResource(if (files == null) R.string.connections_sign_out else R.string.connections_sign_out_with_file)
        else -> files?.let { pluralStringResource(R.plurals.connections_disconnect_import_warning, it.days, it.days) }
    }
    // Tied to the warning, so a dialog about something that has changed since closes by itself.
    var asking by rememberSaveable(warning) { mutableStateOf(false) }
    val label = when (inUse) {
        WhoopDisconnect.SIGN_OUT -> R.string.whoop_sign_out
        WhoopDisconnect.REMOVE_IMPORT -> R.string.whoop_remove_files
        WhoopDisconnect.STOP_SAMPLE -> R.string.whoop_stop_sample
    }
    LastAction(stringResource(label), enabled) { if (warning == null) onStop(inUse) else asking = true }
    if (asking && warning != null) {
        val removes = inUse == WhoopDisconnect.REMOVE_IMPORT
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(if (removes) R.string.connections_remove_import_dialog_title else R.string.connections_disconnect_dialog_title)) },
            // Scrolls at large text sizes rather than cutting off what stays and what goes.
            text = { Text(warning, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(
                    onClick = { asking = false; onStop(inUse) },
                    colors = ButtonDefaults.textButtonColors(contentColor = if (removes) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
                ) { Text(stringResource(if (removes) R.string.connections_remove_import else R.string.whoop_sign_out_confirm)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** The quiet last thing on the page: starting the sample, or leaving what is in use. */
@Composable
private fun LastAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(
        onClick, Modifier.fillMaxWidth().heightIn(min = MinTouchTarget), enabled,
        colors = ButtonDefaults.textButtonColors(disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** How a WHOOP import went: under way, what arrived, or why it did not. Read out each time it changes. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WhoopImportResultCard(import: WhoopImportUiState, onDismiss: () -> Unit) {
    val (title, lines) = when {
        import.inProgress -> stringResource(R.string.connections_import_in_progress) to emptyList()
        import.failed -> stringResource(R.string.connections_import_failed_title) to listOf(
            when {
                import.failureMessage != null -> stringResource(import.failureMessage)
                import.failedButRecognized.isEmpty() -> stringResource(R.string.connections_import_failed_body)
                else -> stringResource(R.string.connections_import_needs_cycles_body, import.failedButRecognized.joinToString())
            },
        )
        import.summary != null -> stringResource(R.string.connections_import_success_title) to whatArrived(import.summary)
        else -> return
    }
    // Done, failed and under way each have their own color, and the title says which it is.
    val colors = MaterialTheme.colorScheme
    val (container, content) = when {
        import.inProgress -> colors.surfaceContainer to colors.onSurface
        import.failed -> colors.errorContainer to colors.onErrorContainer
        else -> colors.primary to colors.onPrimary
    }
    // The button that started this can be below the fold, so the outcome comes to the person.
    val inView = remember { BringIntoViewRequester() }
    LaunchedEffect(import) { inView.bringIntoView() }
    // "Dismiss" brings its own space below the word.
    val bottom = if (import.inProgress) Spacing.xl else Spacing.sm
    SpartanCard(
        Modifier.bringIntoViewRequester(inView), containerColor = container,
        contentPadding = PaddingValues(Spacing.xl, Spacing.xl, Spacing.xl, bottom),
    ) {
        Column(
            Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                // Said, not shown: a spinner would be the one thing on the page that never stops moving.
                if (import.inProgress) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
            },
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = content)
            lines.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading), color = content)
            }
        }
        if (!import.inProgress) {
            TextButton(
                onDismiss, Modifier.padding(top = Spacing.xs).heightIn(min = MinTouchTarget), contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = content),
            ) {
                Text(stringResource(R.string.connections_import_dismiss), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** What an import saved and from which days, then what it did not bring. */
@Composable
private fun whatArrived(summary: WhoopCsvImporter.Summary): List<String> {
    val counts = listOfNotNull(
        if (summary.days > 0) pluralStringResource(R.plurals.connections_import_days, summary.days, summary.days) else null,
        if (summary.workouts > 0) pluralStringResource(R.plurals.connections_import_workouts, summary.workouts, summary.workouts) else null,
        if (summary.journalDays > 0) pluralStringResource(R.plurals.connections_import_journal, summary.journalDays, summary.journalDays) else null,
    )
    val days = daysCovered(LocalDate.ofEpochDay(summary.firstDayEpoch)..LocalDate.ofEpochDay(summary.lastDayEpoch))
    return listOfNotNull(
        stringResource(R.string.connections_import_success_body, counts.joinToString(), days),
        if (summary.days == 0) stringResource(R.string.connections_workouts_only) else null,
        if (summary.skippedFiles.isNotEmpty()) stringResource(R.string.connections_import_skipped, summary.skippedFiles.joinToString()) else null,
    )
}

/** "Nov 20 to Dec 24", with the years only when they differ. No-break spaces keep each date on one line. */
internal fun daysCovered(days: ClosedRange<LocalDate>): String {
    val (first, last) = days.start to days.endInclusive
    val day = DateTimeFormatter.ofPattern(if (first.year == last.year) "MMM\u00A0d" else "MMM\u00A0d,\u00A0yyyy", Locale.getDefault())
    return if (first == last) day.format(first) else "${day.format(first)} to ${day.format(last)}"
}

/** What a WHOOP export never holds, so nothing here seems to promise it. */
private val ExportLeavesOut = listOf(R.string.more_export_missing_hr, R.string.more_export_missing_strength, R.string.more_export_missing_steps)

/** The same list under its own heading, for a page that shows it in the open. */
@Composable
internal fun ExportGaps() {
    Text(
        stringResource(R.string.more_export_missing_title), Modifier.padding(top = Spacing.xs).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
    )
    ExportLeavesOut.forEach { DataBullet(stringResource(it)) }
}

/**
 * "Imported Oct 24, 6:42 AM · data through Thu, Oct 23": when the last WHOOP files came in and
 * the newest day they hold. Null without an import: sample data and live syncs never stamp one.
 */
@Composable
internal fun whoopFreshnessStamp(state: MainUiState): String? {
    val clock = clockFormatter()
    val millis = state.whoopImportInfo?.importedAtMillis
        ?: state.lastSyncedAtMillis?.takeUnless { state.whoopSource == WhoopSource.LIVE } ?: return null
    val imported = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    val date = imported.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    val time = imported.format(clock)
    val through = state.whoopImportInfo?.lastDayEpoch ?: state.dataThroughEpochDay
    return if (through == null) stringResource(R.string.more_fresh_imported, date, time)
    else stringResource(R.string.more_fresh_imported_through, date, time, shortDay(through))
}

/** A quiet line of explanation, on WHOOP data and Privacy. */
@Composable
internal fun DataNote(text: String) =
    Text(
        text, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Heading),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** The same with a bullet. The bullet is decoration, so only the words are read out. */
@Composable
internal fun DataBullet(text: String) {
    Row {
        Text(
            "•", Modifier.padding(end = Spacing.sm).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DataNote(text)
    }
}
