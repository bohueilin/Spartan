package com.spartan.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.domain.engine.Signal
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.todayColor
import kotlin.math.abs
import kotlin.math.sign

/** One reading for [UsualRows]. [note] is what the plan did about it, if anything. */
@Immutable
class UsualReading(
    val name: String,
    val value: String,
    /** From [usualOffset]; null while the usual is still being learned, which draws no dot. */
    val offset: Float?,
    /** The whole row in words, with "above", "within" or "below your usual". */
    val spoken: String,
    val onClickLabel: String,
    val onClick: () -> Unit,
    val note: String? = null,
)

/** Where a reading sits: 0 is the middle of the person's usual, 1 its high edge and -1 its low edge. */
internal fun usualOffset(signal: Signal): Float? {
    val low = signal.normalLow ?: return null
    val high = signal.normalHigh ?: return null
    // Every recent day the same leaves no width to measure in, but still has a higher and a lower.
    val half = ((high - low) / 2).coerceAtLeast(0.001)
    return ((signal.latest - (low + high) / 2) / half).toFloat()
}

/** This far from the middle, in half-usuals, the dot has reached the end of its track. */
private const val FAR = 4f

/**
 * An [usualOffset] in px from the middle of the track. A reading inside the usual is drawn wholly
 * inside the band ([half] wide each side) and one outside it wholly outside, so a near miss can
 * never look like the opposite of its word.
 */
internal fun usualX(offset: Float, half: Float, end: Float, radius: Float): Float {
    val distance = abs(offset)
    if (distance <= 1f) return offset * (half - radius)
    val nearest = half + radius * 1.4f
    val farthest = end - radius
    return offset.sign * (nearest + (farthest - nearest) * ((distance - 1f) / (FAR - 1f)).coerceAtMost(1f))
}

/** Half the band's width as a share of the track. */
private const val BAND = 0.19f

/**
 * Today's readings against the person's own usual: one band runs down every row and each row's dot
 * is today, so what is out of the ordinary shows before a number is read. The band is the same width
 * for every reading because it means "usual for you", not an amount. Rows are single buttons.
 *
 * With a [UsualReading.note] on any row, a third column says what the plan did about it. Large text
 * puts the track under the words instead of beside them.
 */
@Composable
fun UsualRows(readings: List<UsualReading>, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val stacked = LocalDensity.current.fontScale > 1.3f
    val notes = readings.any { it.note != null }
    val words = if (stacked) 0f else if (notes) 0.35f else 0.44f
    val track = if (stacked) 1f else if (notes) 0.25f else 0.56f
    val label = MaterialTheme.typography.labelSmall
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}.padding(bottom = Spacing.xs), verticalAlignment = Alignment.Bottom) {
            if (!stacked) Spacer(Modifier.weight(words))
            Row(Modifier.weight(track), horizontalArrangement = if (notes) Arrangement.Center else Arrangement.SpaceBetween) {
                if (!notes) Text(stringResource(R.string.usual_lower), style = label, color = colors.onSurfaceVariant)
                Text(stringResource(R.string.usual_middle), style = label, color = colors.onSurface)
                if (!notes) Text(stringResource(R.string.usual_higher), style = label, color = colors.onSurfaceVariant)
            }
            if (notes && !stacked) {
                Text(
                    stringResource(R.string.usual_in_plan), Modifier.weight(1f - words - track).padding(start = Spacing.md),
                    style = label, color = colors.onSurface,
                )
            }
        }
        val band = colors.primaryContainer
        Column(
            Modifier.fillMaxWidth().drawBehind {
                val half = size.width * track * BAND
                val middle = size.width * (words + track / 2)
                drawRoundRect(band, Offset(middle - half, 0f), Size(half * 2, size.height), CornerRadius(12.dp.toPx()))
            },
        ) {
            readings.forEach { UsualRow(it, stacked, words, track) }
        }
    }
}

@Composable
private fun UsualRow(reading: UsualReading, stacked: Boolean, words: Float, track: Float) {
    val colors = MaterialTheme.colorScheme
    val open = Modifier
        .clickable(onClickLabel = reading.onClickLabel, role = Role.Button, onClick = reading.onClick)
        .semantics { contentDescription = reading.spoken }
    val name: @Composable () -> Unit = {
        Text(reading.name, Modifier.saidAlready(), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        Text(reading.value, Modifier.saidAlready(), style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
        if (reading.offset == null) {
            Text(stringResource(R.string.signal_learning), Modifier.saidAlready(), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
    val note: @Composable (Modifier) -> Unit = {
        Text(reading.note.orEmpty(), it, style = MaterialTheme.typography.bodySmall, color = colors.onSurface)
    }
    if (stacked) {
        Column(open.fillMaxWidth().padding(vertical = Spacing.md)) {
            name()
            Track(reading.offset, Modifier.fillMaxWidth().height(32.dp))
            reading.note?.let { Text(stringResource(R.string.usual_in_plan_named, it), style = MaterialTheme.typography.bodySmall, color = colors.onSurface) }
        }
        return
    }
    Row(open.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(words)) { name() }
        Track(reading.offset, Modifier.weight(track).height(32.dp))
        if (words + track < 1f) note(Modifier.weight(1f - words - track).padding(start = Spacing.md))
    }
}

/** A hairline with today's dot. No dot at all while the usual is still being learned. */
@Composable
private fun Track(offset: Float?, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.outlineVariant
    val dot = todayColor()
    Canvas(modifier) {
        drawLine(line, Offset(0f, center.y), Offset(size.width, center.y), 1.dp.toPx())
        if (offset != null) {
            val radius = 7.dp.toPx()
            drawCircle(dot, radius, Offset(center.x + usualX(offset, size.width * BAND, size.width / 2, radius), center.y))
        }
    }
}
