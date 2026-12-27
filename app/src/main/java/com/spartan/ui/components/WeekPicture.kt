package com.spartan.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.TodayColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DayHeight = 56.dp
private val TodayHeight = 72.dp
private val DayGap = 6.dp

/**
 * The last days as large tiles, oldest first and today last. A day with a completed action is filled
 * and has a check; any other is an outline, a gap and never a miss, so neither rests on color. Today
 * is the taller one. It is never orange, which means "this needs you". [days] ends [today] and draws
 * only the days it knows. It is one stop for TalkBack, which hears every date.
 */
@Composable
internal fun WeekPicture(days: List<Boolean>, today: LocalDate, colors: TodayColors, modifier: Modifier = Modifier) {
    if (days.isEmpty()) return
    val dates = days.indices.map { today.minusDays((days.lastIndex - it).toLong()) }
    fun inWords(pattern: String) = dates.map { it.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())) }
    val spoken = inWords("EEEE, MMM d").zip(days) { date, done ->
        stringResource(if (done) R.string.daybreak_action_done else R.string.daybreak_action_gap, date)
    }.joinToString(". ")
    val shortNames = inWords("EEE").dropLast(1) + stringResource(R.string.chart_today)
    val style = MaterialTheme.typography.labelSmall
    BoxWithConstraints(modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken }) {
        val measurer = rememberTextMeasurer()
        val tile = (constraints.maxWidth - with(LocalDensity.current) { DayGap.roundToPx() } * days.lastIndex) / days.size
        val names = if (shortNames.all { measurer.measure(it, style).size.width <= tile }) shortNames else inWords("EEEEE")
        Row(horizontalArrangement = Arrangement.spacedBy(DayGap), verticalAlignment = Alignment.Bottom) {
            days.forEachIndexed { i, done ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    DayTile(done, colors, Modifier.fillMaxWidth().height(if (i == days.lastIndex) TodayHeight else DayHeight))
                    Text(names[i], Modifier.padding(top = Spacing.xs), style = style, color = colors.ink, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/** How strong an open day's outline is on the block, still 3:1 (TokenContrastTest). */
internal const val OPEN_DAY_ALPHA = 0.65f

@Composable
private fun DayTile(done: Boolean, colors: TodayColors, modifier: Modifier) {
    val shape = RoundedCornerShape(Radius.tile)
    Box(
        modifier.then(if (done) Modifier.background(colors.ink, shape) else Modifier.border(2.dp, colors.ink.copy(alpha = OPEN_DAY_ALPHA), shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (done) Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.fill, modifier = Modifier.size(24.dp))
    }
}
