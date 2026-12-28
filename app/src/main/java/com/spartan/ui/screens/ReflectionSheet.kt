package com.spartan.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.spartan.R
import com.spartan.domain.model.ReflectionMood
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing

/**
 * The optional end-of-day reflection: how the day felt, and a line of the person's own words if they
 * like. Not a score and not a prompt to do better: the three moods are equal choices, and closing it
 * costs nothing. Offered at most once a day, in the app only.
 * [initialMood], the last saved answer, comes picked, so a day like the last is one press on Save.
 * An unsaved answer belongs to [day]: a sheet left open until the next evening starts again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReflectionSheet(
    day: Long,
    onSave: (ReflectionMood, String) -> Unit,
    onDismiss: () -> Unit,
    initialMood: ReflectionMood? = null,
) {
    var mood by key(day) { rememberSaveable { mutableStateOf(initialMood) } }
    var note by key(day) { rememberSaveable { mutableStateOf("") } }
    SpartanSheet(
        stringResource(R.string.reflection_title), onDismiss,
        actions = {
            SheetActions(
                stringResource(R.string.reflection_save), { mood?.let { onSave(it, note) } },
                stringResource(R.string.reflection_not_tonight), onDismiss, mainEnabled = mood != null,
            )
        },
    ) {
        Lead(stringResource(R.string.reflection_body))
        FlowRow(
            Modifier.padding(top = Spacing.xl).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            // Large text gives each word a line of its own.
            maxItemsInEachRow = if (LocalDensity.current.fontScale > 1.3f) 1 else 3,
        ) {
            ReflectionMood.entries.forEach { ChoiceTile(moodLabel(it), picked = it == mood, onPick = { mood = it }, Modifier.weight(1f)) }
        }
        if (initialMood != null && mood == initialMood) Note(stringResource(R.string.more_reflection_prefilled))
        OutlinedTextField(
            note, { note = it.take(140) }, Modifier.fillMaxWidth().padding(top = Spacing.lg),
            label = { Text(stringResource(R.string.reflection_note_label)) },
            placeholder = { Text(stringResource(R.string.reflection_note_prompt)) },
            singleLine = true,
        )
    }
}

private fun moodLabel(mood: ReflectionMood): Int = when (mood) {
    ReflectionMood.TOUGH -> R.string.reflection_mood_tough
    ReflectionMood.OKAY -> R.string.reflection_mood_okay
    ReflectionMood.STRONG -> R.string.reflection_mood_strong
}

/** One of three equal answers. The picked one shows as a check as well as the fill. */
@Composable
internal fun ChoiceTile(@StringRes label: Int, picked: Boolean, onPick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(Radius.tile))
            .background(if (picked) colors.primaryContainer else colors.surfaceContainer)
            .selectable(picked, role = Role.RadioButton, onClick = onPick)
            .padding(vertical = Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (picked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, contentDescription = null,
            tint = if (picked) colors.primary else colors.outline,
        )
        Text(
            stringResource(label), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium, color = if (picked) colors.onPrimaryContainer else colors.onSurface,
        )
    }
}
