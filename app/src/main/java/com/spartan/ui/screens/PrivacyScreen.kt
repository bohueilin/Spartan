package com.spartan.ui.screens

import androidx.annotation.PluralsRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.spartan.BuildConfig
import com.spartan.R
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.DisclosureRow
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.theme.Spacing
import java.net.URI
import java.time.LocalDate

/** How much of the file is shown as it is. Enough to see what it looks like; sharing still sends all of it. */
private const val FIRST_LINES = 12

/**
 * Privacy: whether one's data is safe, and how to take it or erase it. Kept short, because people
 * read this page while they decide whether to trust the app. The rest is there to be opened.
 */
@Composable
fun PrivacyScreen(
    state: MainUiState,
    onShare: (String) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
    policyUrl: String = BuildConfig.SPARTAN_PRIVACY_POLICY_URL,
) {
    val policy = remember(policyUrl) { configuredPrivacyPolicyUrl(policyUrl) }
    DetailPage(stringResource(R.string.privacy_title), onBack) {
        Fact(Icons.Outlined.PhoneAndroid, R.string.privacy_fact_here)
        Fact(Icons.Outlined.VisibilityOff, R.string.privacy_fact_unwatched)
        Fact(Icons.Outlined.Share, R.string.privacy_fact_sharing)

        PrimaryButton(stringResource(R.string.privacy_share_export), { onShare(state.exportText) }, Modifier.padding(top = Spacing.md).fillMaxWidth())
        DataNote(stringResource(R.string.privacy_share_note))

        RowGroup(Modifier.padding(top = Spacing.md)) {
            DisclosureRow(stringResource(R.string.privacy_export_preview)) { FileContents(state.exportText) }
            DisclosureRow(stringResource(R.string.privacy_in_and_out)) {
                DataNote(stringResource(R.string.privacy_comes_in))
                DataNote(stringResource(R.string.privacy_goes_out))
            }
            policy?.let { PolicyRow(it) }
        }
        DeleteMyData(onDelete)
        if (state.showsSampleData) {
            Spacer(Modifier.height(Spacing.xs)) // so it never reads as a note on the button above
            DataNote(stringResource(R.string.privacy_sample_apart))
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, words: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.lg), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(words), style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** Only for a real link. One that will not open says so in its own row. */
@Composable
private fun PolicyRow(url: String) {
    val browser = LocalUriHandler.current
    var failed by remember { mutableStateOf(false) }
    GroupRow(
        stringResource(R.string.privacy_read_policy), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        subtitle = if (failed) stringResource(R.string.privacy_policy_open_failed) else null,
        onClick = { failed = runCatching { browser.openUri(url) }.isFailure },
        onClickLabel = stringResource(R.string.privacy_open_policy),
    )
}

/** What the file holds in plain words, then how it starts, exactly as it is. */
@Composable
private fun FileContents(export: String) {
    val contents = remember(export) { exportContents(export) }
    if (contents.isEmpty()) DataNote(stringResource(R.string.privacy_file_empty))
    contents.forEach { records ->
        val words = pluralStringResource(records.kind.words, records.count, records.count)
        val what = if (records.sample) stringResource(R.string.privacy_file_sample, words) else words
        DataBullet(listOfNotNull(what, records.days?.let(::daysCovered)).joinToString())
    }
    if (export.isEmpty()) return
    val lines = export.trimEnd('\n').lines() // the last newline is not a line of its own
    Text(
        stringResource(R.string.privacy_file_start), Modifier.padding(top = Spacing.sm).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
    )
    // Scrolls sideways, so a row of the file stays one row and no word is broken.
    Text(
        lines.take(FIRST_LINES).joinToString("\n").trimEnd(), Modifier.horizontalScroll(rememberScrollState()),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false,
    )
    val more = lines.size - FIRST_LINES
    if (more > 0) DataNote(pluralStringResource(R.plurals.privacy_export_more, more, more))
}

/** Outlined in the error colour, so it never looks like the export above it. Nothing goes until the dialog's own Delete. */
@Composable
private fun DeleteMyData(onDelete: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val error = MaterialTheme.colorScheme.error
    OutlinedButton(
        onClick = { asking = true },
        modifier = Modifier.padding(top = Spacing.md).fillMaxWidth().heightIn(min = 56.dp),
        shape = CircleShape,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = error),
        border = BorderStroke(1.dp, error),
    ) { Text(stringResource(R.string.privacy_delete_data), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.privacy_delete_dialog_title)) },
            // Scrolls at large text sizes rather than cutting off what goes and what stays.
            text = { Text(stringResource(R.string.privacy_delete_dialog_text), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { asking = false; onDelete() }, colors = ButtonDefaults.textButtonColors(contentColor = error)) {
                    Text(stringResource(R.string.privacy_delete))
                }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** The kinds of record the exported file can hold, in the order they are listed. Readings share one section; the rest have their own. */
internal enum class ExportedKind(@PluralsRes val words: Int, val section: String? = null) {
    READING(R.plurals.privacy_file_readings),
    BLOOD_PRESSURE(R.plurals.privacy_file_blood_pressure),
    LAB(R.plurals.privacy_file_labs),
    BODY(R.plurals.privacy_file_body),
    WORKOUT(R.plurals.privacy_file_workouts, "Workout logs"),
    REFLECTION(R.plurals.privacy_file_reflections, "Reflections"),
    GOAL(R.plurals.privacy_file_goals, "Goals"),
    TARGET(R.plurals.privacy_file_targets, "Targets"),
    WINDOW(R.plurals.privacy_file_windows, "Pressure windows"),
    PLAN_CHANGE(R.plurals.privacy_file_plan_changes, "Plan overrides"),
    REMINDER(R.plurals.privacy_file_reminders, "Reminders"),
    OTHER(R.plurals.privacy_file_other),
    PROFILE(R.plurals.privacy_file_profile, "Profile"),
    PLAN_SETTINGS(R.plurals.privacy_file_plan_settings, "Plan settings"),
    CHECK_IN(R.plurals.privacy_file_check_in, "Weekly check-in"),
}

/** How many records of one kind the file holds, and the days they cover when they have days. */
internal data class ExportedRecords(val kind: ExportedKind, val sample: Boolean, val count: Int, val days: ClosedRange<LocalDate>?)

/** What the file holds, counted from the file itself, so the page never claims more or less than is shared. */
internal fun exportContents(export: String): List<ExportedRecords> =
    rowsBySection(export)
        .flatMap { (section, rows) -> rows.map { row -> kindOf(section, row) to row } }
        .groupBy({ (kindAndSample, _) -> kindAndSample }, { (_, row) -> row })
        .map { (kindAndSample, rows) ->
            val (kind, sample) = kindAndSample
            val days = rows.mapNotNull { row -> DayOfRow.find(row)?.let { LocalDate.parse(it.groupValues[1]) } }
            ExportedRecords(kind, sample, rows.size, if (days.isEmpty()) null else days.min()..days.max())
        }
        .sortedWith(compareBy({ it.kind }, { it.sample }))

private val SectionName = Regex("""\[(.+)]""")

/** A row's day comes first, or right after its id. */
private val DayOfRow = Regex("""^(?:\d+,)?(\d{4}-\d\d-\d\d)""")

/** These are plain lines. Every other section is CSV: column names, then a row for each record. */
private val PlainSections = setOf("Goals", "Pressure windows")

private fun rowsBySection(export: String): Map<String, List<String>> {
    val sections = mutableMapOf<String, MutableList<String>>()
    var section = ""
    var open = "" // a row whose quoted note goes on in the next line
    export.lineSequence().forEach { line ->
        val row = open + line
        val goesOn = section !in PlainSections && row.count { it == '"' } % 2 == 1
        val name = SectionName.matchEntire(row)?.groupValues?.get(1)
        when {
            goesOn -> Unit
            name != null -> section = name
            row.isNotEmpty() -> sections.getOrPut(section, ::mutableListOf) += row
        }
        open = if (goesOn) "$row\n" else ""
    }
    return (sections - "").mapValues { (name, rows) -> if (name in PlainSections) rows else rows.drop(1) }
}

/** What a row is, and whether it is a made-up one. */
private fun kindOf(section: String, row: String): Pair<ExportedKind, Boolean> {
    if (section != "Metrics") return (ExportedKind.entries.find { it.section == section } ?: ExportedKind.OTHER) to false
    val fields = row.split(',') // id, date, type, value, unit, note
    val type = MetricType.entries.find { it.name == fields[2] } ?: MetricType.CUSTOM
    val kind = when (type) {
        MetricType.RECOVERY_SCORE, MetricType.HRV_RMSSD, MetricType.RESTING_HEART_RATE, MetricType.RESPIRATORY_RATE, MetricType.SLEEP_PERFORMANCE,
        MetricType.SLEEP_DURATION, MetricType.SLEEP_DEBT, MetricType.DAY_STRAIN, MetricType.ENERGY_KCAL -> ExportedKind.READING
        MetricType.SYSTOLIC_BP, MetricType.DIASTOLIC_BP -> ExportedKind.BLOOD_PRESSURE
        MetricType.FASTING_GLUCOSE, MetricType.TRIGLYCERIDES, MetricType.HDL_C, MetricType.TG_HDL_RATIO, MetricType.VITAMIN_D_25OH,
        MetricType.APOB, MetricType.LPA, MetricType.CAC -> ExportedKind.LAB
        MetricType.WEIGHT, MetricType.WAIST_CIRCUMFERENCE, MetricType.BMI, MetricType.WAIST_TO_HEIGHT_RATIO -> ExportedKind.BODY
        MetricType.EXERCISE_MINUTES, MetricType.STRENGTH_SESSIONS, MetricType.CUSTOM -> ExportedKind.OTHER
    }
    return kind to MetricReading(type, value = null, recordedAt = LocalDate.MIN, note = fields[5]).isSampleReading
}

/** Basic link validation only. Public accessibility and policy ownership are release checks. */
internal fun configuredPrivacyPolicyUrl(value: String): String? {
    val candidate = value.trim().takeIf { it.isNotEmpty() } ?: return null
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    return candidate.takeIf { uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null }
}
