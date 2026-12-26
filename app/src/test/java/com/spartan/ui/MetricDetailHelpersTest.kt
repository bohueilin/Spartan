package com.spartan.ui

import com.spartan.domain.engine.ActionPlaybook
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.MainUiState
import com.spartan.ui.screens.actionReason
import com.spartan.ui.screens.compactChartDates
import com.spartan.ui.screens.detailCharts
import com.spartan.ui.screens.detailDayLabels
import com.spartan.ui.screens.fittingActions
import com.spartan.ui.screens.openVideo
import com.spartan.domain.engine.VideoLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/** Metric detail on the JVM: what its chart charts, the day under each point, and which actions fit the day. */
class MetricDetailHelpersTest {
    @Test
    fun videoLaunch_isExplicitAndKeepsPersonalDataOutOfTheUrl() {
        val guide = VideoLibrary.allGuides.first()
        var url: String? = null
        assertTrue(openVideo(guide) { url = it })
        assertEquals(guide.url, url)
        assertTrue(url!!.matches(Regex("https://www[.]youtube[.]com/watch[?]v=[A-Za-z0-9_-]+")))
        assertFalse(openVideo(guide) { throw IllegalArgumentException() })
        assertFalse(openVideo(guide) { throw SecurityException() })
    }

    private val friday = LocalDate.of(2026, 10, 23)

    @Test
    fun datesKeepBothYearsAcrossNewYear_andCollapseOnlySharedParts() {
        val end = LocalDate.of(2026, 1, 6)
        assertEquals("Dec 31, 2025 to Jan 6, 2026", compactChartDates(end.minusDays(6), end, Locale.US))
        assertEquals("Jan 1 to 6, 2026", compactChartDates(end.minusDays(5), end, Locale.US))
        assertEquals("Jan 6 to Feb 6, 2026", compactChartDates(end, end.plusMonths(1), Locale.US))
        assertEquals("Jan 6, 2026", compactChartDates(end, end, Locale.US))
    }

    // --- The chart ---

    /** A signal whose last reading is on [friday], one a day, oldest first. */
    private fun signal(metric: MetricType, position: SignalPosition, vararg values: Double, lastDay: LocalDate = friday) = Signal(
        metric, values.last(), values.toList(), 62.0, 66.0, position, dates = values.indices.map { lastDay.minusDays(values.size - 1L - it) },
    )

    @Test
    fun aDailySignal_chartsItsOwnHistory_withItsDays() {
        val signal = signal(MetricType.HRV_RMSSD, SignalPosition.ABOVE, 60.0, 62.0, 64.0, 66.0, 68.0, 80.0)
        // The raw entries are ignored: a re-sync's duplicate day is already folded into the signal.
        val chart = detailCharts(signal, listOf(MetricReading(MetricType.HRV_RMSSD, 1.0, friday))).single()
        assertEquals(signal.history, chart.values)
        assertEquals(signal.dates, chart.dates)
        // Days that do not line up one per value are dropped, never guessed.
        assertTrue(detailCharts(signal.copy(dates = listOf(friday)), emptyList()).single().dates.isEmpty())
    }

    @Test
    fun aMonth_isOfferedAfterTheWeek_onlyWhenItHoldsMore() {
        val twentyDays = signal(MetricType.HRV_RMSSD, SignalPosition.WITHIN, *DoubleArray(20) { 50.0 + it })
        assertEquals(listOf(7, 20), detailCharts(twentyDays, emptyList()).map { it.values.size })
        val oneWeek = signal(MetricType.HRV_RMSSD, SignalPosition.WITHIN, *DoubleArray(7) { 50.0 + it })
        assertEquals(listOf(7), detailCharts(oneWeek, emptyList()).map { it.values.size })
        // One reading this week and more before it: the month is the only span with a line to draw.
        val gap = oneWeek.copy(dates = oneWeek.dates.dropLast(1).map { it.minusDays(9) } + friday)
        assertEquals(listOf(7), detailCharts(gap, emptyList()).map { it.values.size })
        assertTrue(detailCharts(signal(MetricType.HRV_RMSSD, SignalPosition.LEARNING, 60.0), emptyList()).isEmpty())
    }

