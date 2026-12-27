package com.spartan.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.DetailScaffold
import com.spartan.ui.components.saidAlready
import com.spartan.ui.components.GroupRow
import com.spartan.ui.components.PageGutter
import com.spartan.ui.components.PageWidth
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SectionHeader
import com.spartan.ui.theme.Spacing
import java.text.DecimalFormatSymbols
import java.time.LocalDate

/** Metrics that come from the wearable rather than a lab or a tape measure. */
private val WEARABLE = SignalEngine.DAILY.toSet() + MetricType.ENERGY_KCAL + MetricType.SLEEP_DURATION

/** Results that describe the body rather than the blood. */
private val BODY = setOf(MetricType.WEIGHT, MetricType.WAIST_CIRCUMFERENCE, MetricType.BMI, MetricType.WAIST_TO_HEIGHT_RATIO)

/** What the form also takes that is neither a lab nor a measure of the body. */
private val OTHER = setOf(MetricType.EXERCISE_MINUTES, MetricType.STRENGTH_SESSIONS, MetricType.CUSTOM)

/** The newest entry of one kind, which has no value while it is awaited, and the newest value before it. */
internal class LabResult(val latest: MetricReading, val previous: MetricReading?)

/** Every result the person has added, in one fixed order. An entry dated ahead never stands in for a recorded one. */
internal fun labResults(state: MainUiState, today: LocalDate): List<LabResult> =
    state.assessments.filter { it.reading.type !in WEARABLE && it.reading.type !in HIDDEN_METRICS }.sortedBy { it.reading.type }.mapNotNull { assessment ->
        val entries = metricDisplayHistory(metricHistory(assessment.reading.type, state.readings), today, assessment)
        entries.firstOrNull()?.let { latest -> LabResult(latest, entries.drop(1).firstOrNull { it.value != null }) }
    }

/** What the person has measured, and when. Their own numbers only: no class, no range and no direction. */
@Composable
fun LabResultsScreen(
    state: MainUiState,
    onOpenMetric: (MetricType) -> Unit,
    onAddLabResult: () -> Unit,
    onOpenConnections: () -> Unit,
    onBack: () -> Unit,
) {
    val today = rememberCurrentDay()
    val all = labResults(state, today)
    val (measured, waiting) = all.partition { it.latest.value != null }
    val groups = listOf(
        R.string.labs_group_labs to measured.filter { it.latest.type !in BODY + OTHER },
        R.string.labs_group_body to measured.filter { it.latest.type in BODY },
        R.string.labs_group_other to measured.filter { it.latest.type in OTHER },
        R.string.labs_group_waiting to waiting,
    ).filter { (_, results) -> results.isNotEmpty() }
    DetailScaffold(
        stringResource(R.string.labs_title), onBack,
        bottomBar = { BottomButton(stringResource(R.string.insights_add_result), onAddLabResult) },
        intro = stringResource(if (all.isEmpty()) R.string.labs_empty else R.string.labs_intro),
        onSampleData = onOpenConnections.takeIf { all.any { it.latest.isSampleReading || it.previous?.isSampleReading == true } },
    ) {
        items(groups, key = { (title, _) -> title }) { (title, results) ->
            Column {
                SectionHeader(stringResource(title))
                RowGroup { results.forEach { result -> ResultRow(result, today) { onOpenMetric(result.latest.type) } } }
            }
        }
        if (all.isNotEmpty()) item(key = "care") { HealthcareLine() }
    }
}

