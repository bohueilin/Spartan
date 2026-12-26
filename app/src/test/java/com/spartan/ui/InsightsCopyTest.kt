package com.spartan.ui

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.domain.engine.GoalPreset
import com.spartan.domain.engine.MorningVerdict
import com.spartan.domain.engine.RecoveryZone
import com.spartan.domain.engine.RuleIds
import com.spartan.domain.engine.SafetyEngine
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalEngine
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.engine.WhyTodayEngine
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.DailyActivity
import com.spartan.domain.model.DailyPlan
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.MetricType
import com.spartan.domain.model.ReadinessBand
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.insightMeaningRes
import com.spartan.ui.screens.recoveryMeaningRes
import com.spartan.ui.screens.signalStatusRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Insights copy as shipped (string resources), which metric detail's "What this means for you"
 * reads too: the status pill names the position only — "In your usual range" only inside it,
 * otherwise the direction — every plain-language line passes the safety gate with no
 * medical-sounding or predictive claims (spec §5–6), every line for a reading inside the usual
 * names it as the pill does, and Recovery's line never contradicts the zone pill beside it.
 * Today's one-line reasons beside the first action go through the same checks.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class InsightsCopyTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val safety = SafetyEngine()

    /** A Recovery reading in each zone: 80% Green, 64% Yellow, 20% Red. */
    private val zoneScores = mapOf(RecoveryZone.GREEN to 80.0, RecoveryZone.YELLOW to 64.0, RecoveryZone.RED to 20.0)
    private val placed = listOf(SignalPosition.ABOVE, SignalPosition.WITHIN, SignalPosition.BELOW)

    private fun signal(metric: MetricType, position: SignalPosition, latest: Double = 1.0) =
        Signal(metric, latest, listOf(1.0, latest), 0.0, 2.0, position)

    private fun line(signal: Signal) = context.getString(insightMeaningRes(signal))

    /** Medical or predictive wording no explanation line may carry. */
    private val banned = listOf(
        "nervous system", "well rested", "should follow", "a sign of", "run down", "diagnos", "illness", "sick",
        "disease", "medication", "supplement", "doctor", "symptom",
    )

    @Test
    fun statusPill_saysInYourUsualRange_onlyWhenWithin() {
        fun label(position: SignalPosition) = context.getString(signalStatusRes(signal(MetricType.HRV_RMSSD, position)))
        assertEquals("In your usual range", label(SignalPosition.WITHIN))
        assertEquals("Above your usual", label(SignalPosition.ABOVE))
        assertEquals("Below your usual", label(SignalPosition.BELOW))
        assertEquals("Learning your usual", label(SignalPosition.LEARNING))
        // The ambiguous "Your normal" and the graded "Better than usual" are gone.
        SignalPosition.entries.forEach {
            assertFalse(label(it), label(it).contains("normal", ignoreCase = true))
            assertFalse(label(it), label(it).contains("better", ignoreCase = true))
        }
    }

    /**
     * Every line Insights and metric detail can show — each metric in each position and, for
     * Recovery, each zone — passes [SafetyEngine.validateCopy] and carries none of the medical or
     * predictive wording metric detail's old lines had ("your nervous system is well rested", "a
     * sign of good recovery", "recovery should follow", "when you are run down").
     */
    @Test
    fun everyMeaningLine_onInsightsAndInDetail_isSafeWellnessCopy() {
        val nonRecovery = SignalEngine.DAILY - MetricType.RECOVERY_SCORE + MetricType.ENERGY_KCAL + MetricType.SLEEP_DURATION
        val lines = (
            nonRecovery.flatMap { metric -> SignalPosition.entries.map { line(signal(metric, it)) } } +
                zoneScores.values.flatMap { score -> SignalPosition.entries.map { line(signal(MetricType.RECOVERY_SCORE, it, score)) } }
            ).toSet()
        // 6 metrics x 3 positions + Recovery's 3 zones x 3 positions + learning + the line for metrics without their own.
        assertEquals(6 * 3 + 3 * 3 + 1 + 1, lines.size)
        lines.forEach { line ->
            assertTrue("unsafe: $line", safety.validateCopy(line))
            banned.forEach { assertFalse("\"$it\" in: $line", line.contains(it, ignoreCase = true)) }
        }
    }

    /**
     * Everything Insights, Lab results and body, and their form say in words of their own: a direction
     * and never a grade, with no cause, no promise and no push, in text a tired person can take in.
     */
    @Test
    fun everyWordOnThesePages_isPlainAndSafe_andGradesNothing() {
        val file = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings_page_insights.xml"))
        val lines = listOf("string", "item").flatMap { tag -> file.getElementsByTagName(tag).let { found -> List(found.length) { found.item(it).textContent } } }
        assertTrue("${lines.size} lines", lines.size > 50)
        val grading = listOf(
            "normal", "baseline", "range", "score", "better", "worse", "good", "bad", "risk", "high", "low", "because", "caused?", "should", "must", "will",
            "missed", "overdue", "only", "streak", "goal", "great", "optimi[sz]e", "unlock", "journey", "avg", "pending", "valid",
        )
        lines.forEach { line ->
            assertTrue("unsafe: $line", safety.validateCopy(line))
            // The one place these pages may use the word is to say that they do not diagnose.
            banned.forEach { assertFalse("\"$it\" in: $line", line.replace("One value is not a diagnosis.", "").contains(it, ignoreCase = true)) }
            grading.forEach { assertFalse("\"$it\" in: $line", Regex("\\b$it\\b", RegexOption.IGNORE_CASE).containsMatchIn(line)) }
            assertFalse("punctuation: $line", line.any { it in "\u2013\u2014!" } || line.count { it == '·' } > 1)
            assertTrue("longer than 25 words: $line", line.split(" ").size <= 25)
        }
    }

    /**
     * Recovery's day-to-day change and "How is the trend worked out?": safe, direction-only copy whose
     * groups are readings, never calendar halves that a missing day would make wrong.
     */
    @Test
    fun trendExplanation_andDayToDayChange_areSafeWellnessCopy_countingReadingsNotDays() {
        val groups = listOf(R.string.daybreak_trend_more, R.string.daybreak_trend_less, R.string.daybreak_trend_same)
            .map { context.getString(it) } + context.resources.getQuantityString(R.plurals.daybreak_trend_averages, 3, 3, "66.3%", "57%")
        val lines = groups + listOf(R.string.daybreak_trend_question, R.string.daybreak_trend_split, R.string.daybreak_trend_middle)
            .map { context.getString(it) } +
            listOf(R.string.glossary_recovery_up, R.string.glossary_recovery_down, R.string.glossary_recovery_same)
                .map { context.getString(it, "58% yesterday") }
        lines.forEach { line ->
            assertTrue("unsafe: $line", safety.validateCopy(line))
            (banned + listOf("better", "worse", "because")).forEach { assertFalse("\"$it\" in: $line", line.contains(it, ignoreCase = true)) }
        }
        groups.forEach { assertTrue(it, it.contains("readings") && !it.contains("day") && !it.contains("week") && !it.contains("half")) }
    }

    /**
     * One name for one idea: the pill says "In your usual range", so every line for a reading inside
     * the usual — each metric, and Recovery in each zone — opens with those words, and no line says
     * "close to your usual" (which suggests just outside it).
     */
    @Test
    fun everyWithinLine_namesTheUsualAsThePillDoes() {
        val pill = context.getString(R.string.signal_within)
        val within = (SignalEngine.DAILY - MetricType.RECOVERY_SCORE).map { line(signal(it, SignalPosition.WITHIN)) } +
            zoneScores.values.map { line(signal(MetricType.RECOVERY_SCORE, SignalPosition.WITHIN, it)) }
        assertEquals(6 + 3, within.toSet().size)
        within.forEach { assertTrue(it, it.startsWith(pill)) }
        val every = (SignalEngine.DAILY - MetricType.RECOVERY_SCORE).flatMap { metric -> SignalPosition.entries.map { line(signal(metric, it)) } } +
            zoneScores.values.flatMap { score -> SignalPosition.entries.map { line(signal(MetricType.RECOVERY_SCORE, it, score)) } }
        every.forEach { assertFalse(it, it.contains("close to", ignoreCase = true)) }
    }

    @Test
    fun recoveryLine_neverContradictsItsZone() {
        zoneScores.forEach { (zone, score) ->
            placed.forEach { position ->
                val text = line(signal(MetricType.RECOVERY_SCORE, position, score))
                assertEquals(context.getString(recoveryMeaningRes(position, zone)), text)
                // The line names the same zone as the pill beside it.
                assertTrue(text, text.contains("${zone.label} zone"))
                when (zone) {
                    // Above its usual or not, a Yellow or Red day is never "a good day for a quality session".
                    RecoveryZone.YELLOW, RecoveryZone.RED -> listOf("good", "quality", "push").forEach {
                        assertFalse("$zone $position: \"$it\" in: $text", text.contains(it, ignoreCase = true))
                    }
                    // Below its usual or not, a Green day is never told to keep it gentle or easy.
                    RecoveryZone.GREEN -> listOf("gentle", "easy", "easier", "light", "rest").forEach {
                        assertFalse("$zone $position: \"$it\" in: $text", Regex("\\b$it\\b", RegexOption.IGNORE_CASE).containsMatchIn(text))
                    }
                }
            }
        }
    }

    @Test
    fun learningLine_saysNoCountAndNoSecondLearning() {
        // The pill says "Learning your usual" and the line under the value gives the one day count.
        val learning = line(signal(MetricType.HRV_RMSSD, SignalPosition.LEARNING))
        assertFalse(learning, learning.contains("learn", ignoreCase = true))
        assertFalse(learning, Regex("""\d|week""").containsMatchIn(learning))
    }

    @Test
    fun sleepDebtsPaybackTip_isOneSentenceAfterTheLine() {
        val within = line(signal(MetricType.SLEEP_DEBT, SignalPosition.WITHIN))
        val tip = context.getString(R.string.glossary_debt_payback)
        assertEquals("In your usual range for sleep debt. Pay it back over a few nights, not one.", context.getString(R.string.insights_sentences, within, tip))
    }

    @Test
    fun theUsualNote_isOneSentence_withNoDisclaimer() {
        // The full disclaimer lives in You → About; this line only says where "your usual" comes from.
        val note = context.getString(R.string.insights_usual_note)
        assertEquals(1, Regex("""[.!?](\s|$)""").findAll(note).count())
        assertFalse(note, note.contains("diagnos", ignoreCase = true))
        assertTrue(note, note.startsWith("Your usual is"))
    }

    /**
     * Today's one line beside the highlighted action: short, safe, and never a cause or a diagnosis.
     * The pain and check-in lines open the plan's own "Why this plan?" conclusion, so the row and the
     * explanation never disagree.
     */
    @Test
    fun todaysReasonLines_areShortSafeWellnessCopy_openingThePlansOwnConclusion() {
        val pain = context.getString(R.string.daybreak_today_reason_pain)
        val checkIn = context.getString(R.string.daybreak_today_reason_check_in)
        val lines = GoalPreset.entries.map { context.getString(R.string.daybreak_today_reason_goal, it.label) } + pain + checkIn
        lines.forEach { line ->
            assertTrue("unsafe: $line", safety.validateCopy(line))
            (banned + listOf("because", "push", "through pain")).forEach { assertFalse("\"$it\" in: $line", line.contains(it, ignoreCase = true)) }
            assertTrue("longer than 60: $line", line.length <= 60)
            assertFalse("a line, not a sentence: $line", line.endsWith("."))
        }
        fun conclusion(rule: String): String {
            val row = DailyActivity(
                id = rule, title = "Row", category = ActivityCategory.RECOVERY, priority = ActivityPriority.REQUIRED,
                whyItMatters = "Why.", estimatedMinutes = 5, intensity = Intensity.EASY, bestTimeOfDay = TimeOfDay.ANYTIME, ruleId = rule,
            )
            val verdict = MorningVerdict.Ready(20_000L, 64, RecoveryZone.YELLOW, ReadinessBand.BALANCED, previousRecoveryScore = null, strainTarget = null)
            return WhyTodayEngine.explain(null, verdict, DailyPlan(20_000L, "Today", ReadinessBand.BALANCED, listOf(row)), emptyList(), null, null).conclusion
        }
        assertTrue(conclusion(RuleIds.PAIN_DELOAD), conclusion(RuleIds.PAIN_DELOAD).startsWith(pain))
        assertTrue(conclusion(RuleIds.CLINICIAN_REFERRAL), conclusion(RuleIds.CLINICIAN_REFERRAL).startsWith(checkIn))
    }
}