    @Test
    fun aLab_chartsItsLastThirtyEntries_oldestFirst_withTheDayEachWasRecorded() {
        val entries = (0 until 35).map { MetricReading(MetricType.FASTING_GLUCOSE, 80.0 + it, friday.minusDays(35L - it), id = it.toLong()) } +
            MetricReading(MetricType.FASTING_GLUCOSE, null, friday) // a pending entry has no point
        val chart = detailCharts(null, entries).single()
        assertEquals((5 until 35).map { 80.0 + it }, chart.values)
        assertEquals((5 until 35).map { friday.minusDays(35L - it) }, chart.dates)
        assertTrue(detailCharts(null, entries.take(1)).isEmpty()) // one entry draws no line
    }

    @Test
    fun dayLabels_areWeekdaysWithinAWeek_andDatesOverLongerSpans_withToday() {
        val week = (6 downTo 0).map { friday.minusDays(it.toLong()) }
        assertEquals(listOf("Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Today"), detailDayLabels(week, friday, "Today", Locale.US))
        // A month of readings: a weekday name would repeat, so each point is named by its date.
        val month = (30 downTo 0).map { friday.minusDays(it.toLong()) }
        val labels = detailDayLabels(month, friday.plusDays(2), "Today", Locale.US)
        assertEquals("Sep 23", labels.first())
        assertEquals("Oct 23", labels.last())
        assertEquals(month.size, labels.toSet().size)
        assertTrue(detailDayLabels(emptyList(), friday, "Today", Locale.US).isEmpty())
        // Over a year, "Oct 23" alone could be either October.
        assertEquals(listOf("Oct 2024", "Oct 2026"), detailDayLabels(listOf(friday.minusYears(2), friday), friday.plusDays(1), "Today", Locale.US))
    }

    // --- What fits today ---

    /** Today's plan with one action at [intensity], as the coaching engine would have made it. */
    private fun planned(intensity: Intensity, rule: String = "STEADY") = DailyActivity(
        id = "1:x", title = "Something else", category = ActivityCategory.MOVEMENT, priority = ActivityPriority.RECOMMENDED, whyItMatters = "",
        instructions = emptyList(), estimatedMinutes = 10, intensity = intensity, bestTimeOfDay = TimeOfDay.MORNING, ruleId = rule,
    )

    private fun fitting(signal: Signal?, type: MetricType = signal!!.metric, vararg plan: DailyActivity) =
        fittingActions(type, signal, MainUiState(todayActivities = plan.toList()), friday).map { it.key }

    @Test
    fun atMostTwoActionsFit_bestFirst() {
        assertEquals(listOf("breathing", "zone2"), fitting(signal(MetricType.HRV_RMSSD, SignalPosition.WITHIN, 60.0, 62.0)))
        assertEquals(listOf("morning-light"), fitting(null, MetricType.VITAMIN_D_25OH))
        assertEquals(listOf("meal-walk", "zone2"), fitting(null, MetricType.WEIGHT))
        listOf(MetricType.APOB, MetricType.LPA, MetricType.CAC).forEach { assertEquals(emptyList<String>(), fitting(null, it)) }
    }

    @Test
    fun aReadingThatAsksForEase_getsNothingHarderThanEasy() {
        val low = listOf(MetricType.HRV_RMSSD, MetricType.RECOVERY_SCORE, MetricType.SLEEP_PERFORMANCE, MetricType.SLEEP_DURATION)
        val high = listOf(MetricType.RESTING_HEART_RATE, MetricType.SLEEP_DEBT, MetricType.RESPIRATORY_RATE, MetricType.DAY_STRAIN)
        val unfavourable = low.map { signal(it, SignalPosition.BELOW, 60.0, 50.0) } + high.map { signal(it, SignalPosition.ABOVE, 50.0, 60.0) }
        unfavourable.forEach { signal ->
            val actions = fittingActions(signal.metric, signal, MainUiState(), friday)
            assertEquals("${signal.metric}", 2, actions.size)
            assertTrue("${signal.metric}: $actions", actions.all { it.intensity <= Intensity.EASY })
        }
        // HRV's cardio gives its place to the easy walk; resting heart rate's just steps aside.
        assertEquals(listOf("breathing", "easy-walk"), fitting(unfavourable.first()))
        assertEquals(listOf("hydrate", "wind-down"), fitting(signal(MetricType.RESTING_HEART_RATE, SignalPosition.ABOVE, 50.0, 60.0)))
        // The other side of the usual asks for nothing.
        assertEquals(listOf("hydrate", "zone2"), fitting(signal(MetricType.RESTING_HEART_RATE, SignalPosition.BELOW, 60.0, 50.0)))
    }

