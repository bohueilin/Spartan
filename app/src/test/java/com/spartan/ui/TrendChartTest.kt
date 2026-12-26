package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.components.ChartDrawSession
import com.spartan.ui.components.TrendChart
import com.spartan.ui.theme.LightColors
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.TodayMark
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import kotlin.math.abs

/**
 * The chart, read from its pixels: today's dot is the one mark that stands out, against the pale band
 * of the person's usual, after a quiet line of the days before it. A missing day is a gap, and the
 * value beside the dot never covers the last step, which is the change the page reports.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels; the legacy canvas draws nothing
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h900dp-xhdpi")
class TrendChartTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** As in GoalCardRingTest: release-variant unit tests have no ui-test-manifest activity entry. */
    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(app.packageManager).addOrUpdateActivity(
                ActivityInfo().apply {
                    name = ComponentActivity::class.java.name
                    packageName = app.packageName
                },
            )
        }
    }).around(composeRule)

    @After
    fun forgetDrawnCharts() = ChartDrawSession.reset()

    /** A 360dp phone less its gutters. The line is drawn in red, so it is the only fully red mark. */
    private fun show(calm: Boolean = false, chart: @Composable () -> Unit) =
        composeRule.setContent { SpartanTheme(calmer = calm) { Box(Modifier.width(312.dp)) { chart() } } }

    /** Software-draws the window (captureToImage waits on a frame commit Robolectric never sends). */
    private fun picture(): Bitmap {
        val root = composeRule.activity.window.decorView
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    private val line = { p: Int -> (p shr 16 and 0xFF) > 204 && (p shr 8 and 0xFF) < 90 && (p and 0xFF) < 90 }

    private fun like(color: Color) = { p: Int -> listOf(16, 8, 0).all { abs((p shr it and 0xFF) - (color.toArgb() shr it and 0xFF)) <= 8 } }

    /** Every pixel column, from the left, that holds at least one pixel like [mark]. */
    private fun Bitmap.columns(mark: (Int) -> Boolean) = (0 until width).filter { x -> (0 until height).any { y -> mark(getPixel(x, y)) } }

    private fun Bitmap.rows(mark: (Int) -> Boolean) = (0 until height).filter { y -> (0 until width).any { x -> mark(getPixel(x, y)) } }

    private fun Int.toDp() = this / composeRule.density.density

    @Composable
    private fun Week(drawKey: String? = null) = TrendChart(
        values = listOf(72.0, 65.0, 58.0, 50.0, 55.0, 60.0, 42.0), // falls into today
        dayLabels = listOf("Tue", "Wed", "Thu", "Fri", "Sat", "Sun", "Today"),
        color = Color.Red,
        summary = "Recovery 42%",
        latestLabel = "42%",
        usualLow = 56.0,
        usualHigh = 63.0,
        usualLabel = "Your usual",
        drawKey = drawKey,
    )

    @Test
    fun onlyTheLatestPoint_isTodaysDot_withItsValueBesideIt() {
        show { Week() }
        composeRule.waitForIdle()
        val image = picture()
        val across = image.columns(like(TodayMark.light))
        val down = image.rows(like(TodayMark.light))
        // One dot, 14dp across, larger than any day before it.
        assertEquals("one dot: $across", across.last() - across.first() + 1, across.size)
        assertTrue("${across.size.toDp()}dp across", across.size.toDp() in 12f..15f)
        assertTrue("${down.size.toDp()}dp down", down.size.toDp() in 12f..15f)
        // Its value sits to its right, in the colour of the page's text and at the dot's own height.
        val ink = (across.last() + 1 until image.width).filter { x -> down.any { y -> like(LightColors.onSurface)(image.getPixel(x, y)) } }
        assertTrue("no value beside the dot", ink.isNotEmpty())
        // Nothing on the chart is teal: it cannot be pressed.
        assertTrue(image.columns(like(LightColors.primary)).isEmpty())
    }

    @Test
    fun theUsual_isThePaleBand_whateverTheColourOfTheLine() {
        show { Week() }
        composeRule.waitForIdle()
        val band = picture().columns(like(LightColors.primaryContainer))
        assertTrue("the band is ${band.size.toDp()}dp wide", band.size.toDp() > 200f)
    }

    @Test
    fun theUsual_keepsItsShape_inTheCalmerThemeWhereItsFillIsNearlyTheCards() {
        show(calm = true) { Week() }
        composeRule.waitForIdle()
        val edge = picture().columns(like(LightColors.outlineVariant))
        assertTrue("the band's edge is ${edge.size.toDp()}dp wide", edge.size.toDp() > 200f)
    }

    @Test
    fun missingDays_stayBlank_andTheDayAfterThemIsStillDrawn() {
        val dates = List(4) { LocalDate.of(2026, 9, 28).plusDays(it.toLong()) }
        show {
            TrendChart(
                values = listOf(52.0, 58.0, 67.0),
                readingDates = listOf(dates[0], dates[1], dates[3]),
                axisDates = dates,
                dayLabels = listOf("Mon", "Tue", "Wed", "Thu"),
                color = Color.Red,
                summary = "Three recovery readings",
                latestLabel = "67%",
            )
        }
        composeRule.waitForIdle()
        val image = picture()
        val red = image.columns(line)
        val dot = image.columns(like(TodayMark.light))
        // Monday's point is 3dp round, so its middle is 3dp in; Thursday's is the middle of today's dot.
        val monday = red.first() + 3 * composeRule.density.density
        val day = ((dot.first() + dot.last()) / 2f - monday) / 3
        assertTrue("Monday and Tuesday should be joined", (monday + day / 2).toInt() in red)
        assertTrue("Wednesday should be empty", red.none { it > monday + day * 1.2f && it < dot.first() - 2 })
        assertTrue("Thursday should still be drawn", dot.isNotEmpty())
    }

    @Test
    fun labResultsMonthsApart_areJoined_whenTheCallerAsks() {
        val dates = listOf(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 6, 7), LocalDate.of(2026, 12, 12))
        show {
            TrendChart(
                values = listOf(98.0, 96.0, 91.0), readingDates = dates, dayLabels = listOf("Jan 5", "Jun 7", "Dec 12"),
                color = Color.Red, summary = "Fasting glucose", latestLabel = "91 mg/dL", joinGaps = true,
            )
        }
        composeRule.waitForIdle()
        val red = picture().columns(line)
        assertEquals("the line has a hole", red.last() - red.first() + 1, red.size)
    }

    @Test
    fun theValue_neverCoversTheLastStep_at100And200PercentText() {
        var scale by mutableFloatStateOf(1f)
        show { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) { Week() } }
        for (fontScale in listOf(1f, 2f)) {
            scale = fontScale
            composeRule.waitForIdle()
            val image = picture()
            val red = image.columns(line).toSet()
            val dot = image.columns(like(TodayMark.light))
            // Every column from the first day up to today's dot must still show the line somewhere.
            val hidden = (red.min() until dot.first()).filterNot { it in red }
            assertTrue("at ${fontScale}x the line is hidden at columns $hidden", hidden.isEmpty())
        }
    }

    @Test
    fun theLineDrawsInOnce_andIsWholeWithin300Milliseconds() {
        composeRule.mainClock.autoAdvance = false
        show { Week(drawKey = "test") }
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue("today's dot is the last thing drawn", picture().columns(like(TodayMark.light)).isEmpty())
        composeRule.mainClock.advanceTimeBy(300)
        assertTrue(picture().columns(like(TodayMark.light)).size.toDp() in 12f..15f)
    }

    @Test
    fun withReducedMotion_theWholeChartIsThereAtOnce() {
        composeRule.mainClock.autoAdvance = false
        show(calm = true) { Week(drawKey = "test") }
        composeRule.mainClock.advanceTimeByFrame()
        assertTrue(picture().columns(like(TodayMark.light)).size.toDp() in 12f..15f)
    }
}
