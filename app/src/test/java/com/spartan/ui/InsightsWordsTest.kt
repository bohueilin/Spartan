package com.spartan.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.MetricReading
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.usualOffset
import com.spartan.ui.screens.InsightsWords
import com.spartan.ui.screens.insightsWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import kotlin.random.Random

/** The two lines at the top of Insights: how many readings are outside the usual, which ones and which way. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InsightsWordsTest {
    private val resources = ApplicationProvider.getApplicationContext<Context>().resources
    private val thursday = LocalDate.of(2026, 12, 24)
    private val tuesday = thursday.minusDays(2)

    private fun signal(metric: MetricType, position: SignalPosition, day: LocalDate = thursday, earlierDays: Int = 6): Signal {
        val latest = when (position) {
            SignalPosition.BELOW -> 40.0
            SignalPosition.ABOVE -> 80.0
            else -> 60.0
        }
        val usual = if (position == SignalPosition.LEARNING) null else 50.0 to 70.0
        val dates = (earlierDays downTo 0).map { day.minusDays(it.toLong()) }
        return Signal(metric, latest, List(earlierDays) { 60.0 } + latest, usual?.first, usual?.second, position, dates)
    }

    private fun lower(metric: MetricType, day: LocalDate = thursday) = signal(metric, SignalPosition.BELOW, day)
    private fun higher(metric: MetricType, day: LocalDate = thursday) = signal(metric, SignalPosition.ABOVE, day)
    private fun inside(metric: MetricType, day: LocalDate = thursday) = signal(metric, SignalPosition.WITHIN, day)
    private fun learning(metric: MetricType, earlierDays: Int, day: LocalDate = thursday) =
        signal(metric, SignalPosition.LEARNING, day, earlierDays)

    private fun words(vararg shown: Signal) = insightsWords(shown.toList(), thursday, resources)

    @Test
    fun nothingToCompareYet_countsTheDaysSoFar() {
        assertEquals(
            InsightsWords("Learning your usual", "Spartan needs 5 earlier days to compare. You have 3."),
            words(learning(MetricType.RECOVERY_SCORE, 3), learning(MetricType.DAY_STRAIN, 1)),
        )
        assertEquals(
            InsightsWords("Learning your usual", "Spartan needs 5 earlier days to compare. You have none yet."),
            words(learning(MetricType.RECOVERY_SCORE, 0)),
        )
    }

    @Test
    fun noneOutside_saysTodayLooksLikeTheUsual() {
        assertEquals(
            InsightsWords("Today looks like your usual", "Every reading is inside your usual."),
            words(inside(MetricType.RECOVERY_SCORE), inside(MetricType.HRV_RMSSD)),
        )
        // A reading still being learned is not claimed to be inside anything.
        assertEquals(
            InsightsWords("Today looks like your usual", "Every reading that can be compared is inside your usual."),
            words(inside(MetricType.RECOVERY_SCORE), learning(MetricType.HRV_RMSSD, 2)),
        )
    }

    @Test
    fun oneOutside_namesItAndItsDirection() {
        assertEquals(
            InsightsWords("One reading is outside your usual", "Resting heart rate is higher."),
            words(inside(MetricType.RECOVERY_SCORE), higher(MetricType.RESTING_HEART_RATE), inside(MetricType.DAY_STRAIN)),
        )
        // Still one when it is the only reading there is to compare, never "most".
        assertEquals(
            InsightsWords("One reading is outside your usual", "HRV is lower."),
            words(lower(MetricType.HRV_RMSSD), learning(MetricType.DAY_STRAIN, 2)),
        )
    }

    @Test
    fun moreThanHalfOutside_saysMostOfToday_lowerOnesFirst() {
        assertEquals(
            InsightsWords("Most of today is outside your usual", "Recovery, HRV and sleep are lower. Resting heart rate is higher."),
            words(
                lower(MetricType.RECOVERY_SCORE), lower(MetricType.HRV_RMSSD), higher(MetricType.RESTING_HEART_RATE),
                lower(MetricType.SLEEP_PERFORMANCE), inside(MetricType.SLEEP_DEBT), inside(MetricType.RESPIRATORY_RATE), inside(MetricType.DAY_STRAIN),
            ),
        )
    }

    @Test
    fun severalOutside_countsThem_andHalfIsNotMost() {
        assertEquals(
            InsightsWords("3 readings are outside your usual", "Sleep is lower. Sleep debt and respiratory rate are higher."),
            words(
                inside(MetricType.RECOVERY_SCORE), inside(MetricType.HRV_RMSSD), lower(MetricType.SLEEP_PERFORMANCE),
                higher(MetricType.SLEEP_DEBT), higher(MetricType.RESPIRATORY_RATE), inside(MetricType.DAY_STRAIN),
            ),
        )
        assertEquals(
            InsightsWords("2 readings are outside your usual", "Recovery and strain are higher."),
            words(
                higher(MetricType.RECOVERY_SCORE), inside(MetricType.HRV_RMSSD), inside(MetricType.RESTING_HEART_RATE),
                inside(MetricType.SLEEP_PERFORMANCE), higher(MetricType.DAY_STRAIN),
            ),
        )
    }

    @Test
    fun olderReadings_nameTheirDay_andSpeakInThePast() {
        assertEquals(
            InsightsWords("Your last readings are from Tuesday", "Recovery and HRV were lower. Strain was higher."),
            words(lower(MetricType.RECOVERY_SCORE, tuesday), lower(MetricType.HRV_RMSSD, tuesday), higher(MetricType.DAY_STRAIN, tuesday)),
        )
        assertEquals(
            InsightsWords("Your last readings are from Tuesday", "Every reading was inside your usual."),
            words(inside(MetricType.RECOVERY_SCORE, tuesday)),
        )
        assertEquals(
            InsightsWords("Your last readings are from Tuesday", "Every reading that could be compared was inside your usual."),
            words(inside(MetricType.RECOVERY_SCORE, tuesday), learning(MetricType.HRV_RMSSD, 2, tuesday)),
        )
        // Nothing to compare: the day still leads, and the line says why no reading is placed.
        assertEquals(
            InsightsWords("Your last readings are from Tuesday", "Spartan needs 5 earlier days to compare. You have 2."),
            words(learning(MetricType.RECOVERY_SCORE, 2, tuesday)),
        )
    }

    @Test
    fun olderReadings_areNamedByWeekdayForSixDays_thenByDate() {
        fun headline(day: LocalDate) = words(inside(MetricType.RECOVERY_SCORE, day)).headline
        assertEquals("Your last readings are from yesterday", headline(thursday.minusDays(1)))
        assertEquals("Your last readings are from Friday", headline(thursday.minusDays(6)))
        assertEquals("Your last readings are from Dec 17", headline(thursday.minusDays(7)))
        assertEquals("Your last readings are from Dec 24, 2025", headline(thursday.minusYears(1)))
    }

    @Test
    fun anOlderReadingAmongTodays_isNeverCalledTodays() {
        val same = words(inside(MetricType.RECOVERY_SCORE), inside(MetricType.HRV_RMSSD, tuesday))
        assertEquals(InsightsWords("Your readings look like your usual", "Every reading is inside your usual."), same)
        val most = words(lower(MetricType.RECOVERY_SCORE), lower(MetricType.HRV_RMSSD, tuesday), inside(MetricType.DAY_STRAIN))
        assertEquals(InsightsWords("Most readings are outside your usual", "Recovery and HRV are lower."), most)
        // Without dates nobody can say whose day it is.
        val undated = words(inside(MetricType.RECOVERY_SCORE).copy(dates = emptyList()))
        assertEquals("Your readings look like your usual", undated.headline)
        // One that is still being learned is in no claim, so it cannot spoil one either.
        assertEquals("Today looks like your usual", words(inside(MetricType.RECOVERY_SCORE), learning(MetricType.HRV_RMSSD, 2, tuesday)).headline)
    }

    /** A day's strain is whole only once the day is over, so beside today's readings it is yesterday's and says so. */
    @Test
    fun yesterdaysStrain_getsItsOwnSentence_andLeavesTodayAlone() {
        val yesterday = thursday.minusDays(1)
        assertEquals(
            InsightsWords("Today looks like your usual", "Every reading is inside your usual."),
            words(inside(MetricType.RECOVERY_SCORE), inside(MetricType.DAY_STRAIN, yesterday)),
        )
        assertEquals(
            InsightsWords("Most of today is outside your usual", "Recovery and HRV are lower. Yesterday\'s strain was higher."),
            words(lower(MetricType.RECOVERY_SCORE), lower(MetricType.HRV_RMSSD), higher(MetricType.DAY_STRAIN, yesterday)),
        )
        assertEquals(
            InsightsWords("One reading is outside your usual", "Yesterday\'s strain was lower."),
            words(inside(MetricType.RECOVERY_SCORE), lower(MetricType.DAY_STRAIN, yesterday)),
        )
    }

    /** Real engine output over many made-up weeks: a name is in a sentence exactly when its dot is off the band, on that side. */
    @Test
    fun theWordsAlwaysMatchThePicture() {
        val names = mapOf(
            MetricType.RECOVERY_SCORE to "recovery", MetricType.HRV_RMSSD to "hrv", MetricType.RESTING_HEART_RATE to "resting heart rate",
            MetricType.SLEEP_PERFORMANCE to "sleep", MetricType.SLEEP_DEBT to "sleep debt", MetricType.RESPIRATORY_RATE to "respiratory rate",
            MetricType.DAY_STRAIN to "strain",
        )
        val random = Random(7)
        repeat(300) {
            val signals = SignalEngine.signals(
                SignalEngine.DAILY.flatMap { metric ->
                    (0..6L).map { ago -> MetricReading(metric, random.nextInt(50, 58).toDouble(), thursday.minusDays(ago)) }
                },
            )
            val (headline, line) = insightsWords(signals, thursday, resources)
            fun named(ending: String) = line!!.split(". ").map { it.trimEnd('.').lowercase() }.filter { it.endsWith(ending) }
                .flatMap { it.removeSuffix(" is $ending").removeSuffix(" are $ending").split(", ", " and ") }
            fun drawn(side: (Float) -> Boolean) = signals.filter { side(usualOffset(it)!!) }.map { names.getValue(it.metric) }
            assertEquals(line, drawn { it < -1f }, named("lower"))
            assertEquals(line, drawn { it > 1f }, named("higher"))
            val outside = drawn { it < -1f || it > 1f }.size
            val expected = when {
                outside == 0 -> "Today looks like your usual"
                outside == 1 -> "One reading is outside your usual"
                outside > 3 -> "Most of today is outside your usual"
                else -> "$outside readings are outside your usual"
            }
            assertEquals(line, expected, headline)
        }
    }

    @Test
    fun theWords_staySmall_andNeverGrade() {
        val everything = SignalEngine.DAILY.map { lower(it) }
        val longest = insightsWords(everything, thursday, resources).line!!
        assertTrue(longest, longest.split(" ").size <= 25)
        SignalPosition.entries.forEach { position ->
            listOf(thursday, tuesday, thursday.minusDays(20)).forEach { day ->
                val words = insightsWords(SignalEngine.DAILY.map { signal(it, position, day, 4) }, thursday, resources)
                assertTrue(words.headline, words.headline.split(" ").size in 2..8 && !words.headline.endsWith("."))
                listOf(words.headline, words.line!!).forEach { said ->
                    listOf("better", "worse", "good", "bad", "normal", "baseline", "range", "only", "score", "whoop", "!", "–", "—").forEach {
                        assertFalse("\"$it\" in: $said", said.contains(it, ignoreCase = true))
                    }
                }
            }
        }
    }
}