@Composable
private fun ResultRow(result: LabResult, today: LocalDate, onOpen: () -> Unit) {
    val type = result.latest.type
    val fullName = when (type) {
        MetricType.APOB -> stringResource(R.string.labs_full_apob)
        MetricType.LPA -> stringResource(R.string.labs_full_lpa)
        MetricType.CAC -> stringResource(R.string.labs_full_cac)
        else -> null
    }
    val value = result.latest.value?.let { formatMetricValue(it, type) }
    val notBack = stringResource(R.string.labs_not_back)
    val day = shortDate(result.latest.recordedAt, today)
    val before = result.previous?.value?.let { stringResource(R.string.labs_before, formatMetricValue(it, type)) }
    ValueRow(
        type.label, listOfNotNull(fullName, day, before),
        spoken = listOfNotNull(type.label, fullName, value ?: notBack, day, before).joinToString(stringResource(R.string.glossary_a11y_separator)),
        onClickLabel = stringResource(R.string.checkin_open_metric, type.label), onClick = onOpen,
    ) {
        if (value != null) Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        else Text(notBack, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A [GroupRow] that ends in a [value]: the value moves under the words when the two do not fit side
 * by side. The row is read out as [spoken], which puts the number before its date.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ValueRow(title: String, lines: List<String>, spoken: String, onClickLabel: String, onClick: () -> Unit, value: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    FlowRow(
        Modifier.fillMaxWidth()
            .background(colors.surfaceContainer, RoundedCornerShape(4.dp))
            .clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken }
            .heightIn(min = 64.dp)
            .padding(horizontal = Spacing.xl, vertical = Spacing.md),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterVertically),
    ) {
        Column(Modifier.padding(end = Spacing.lg).align(Alignment.CenterVertically)) {
            Text(title, Modifier.saidAlready(), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            lines.forEach { Text(it, Modifier.saidAlready(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
        }
        Box(Modifier.align(Alignment.CenterVertically)) { value() }
    }
}

/** Who to ask about any of these numbers. */
@Composable
internal fun HealthcareLine() = Text(
    stringResource(R.string.v2_healthcare_prompt), Modifier.padding(top = Spacing.sm),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** A page's one filled button, as wide as its rows however wide the window. */
@Composable
private fun BottomButton(text: String, onClick: () -> Unit) = Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    PrimaryButton(text, onClick, Modifier.widthIn(max = PageWidth - PageGutter * 2).fillMaxWidth())
}

/**
 * Adds a result, or corrects [initialReading]. [onSave] says whether it took the value: a refused one
 * stays on the page, with the reason under it and the cursor back in the field.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AddMetricScreen(
    initialReading: MetricReading? = null,
    onSave: (MetricType, String, String) -> Boolean,
    onDone: () -> Unit,
) {
    // Values are typed the way the app writes them, with the phone's own decimal mark.
    val decimalMark = DecimalFormatSymbols.getInstance().decimalSeparator
    var type by rememberSaveable(initialReading?.id) { mutableStateOf(initialReading?.type ?: MetricType.FASTING_GLUCOSE) }
    var value by rememberSaveable(initialReading?.id) {
        mutableStateOf(initialReading?.value?.toString().orEmpty().removeSuffix(".0").replace('.', decimalMark))
    }
    var note by rememberSaveable(initialReading?.id) { mutableStateOf(initialReading?.note.orEmpty()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    val blankAllowed = type in setOf(MetricType.APOB, MetricType.LPA, MetricType.CAC)
    val valueField = remember { FocusRequester() }
    val wholeField = remember { BringIntoViewRequester() }
    // The reason makes the field taller, which on a small phone puts it behind the keyboard.
    LaunchedEffect(refused) { if (refused) wholeField.bringIntoView() }

    fun save() {
        val number = value.trim().replace(decimalMark, '.')
        // Only an empty field means "not back yet", never text that could not be read.
        val readable = number.isEmpty() || number.toDoubleOrNull()?.isFinite() == true
        if (readable && onSave(type, number, note)) {
            onDone()
        } else {
            refused = true
            valueField.requestFocus()
        }
    }

    // Save stays above the keyboard.
    Box(Modifier.imePadding()) {
        DetailScaffold(
            stringResource(if (initialReading == null) R.string.insights_add_result else R.string.result_edit_title), onDone,
            bottomBar = { BottomButton(stringResource(R.string.common_save), ::save) },
            intro = if (initialReading == null) stringResource(R.string.result_today)
            else stringResource(R.string.result_from, shortDate(initialReading.recordedAt, rememberCurrentDay())),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    MetricMenu(type) { type = it; refused = false }
                    OutlinedTextField(
                        value, { value = it; refused = false }, Modifier.fillMaxWidth().focusRequester(valueField).bringIntoViewRequester(wholeField),
                        textStyle = MaterialTheme.typography.headlineLarge,
                        label = { Text(stringResource(R.string.metrics_value_label)) },
                        suffix = { Text(type.unit) },
                        isError = refused,
                        supportingText = if (!refused && !blankAllowed) null else {
                            {
                                Column {
                                    if (refused) Text(stringResource(if (type.unit.isEmpty()) R.string.result_error else R.string.result_error_unit))
                                    if (blankAllowed) Text(stringResource(R.string.result_blank_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        singleLine = true,
                    )
                    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.metrics_note_label)) })
                }
            }
        }
    }
}

/** What was measured. Blood pressure is not offered; a reading already stored keeps its type. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetricMenu(type: MetricType, onPick: (MetricType) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(
            type.label, {}, Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true,
            label = { Text(stringResource(R.string.result_type)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
        )
        ExposedDropdownMenu(open, { open = false }) {
            // Labs come first because they are in none of the three groups.
            MetricType.entries.filterNot { it in HIDDEN_METRICS }.sortedBy { metric -> listOf(BODY, OTHER, WEARABLE).indexOfFirst { metric in it } }
                .forEach { DropdownMenuItem({ Text(it.label) }, { onPick(it); open = false }) }
        }
    }
}
