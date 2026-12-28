package com.spartan.ui

import android.app.Application
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.CoachingOptions
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DayFeel
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.ReadinessSnapshot
import com.spartan.ui.theme.todayBlockColors
import com.spartan.ui.widget.Tall
import com.spartan.ui.widget.WidgetPoster
import com.spartan.ui.widget.WidgetVerdict
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The widget is Today's poster in small: the same answer, for the same day, in the same color. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WidgetPosterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val short = DpSize(180.dp, 60.dp)

    private fun plan(score: Int, pain: Boolean = false): List<DailyActivity> = CoachingEngine()
        .buildPlan(ReadinessSnapshot(1, recoveryScore = score, band = ReadinessBand.fromRecovery(score)), CoachingOptions(painFlag = pain)).activities

    private fun verdict(score: Int, sample: Boolean = false) = WidgetVerdict(RecoveryZone.of(score), score, sample)

    private fun texts(size: DpSize, verdict: WidgetVerdict?, plan: List<DailyActivity>, feel: DayFeel? = null): List<TextView> {
        val views = runBlocking { GlanceRemoteViews().compose(context, size) { WidgetPoster(verdict, plan, calm = false, nowMinuteOfDay = 9 * 60, feel) } }
        fun all(view: View): List<TextView> =
            if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else listOfNotNull(view as? TextView)
        return all(views.remoteViews.apply(context, FrameLayout(context)))
    }

    private fun List<TextView>.words() = map { it.text.toString() }

    @Test
    fun aShortOne_saysTheScoreAndTheNextStep() {
        val words = texts(short, verdict(27), plan(27)).words()
        assertEquals("Red recovery, 27%", words.first())
        assertEquals("score, step, minutes: $words", 3, words.size)
    }

    @Test
    fun aTallOne_opensWithTodaysAnswer() {
        val words = texts(Tall, verdict(27, sample = true), plan(27)).words()
        assertEquals(listOf("Make room for rest", "Red recovery, 27%", "Sample data"), words.take(3))
    }

    @Test
    fun withoutAScore_itSaysSoOnce_andNeverANumber() {
        for (size in listOf(short, Tall)) {
            val words = texts(size, null, emptyList()).words()
            assertEquals(listOf("No score for today yet", "No plan yet"), words)
        }
    }

    @Test
    fun plannedFromHowThePersonFeels_itGivesTodaysAnswer_andStillNoNumber() {
        val plan = CoachingEngine().buildPlan(ReadinessSnapshot(1, band = DayFeel.TIRED.band, feel = DayFeel.TIRED)).activities
        val words = texts(Tall, null, plan, DayFeel.TIRED).words()
        assertEquals("Go easier today", words.first())
        assertFalse("$words", words.any { "%" in it })
    }

    @Test
    fun theWords_useTheZonesOwnInk_andGiveItUpWhenTheDayIsHeldBack() {
        fun ink(score: Int, pain: Boolean) = texts(short, verdict(score), plan(score, pain)).first().currentTextColor
        assertEquals(todayBlockColors(RecoveryZone.GREEN, neutral = false, dark = false, calm = false).ink.toArgb(), ink(90, pain = false))
        assertEquals(todayBlockColors(RecoveryZone.GREEN, neutral = true, dark = false, calm = false).ink.toArgb(), ink(90, pain = true))
    }

    @Test
    fun allDone_isEarned() {
        val plan = plan(60)
        assertTrue("All done for today" in texts(short, verdict(60), plan.map { it.copy(status = ActivityStatus.DONE) }).words())
        assertFalse("All done for today" in texts(short, verdict(60), plan.map { it.copy(status = ActivityStatus.SKIPPED) }).words())
    }
}
