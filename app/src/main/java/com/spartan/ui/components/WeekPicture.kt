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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.spartan.R
import com.spartan.ui.theme.Spacing
import com.spartan.ui.theme.dayScene
import com.spartan.ui.theme.todayColor
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DayMarkSize = 28.dp
private val TodayMarkSize = 40.dp

/** From under the day names to the bottom of the picture: the hills, and a strip of clear sky over them. */
private val HillsHeight = 96.dp

/**
 * The last days over the hills, oldest first and today last. A day with a completed action is a
 * filled disc with a check and any other an empty ring, so neither rests on colour. Today is the
 * sun: larger, and in its own colour. [days] ends [today] and draws only the days it knows. It is
 * one stop for TalkBack, which hears every date.
 */
@Composable
fun WeekPicture(days: List<Boolean>, today: LocalDate, modifier: Modifier = Modifier) {
    if (days.isEmpty()) return
    val dates = days.indices.map { today.minusDays((days.lastIndex - it).toLong()) }
    fun inWords(pattern: String) = dates.map { it.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault())) }
    val spoken = inWords("EEEE, MMM d").zip(days) { date, done ->
        stringResource(if (done) R.string.daybreak_action_done else R.string.daybreak_action_gap, date)
    }.joinToString(". ")
    val todayName = stringResource(R.string.chart_today)
    val style = MaterialTheme.typography.labelSmall
    val colors = MaterialTheme.colorScheme
    val scene = dayScene(null)
    BoxWithConstraints(
        modifier.fillMaxWidth()
            .clearAndSetSemantics { contentDescription = spoken }
            .drawWithCache {
                val ground = size.height - Ground.toPx()
                // The sky starts in the page's own colour, so the picture has no top edge.
                val sky = Brush.verticalGradient(listOf(scene.page, scene.sky.last()), endY = ground)
                val hills = hills(scene, ground, valley = size.width - pageGutter(size.width) - TodayMarkSize.toPx() / 2)
                onDrawBehind {
                    drawRect(sky)
                    hills()
                }
            }
            .padding(top = Spacing.xs, bottom = HillsHeight)
            .pageGutter(),
    ) {
        val measurer = rememberTextMeasurer()
        val shortNames = inWords("EEE").dropLast(1) + todayName
        val shortNamesFit = with(LocalDensity.current) {
            val widths = shortNames.sumOf { maxOf(measurer.measure(it, style).size.width, DayMarkSize.roundToPx()) }
            widths + Spacing.sm.roundToPx() * days.lastIndex <= constraints.maxWidth
        }
        val names = if (shortNamesFit) shortNames else inWords("EEEEE").dropLast(1) + todayName
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            days.forEachIndexed { i, done ->
                val isToday = i == days.lastIndex
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.height(TodayMarkSize), contentAlignment = Alignment.Center) { DayMark(done, isToday) }
                    Text(
                        names[i], style = style, color = if (isToday) colors.onSurface else colors.onSurfaceVariant,
                        maxLines = 1, softWrap = false, modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayMark(done: Boolean, isToday: Boolean) {
    val colors = MaterialTheme.colorScheme
    val size = if (isToday) TodayMarkSize else DayMarkSize
    val color = if (isToday) todayColor() else if (done) colors.primary else colors.outline
    Box(
        Modifier.size(size).then(if (done) Modifier.background(color, CircleShape) else Modifier.border(if (isToday) 3.dp else 2.dp, color, CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (done) Icon(Icons.Rounded.Check, contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(size * 0.7f))
    }
}