    @Test
    fun anOldReading_orNone_getsNothingHarderThanEasy() {
        assertEquals(listOf("breathing", "easy-walk"), fitting(signal(MetricType.HRV_RMSSD, SignalPosition.ABOVE, 60.0, 80.0, lastDay = friday.minusDays(1))))
        assertEquals(listOf("breathing", "easy-walk"), fitting(null, MetricType.HRV_RMSSD))
    }

    @Test
    fun aPlanThatIsAllEasy_keepsEverySuggestionEasy() {
        val hrv = signal(MetricType.HRV_RMSSD, SignalPosition.WITHIN, 60.0, 62.0)
        assertEquals(listOf("breathing", "easy-walk"), fitting(hrv, plan = arrayOf(planned(Intensity.REST), planned(Intensity.EASY))))
        assertEquals(listOf("meal-walk"), fitting(null, MetricType.WEIGHT, planned(Intensity.EASY)))
        // One harder session in it, and it is not that kind of day. What they added themselves says nothing about the day.
        assertEquals(listOf("breathing", "zone2"), fitting(hrv, plan = arrayOf(planned(Intensity.EASY), planned(Intensity.MODERATE))))
        assertEquals(listOf("breathing", "zone2"), fitting(hrv, plan = arrayOf(planned(Intensity.EASY, ActionPlaybook.USER_ADDED_RULE))))
    }

    @Test
    fun aGentlePlan_offersNothing() {
        val hrv = signal(MetricType.HRV_RMSSD, SignalPosition.ABOVE, 60.0, 80.0)
        listOf(RuleIds.PAIN_DELOAD, RuleIds.CLINICIAN_REFERRAL).forEach {
            assertEquals(emptyList<String>(), fitting(hrv, plan = arrayOf(planned(Intensity.REST, it))))
        }
    }

    @Test
    fun aReason_isAboutItsOwnActionOrThisMetric() {
        val cardio = ActionPlaybook.forMetric(MetricType.HRV_RMSSD).single { it.key == "zone2" }
        assertEquals("Walk briskly, cycle or row.", actionReason(cardio, MetricType.HRV_RMSSD, null))
        assertEquals(cardio.why, actionReason(cardio, MetricType.RESTING_HEART_RATE, null)) // it is about that very number
        val stretch = ActionPlaybook.forMetric(MetricType.DAY_STRAIN).first()
        assertEquals(stretch.why, actionReason(stretch, MetricType.DAY_STRAIN, signal(MetricType.DAY_STRAIN, SignalPosition.ABOVE, 10.0, 16.0)))
        // "After a big day" would not be true of this one.
        assertEquals("Stretch your whole body lightly.", actionReason(stretch, MetricType.DAY_STRAIN, signal(MetricType.DAY_STRAIN, SignalPosition.BELOW, 10.0, 4.0)))
        // No other reason on any page names a different metric.
        val names = mapOf(MetricType.RESTING_HEART_RATE to "resting heart rate", MetricType.HRV_RMSSD to "HRV", MetricType.WEIGHT to "weight", MetricType.FASTING_GLUCOSE to "glucose")
        MetricType.entries.forEach { type ->
            ActionPlaybook.forMetric(type).forEach { action ->
                names.filterKeys { it != type }.values.forEach { name ->
                    assertFalse("$type: ${action.key}", actionReason(action, type, null).contains(name, ignoreCase = true))
                }
            }
        }
    }
}
