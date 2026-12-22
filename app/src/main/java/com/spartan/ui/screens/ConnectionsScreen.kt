package com.spartan.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.BuildConfig
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.SecondaryButton
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.StatusPill
import com.spartan.ui.components.Tone
import com.spartan.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The confirmed action must survive a change of token state while a dialog is open. */
enum class WhoopDisconnect { SIGN_OUT, REMOVE_IMPORT, STOP_SAMPLE }

/**
 * Consent + integration management. Explains exactly what Spartan reads and why, in plain language,
 * before any connection. Least privilege: WHOOP read-only health scopes; Google Calendar free/busy
 * only (never event contents) unless the user opts into event creation.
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
    DetailPage(stringResource(R.string.connections_title), onBack) {
        Text(
            stringResource(R.string.connections_intro),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val personal = state.whoopSignInAvailable
        val signedIn = personal && state.whoopSignedIn
        val imported = state.whoopImportInfo
        val busy = state.whoopConnecting || state.whoopImport?.inProgress == true
        IntegrationCard(
            title = stringResource(R.string.connections_whoop_title),
            connected = signedIn || imported != null || (!personal && state.whoopConnected),
            isSample = !personal && imported == null && state.whoopIsMock,
            isImported = !signedIn && imported != null,
            body = if (personal) {
                stringResource(R.string.connections_whoop_body) + " " + stringResource(R.string.connections_auto_sync)
            } else stringResource(R.string.connections_whoop_import_body),
            scopes = if (!personal) listOf(
                stringResource(R.string.connections_import_data_summary),
            ) else listOf(
                stringResource(R.string.connections_whoop_scope_recovery),
                stringResource(R.string.connections_whoop_scope_cycles),
                stringResource(R.string.connections_whoop_scope_profile),
            ),
            connectLabel = stringResource(when {
                state.whoopConnecting -> R.string.connections_connecting
                personal -> R.string.connections_connect_whoop
                else -> R.string.connections_use_sample_data
            }),
            offerSignIn = personal && !signedIn,
            actionsEnabled = !busy,
            status = when {
                state.whoopNeedsReauth -> stringResource(R.string.connections_sign_in_again)
                signedIn && state.whoopSource == WhoopSource.IMPORT -> stringResource(R.string.connections_fallback)
                else -> null
            },
            onConnect = onConnectWhoop,
            onDisconnect = {
                onDisconnectWhoop(when {
                    signedIn -> WhoopDisconnect.SIGN_OUT
                    imported != null -> WhoopDisconnect.REMOVE_IMPORT
                    else -> WhoopDisconnect.STOP_SAMPLE
                })
            },
            secondaryActionLabel = stringResource(R.string.connections_import_whoop_csv),
            onSecondaryAction = onImportWhoopCsv,
            // Disabled mid-import: a re-pick would be silently discarded by the one-at-a-time guard.
            footer = {
                state.whoopImport?.let { WhoopImportResultCard(it, onDismissImportResult) }
                WhoopExportGuide(state)
            },
            disconnectWarning = when {
                signedIn && imported != null -> stringResource(R.string.connections_sign_out_with_file)
                signedIn -> stringResource(R.string.connections_sign_out)
                imported != null -> pluralStringResource(R.plurals.connections_disconnect_import_warning, imported.days, imported.days)
                else -> null
            },
        )

        IntegrationCard(
            title = stringResource(R.string.connections_calendar_title),
            connected = state.calendarConnected,
            isSample = state.calendarIsStub,
            body = stringResource(if (BuildConfig.USE_MOCK_CALENDAR) R.string.connections_calendar_sample_body else R.string.connections_calendar_body),
            scopes = if (BuildConfig.USE_MOCK_CALENDAR) listOf(
                stringResource(R.string.connections_sample_availability),
            ) else listOf(
                stringResource(R.string.connections_calendar_scope_freebusy),
                stringResource(R.string.connections_calendar_scope_events),
            ),
            // A stub build must not offer a button labeled "Connect" that connects nothing.
            connectLabel = if (state.calendarIsStub) stringResource(R.string.connections_use_sample_calendar) else stringResource(R.string.connections_connect_calendar),
            onConnect = onConnectCalendar,
            onDisconnect = onDisconnectCalendar,
        )

        Text(
            stringResource(if (!personal && BuildConfig.USE_MOCK_CALENDAR)
                R.string.connections_import_note else R.string.connections_phase_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SecondaryButton(stringResource(R.string.connections_privacy_button), onManagePrivacy, Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IntegrationCard(
    title: String,
    connected: Boolean,
    isSample: Boolean,
    body: String,
    scopes: List<String>,
    connectLabel: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    offerSignIn: Boolean = false,
    isImported: Boolean = false,
    status: String? = null,
    actionsEnabled: Boolean = true,
    /** Shown under the actions — WHOOP's export contract sits right beside its import button. */
    footer: (@Composable () -> Unit)? = null,
    /** Copy for a confirm step when disconnecting also discards data the user imported. */
    disconnectWarning: String? = null,
) {
    var confirmDisconnect by rememberSaveable(title, disconnectWarning) { mutableStateOf(false) }
    SpartanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                if (connected) {
                    // Honest provenance: sample/stub integrations never wear the CONNECTED chip.
                    if (isSample) {
                        SampleDataChip()
                    } else if (isImported) {
                        StatusPill(stringResource(R.string.connections_imported_chip), Tone.POSITIVE)
                    } else {
                        StatusPill(stringResource(R.string.connections_connected_chip), Tone.POSITIVE)
                    }
                }
            }
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.connections_requests_label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = Spacing.xs))
            scopes.forEach { BulletLine(it) }
            Spacer(Modifier.height(Spacing.sm))
            status?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (!connected || offerSignIn) {
                PrimaryButton(connectLabel, onConnect, Modifier.fillMaxWidth(), enabled = actionsEnabled)
            }
            if (connected) {
                // Disconnecting also removes imported data, so it asks first when there is
                // something to lose. Nothing is destroyed on the way to the dialog.
                SecondaryButton(
                    stringResource(R.string.connections_disconnect),
                    { if (disconnectWarning != null) confirmDisconnect = true else onDisconnect() },
                    Modifier.fillMaxWidth(),
                    enabled = actionsEnabled,
                )
            }
            if (secondaryActionLabel != null && onSecondaryAction != null) {
                SecondaryButton(secondaryActionLabel, onSecondaryAction, Modifier.fillMaxWidth(), enabled = actionsEnabled)
            }
            footer?.invoke()
        }
    }
    if (confirmDisconnect && disconnectWarning != null) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            // Removing an import deletes the file's records, so it says so instead of "Disconnect".
            title = { Text(stringResource(if (isImported) R.string.connections_remove_import_dialog_title else R.string.connections_disconnect_dialog_title)) },
            // Scrolls at large text sizes rather than cutting off what stays and what goes.
            text = { Text(disconnectWarning, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    onDisconnect()
                }) { Text(stringResource(if (isImported) R.string.connections_remove_import else R.string.connections_disconnect)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** Outcome of a WHOOP CSV import: progress, a summary of what landed, or a gentle failure. */
@Composable
internal fun WhoopImportResultCard(import: WhoopImportUiState, onDismiss: () -> Unit) {
    SpartanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            when {
                import.inProgress -> {
                    Text(
                        stringResource(R.string.connections_import_in_progress),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                        },
                    )
                    // The status is announced without a continuously looping animation.
                }
                import.failed -> {
                    Text(
                        stringResource(R.string.connections_import_failed_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (import.failureMessage != null) {
                            stringResource(import.failureMessage)
                        } else if (import.failedButRecognized.isEmpty()) {
                            stringResource(R.string.connections_import_failed_body)
                        } else {
                            stringResource(
                                R.string.connections_import_needs_cycles_body,
                                import.failedButRecognized.joinToString(),
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SecondaryButton(stringResource(R.string.connections_import_dismiss), onDismiss, Modifier.fillMaxWidth())
                }
                import.summary != null -> {
                    val summary = import.summary
                    val formatter = remember { DateTimeFormatter.ofPattern("MMM d") }
                    val start = LocalDate.ofEpochDay(summary.firstDayEpoch)
                    val end = LocalDate.ofEpochDay(summary.lastDayEpoch)
                    val range = if (start == end) formatter.format(start)
                        else if (start.year == end.year) "${formatter.format(start)} – ${formatter.format(end)}"
                        else "$start – $end"
                    val counts = listOfNotNull(
                        if (summary.days > 0) pluralStringResource(R.plurals.connections_import_days, summary.days, summary.days) else null,
                        if (summary.workouts > 0) pluralStringResource(R.plurals.connections_import_workouts, summary.workouts, summary.workouts) else null,
                        if (summary.journalDays > 0) pluralStringResource(R.plurals.connections_import_journal, summary.journalDays, summary.journalDays) else null,
                    )
                    Text(
                        stringResource(R.string.connections_import_success_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.connections_import_success_body, counts.joinToString(), range) +
                            if (summary.days == 0) " " + stringResource(R.string.connections_workouts_only) else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (summary.skippedFiles.isNotEmpty()) {
                        Text(
                            stringResource(
                                R.string.connections_import_skipped,
                                summary.skippedFiles.joinToString(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SecondaryButton(stringResource(R.string.connections_import_dismiss), onDismiss, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/**
 * WHOOP's export contract in plain language (research §2.2, §6.2): how to request one, when the
 * link arrives and expires, what Spartan reads, and what an export can't contain. Once data is
 * imported it leads with when that data arrived and how far it reaches.
 */
@Composable
private fun WhoopExportGuide(state: MainUiState) {
    whoopFreshnessStamp(state)?.let {
        Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = Spacing.xs))
    }
    Text(
        stringResource(R.string.more_export_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = Spacing.xs).semantics { heading() },
    )
    listOf(
        R.string.more_export_step_request,
        R.string.more_export_step_email,
        R.string.more_export_step_limit,
        R.string.more_export_step_reads,
    ).forEach { BulletLine(stringResource(it)) }
    ExportGaps()
}

/**
 * What a WHOOP export doesn't include (research §2.3) — said up front, so Spartan never seems to
 * promise a live chart or steps it cannot have. The API is not the export.
 */
@Composable
internal fun ExportGaps() {
    Text(
        stringResource(R.string.more_export_missing_title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = Spacing.xs).semantics { heading() },
    )
    listOf(
        R.string.more_export_missing_hr,
        R.string.more_export_missing_strength,
        R.string.more_export_missing_steps,
    ).forEach { BulletLine(stringResource(it)) }
}

/**
 * "Imported Oct 24, 6:42 AM · data through Thu, Oct 23": when the last WHOOP CSV import landed and
 * the newest day it holds. Null without an import — sample data and API syncs never stamp one.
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
        ?: return stringResource(R.string.more_fresh_imported, date, time)
    val day = LocalDate.ofEpochDay(through).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
    return stringResource(R.string.more_fresh_imported_through, date, time, day)
}

/** One bulleted line; the bullet is decorative, so TalkBack reads only the text. */
@Composable
private fun BulletLine(text: String) {
    Row {
        Text(
            "•",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = Spacing.sm).clearAndSetSemantics {},
        )
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
