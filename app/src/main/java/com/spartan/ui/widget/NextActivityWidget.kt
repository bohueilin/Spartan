package com.spartan.ui.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import androidx.glance.layout.size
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
import com.spartan.domain.engine.forPlanPrompts
import com.spartan.domain.engine.inDayOrder
import com.spartan.domain.engine.nextOpen
import com.spartan.domain.model.ActivityStatus
import com.spartan.ui.theme.DarkColors
import com.spartan.ui.theme.LightColors
import com.spartan.ui.theme.Skies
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
 * Home-screen widget: today's verdict and the next planned activity — nothing else, so it reads at
 * a glance and the app keeps the depth. Read-only projection over the DAO; tapping deep-links to
 * the check-in (spartan://today). The dot is today's sun, in the colour it has on Today, always
 * beside the zone's word and number. Refreshed by [com.spartan.data.reminder.DailyPlanRefreshWorker]
 * and the standard widget update period.
 */
class NextActivityWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NextActivityWidget()
}

class NextActivityWidget : GlanceAppWidget() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface WidgetEntryPoint {
        fun healthDao(): HealthDao
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val dao = EntryPointAccessors
            .fromApplication(context, WidgetEntryPoint::class.java)
            .healthDao()
        val today = LocalDate.now().toEpochDay()
        val activities = runCatching {
            if (!PreferencesStore(context).onboardingComplete.first()) emptyList()
            else dao.observeActivitiesForDay(today).first().map { it.toDomain() }
        }.getOrNull().orEmpty()
        // Snoozed means "remind me later", not done — it stays in the open set.
        val next = activities.forPlanPrompts().inDayOrder().nextOpen(LocalTime.now().let { it.hour * 60 + it.minute })
        // "All done" is earned, never fabricated: an empty day (fresh install, post-erase) says
        // "No plan yet", and a day of only-skipped activities never claims completion.
        val anyDone = activities.any { it.status == ActivityStatus.DONE }
        val verdict = runCatching {
            currentWidgetVerdict(dao, PreferencesStore(context), today)
        }.getOrNull()
        val ink = ColorProvider(LightColors.onSurface, DarkColors.onSurface)
        val quiet = TextStyle(ColorProvider(LightColors.onSurfaceVariant, DarkColors.onSurfaceVariant), 13.sp)

        provideContent {
            val openToday = actionStartActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("spartan://today")).setPackage(context.packageName),
            )
            Column(
                modifier = GlanceModifier
                    .fillMaxSize()
                    .background(ColorProvider(LightColors.surface, DarkColors.surface))
                    .cornerRadius(24.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .clickable(openToday),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (verdict == null) {
                        Text(context.getString(R.string.data_widget_plan_pending), style = quiet)
                    } else {
                        val sun = ColorProvider(Skies.light.getValue(verdict.zone).second, Skies.dark.getValue(verdict.zone).second)
                        Image(ImageProvider(R.drawable.widget_today), null, GlanceModifier.size(10.dp), colorFilter = ColorFilter.tint(sun))
                        val spoken = context.getString(R.string.data_widget_verdict_a11y, verdict.zone.label, verdict.recoveryScore)
                        Text(
                            context.getString(R.string.data_widget_verdict, verdict.zone.label, verdict.recoveryScore),
                            GlanceModifier.padding(start = 8.dp).semantics { contentDescription = spoken }, quiet,
                        )
                        if (verdict.isSample) {
                            Text(context.getString(R.string.data_widget_sample), GlanceModifier.padding(start = 12.dp), quiet)
                        }
                    }
                }
                val words = when {
                    next != null -> next.title
                    activities.isEmpty() -> context.getString(R.string.widget_no_plan)
                    anyDone -> context.getString(R.string.widget_all_done)
                    else -> context.getString(R.string.widget_none_left)
                }
                Text(words, GlanceModifier.padding(top = 4.dp), TextStyle(ink, 17.sp, FontWeight.Medium), maxLines = 2)
                if (next != null) Text(context.getString(R.string.widget_minutes, next.estimatedMinutes), style = quiet)
            }
        }
    }
}
