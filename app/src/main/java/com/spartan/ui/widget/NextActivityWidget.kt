package com.spartan.ui.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.spartan.R
import com.spartan.data.local.HealthDao
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PreferencesStore
import com.spartan.data.local.toDomain
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.VerdictEngine
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.engine.inDayOrder
import com.spartan.domain.engine.isGentlePlan
import com.spartan.domain.engine.nextOpen
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.ReadinessBand
import com.spartan.ui.screens.planFinished
import com.spartan.ui.screens.todayAnswer
import com.spartan.ui.theme.todayBlockColors
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/**
 * The widget's verdict line: today's WHOOP recovery as its colour word and number together, never
 * colour alone. [isSample] marks a reading from the sample feed, which the widget says out loud.
 */
internal data class WidgetVerdict(val zone: RecoveryZone, val recoveryScore: Int, val isSample: Boolean)

/** Look up only the source that generated this morning's verdict. A fallback export can
 * have a different score from the latest synced metric retained in personal history. */
internal suspend fun currentWidgetVerdict(dao: HealthDao, prefs: PreferencesStore, today: Long): WidgetVerdict? =
    when (prefs.verdictSource(today).first()) {
        WhoopSource.NONE -> null
        WhoopSource.SAMPLE -> widgetVerdict(dao.recoveryFrom(today, HealthRepository.SAMPLE_WHOOP_NOTE))
        WhoopSource.LIVE -> widgetVerdict(dao.recoveryFrom(today, "WHOOP"))
        WhoopSource.IMPORT -> dao.importedCyclesOn(listOf(today)).singleOrNull()?.recoveryScore
            ?.takeIf { it in 0..100 }?.let { WidgetVerdict(RecoveryZone.of(it), it, isSample = false) }
    }


internal fun widgetVerdict(todaysRecovery: MetricEntryEntity?): WidgetVerdict? {
    val reading = todaysRecovery ?: return null
    val score = reading.value?.takeIf { it.isFinite() }?.roundToInt()?.coerceIn(0, 100) ?: return null
    return WidgetVerdict(
        zone = RecoveryZone.of(score),
        recoveryScore = score,
        isSample = reading.note == HealthRepository.SAMPLE_WHOOP_NOTE,
    )
}

/**
 * Home-screen widget: Today's poster in small, in the same color for the same day. It says the zone and
 * score, then the next thing to do, and a taller one opens with Today's answer. Read-only; tapping opens
 * Today (spartan://today). Refreshed by [com.spartan.data.reminder.DailyPlanRefreshWorker], after changes
 * in the app and by the standard widget update period.
 */
class NextActivityWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NextActivityWidget()
}

private val Short = DpSize(180.dp, 60.dp)
internal val Tall = DpSize(180.dp, 120.dp)

class NextActivityWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(Short, Tall))

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun healthDao(): HealthDao
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = EntryPointAccessors
            .fromApplication(context, WidgetEntryPoint::class.java)
            .healthDao()
        val prefs = PreferencesStore(context)
        val today = LocalDate.now().toEpochDay()
        val activities = runCatching {
            if (!prefs.onboardingComplete.first()) emptyList()
            else dao.observeActivitiesForDay(today).first().map { it.toDomain() }
        }.getOrNull().orEmpty()
        val verdict = runCatching { currentWidgetVerdict(dao, prefs, today) }.getOrNull()
        val calm = runCatching { prefs.calmerTheme.first() }.getOrDefault(false)
        val feel = runCatching { prefs.dayFeel(today) }.getOrNull()
        provideContent { WidgetPoster(verdict, activities, calm, LocalTime.now().let { it.hour * 60 + it.minute }, feel) }
    }
}

@Composable
internal fun WidgetPoster(verdict: WidgetVerdict?, activities: List<DailyActivity>, calm: Boolean, nowMinuteOfDay: Int, feel: DayFeel? = null) {
    val context = LocalContext.current
    val tall = LocalSize.current.height >= Tall.height
    // Snoozed means "remind me later", not done: it stays in the open set.
    val next = activities.forPlanPrompts().inDayOrder().nextOpen(nowMinuteOfDay)
    // A day held back for pain or a reading gives up the zone's color, as on Today.
    val block = { dark: Boolean -> todayBlockColors(verdict?.zone, neutral = verdict != null && activities.isGentlePlan(), dark, calm) }
    val (light, dark) = block(false) to block(true)
    val ink = ColorProvider(light.ink, dark.ink)
    val small = TextStyle(ink, 13.sp)
    // A score comes first. On a day without one the person's own answer planned the day.
    val band = verdict?.let { ReadinessBand.fromRecovery(it.recoveryScore) } ?: feel?.band
    val answer = context.getString(todayAnswer(band?.let { VerdictEngine.headline(it, activities) }, activities, planFinished(activities)))
    Column(
        GlanceModifier.fillMaxSize().background(ColorProvider(light.fill, dark.fill)).cornerRadius(24.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clickable(actionStartActivity(Intent(Intent.ACTION_VIEW, Uri.parse("spartan://today")).setPackage(context.packageName))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tall) Text(answer, GlanceModifier.padding(bottom = 6.dp), TextStyle(ink, 24.sp, FontWeight.Bold), maxLines = 2)
        if (verdict != null) {
            val score = context.getString(R.string.data_widget_verdict, verdict.zone.label, verdict.recoveryScore)
            val spoken = context.getString(R.string.data_widget_verdict_a11y, verdict.zone.label, verdict.recoveryScore)
            Row {
                Text(score, GlanceModifier.semantics { contentDescription = spoken }, small, maxLines = 1)
                if (verdict.isSample) Text(context.getString(R.string.data_widget_sample), GlanceModifier.padding(start = 12.dp), small, maxLines = 1)
            }
        } else if (!tall) {
            Text(answer, style = small, maxLines = 1)
        }
        // "All done" is earned: an empty day says "No plan yet", and a day of skipped steps never claims it.
        val words = when {
            next != null -> next.title
            activities.isEmpty() -> context.getString(R.string.widget_no_plan)
            activities.any { it.status == ActivityStatus.DONE } -> context.getString(R.string.widget_all_done)
            else -> context.getString(R.string.widget_none_left)
        }
        Text(words, style = TextStyle(ink, 17.sp, FontWeight.Medium), maxLines = if (tall) 2 else 1)
        if (next != null) Text(context.getString(R.string.widget_minutes, next.estimatedMinutes), style = small, maxLines = 1)
    }
}
