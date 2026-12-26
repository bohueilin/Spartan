package com.spartan.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The import whose readings are on screen. Null for sample data and for a live sync. */
internal val MainUiState.importInUse: WhoopImportInfo?
    get() = whoopImportInfo?.takeIf { whoopSource == WhoopSource.IMPORT }

/** Green when the files reach today, amber when a newer export is needed. The icon says it without color. */
private class ImportLook(val container: Color, val content: Color, val icon: ImageVector)

@Composable
private fun importLook(files: WhoopImportInfo, today: LocalDate): ImportLook {
    val colors = MaterialTheme.colorScheme
    return if (files.lastDayEpoch >= today.toEpochDay()) ImportLook(colors.primaryContainer, colors.onPrimaryContainer, Icons.Outlined.CheckCircle)
    else ImportLook(colors.tertiaryContainer, colors.onTertiaryContainer, Icons.Outlined.Update)
}

/** "Sat, Dec 26, 10:12 AM". Null for files saved before Spartan kept the time. */
@Composable
internal fun importedWhen(files: WhoopImportInfo): String? {
    val clock = clockFormatter()
    val at = Instant.ofEpochMilli(files.importedAtMillis ?: return null).atZone(ZoneId.systemDefault())
    return stringResource(R.string.import_when, shortDay(at.toLocalDate().toEpochDay()), at.format(clock))
}

/** The last import, at the top of a tab. Pressing it opens WHOOP data. */
@Composable
internal fun ImportLabel(files: WhoopImportInfo, today: LocalDate, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // On the sky the pale green would disappear, so here up to date is solid.
    val look = importLook(files, today).let { if (it.container == colors.primaryContainer) ImportLook(colors.primary, colors.onPrimary, it.icon) else it }
    val text = importedWhen(files)?.let { stringResource(R.string.import_last_at, it) }
        ?: stringResource(R.string.whoop_in_use_files, shortDay(files.lastDayEpoch))
    Box(
        Modifier.heightIn(min = MinTouchTarget)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.import_open), onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier.background(look.container, CircleShape).padding(horizontal = Spacing.md, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Icon(look.icon, contentDescription = null, tint = look.content, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelMedium, color = look.content)
        }
    }
}

/**
 * The top of WHOOP data once files are in: when they came in, large, then how far they reach. The two
 * dates differ often, because an export made today can end yesterday.
 */
@Composable
internal fun ImportStatusCard(files: WhoopImportInfo, today: LocalDate) {
    val look = importLook(files, today)
    val reach = shortDay(files.lastDayEpoch)
    val imported = importedWhen(files)
    val current = files.lastDayEpoch >= today.toEpochDay()
    SpartanCard(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, containerColor = look.container) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Icon(look.icon, contentDescription = null, tint = look.content, modifier = Modifier.size(28.dp))
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (imported != null) {
                    Text(stringResource(R.string.import_last), style = MaterialTheme.typography.titleSmall, color = look.content)
                    Text(imported, style = MaterialTheme.typography.headlineSmall, color = look.content)
                }
                Text(
                    stringResource(if (current) R.string.import_reaches_today else R.string.import_reaches, reach),
                    style = MaterialTheme.typography.bodyLarge.copy(lineBreak = LineBreak.Heading), color = look.content,
                )
            }
        }
    }
}

/** An epoch day as "Thu, Dec 24" in the device's language. */
internal fun shortDay(epochDay: Long): String =
    LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("EEE, MMM d", Locale.getDefault()))
