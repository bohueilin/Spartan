package com.spartan.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.data.whoop.WhoopSource
import com.spartan.ui.components.SpartanCard
import com.spartan.ui.components.saidAlready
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

/**
 * The two facts at the top of Today and Insights, never merged: when files last came in, and the newest day they hold. One button
 * that opens WHOOP data. A file saved before Spartan kept the time still has a newest day.
 */
@Composable
internal fun ImportDates(files: WhoopImportInfo, onClick: () -> Unit) {
    val ink = LocalContentColor.current
    val imported = files.importedAtMillis?.let { shortDay(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()) }
        ?: stringResource(R.string.today_import_unknown)
    val newest = shortDay(files.lastDayEpoch)
    val spoken = stringResource(
        R.string.today_import_a11y, importedWhen(files) ?: imported, newest,
    )
    val shape = RoundedCornerShape(16.dp)
    val facts: @Composable (Modifier) -> Unit = { modifier ->
        listOf(R.string.import_last to imported, R.string.today_newest_reading to newest).forEach { (label, value) ->
            Column(modifier) {
                Text(stringResource(label), Modifier.saidAlready(), style = MaterialTheme.typography.bodySmall)
                Text(value, Modifier.saidAlready(), style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    val box = Modifier.fillMaxWidth().clip(shape).border(2.dp, ink, shape)
        .clickable(role = Role.Button, onClickLabel = stringResource(R.string.import_open), onClick = onClick)
        .semantics { contentDescription = spoken }
        .heightIn(min = MinTouchTarget).padding(horizontal = 14.dp, vertical = Spacing.sm)
    if (LocalDensity.current.fontScale > 1.3f) Column(box) { facts(Modifier.padding(vertical = 2.dp)) } else Row(box) { facts(Modifier.weight(1f)) }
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
