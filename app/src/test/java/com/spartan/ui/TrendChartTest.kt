package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.components.TrendChart
import com.spartan.ui.theme.SpartanTheme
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

/**
 * The latest value's label never covers the line's last step: on a falling day the drop into
 * today is the change the card reports, so every pixel column of it must still show the line.
 */
@RunWith(RobolectricTestRunner::class)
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

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun datedChart_drawsConsecutiveDays_andLeavesMissingDaysBlank() {
        val dates = List(4) { LocalDate.of(2026, 9, 28).plusDays(it.toLong()) }
        composeRule.setContent {
            SpartanTheme {
                Box(Modifier.width(312.dp)) {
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
            }
        }
        composeRule.waitForIdle()
        val root = composeRule.activity.window.decorView
        val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        val density = composeRule.density.density
        fun hasLineAt(dp: Int): Boolean = (0 until image.height).any { y ->
            val pixel = image.getPixel((dp * density).toInt(), y)
            (pixel shr 16 and 0xFF) > 204 && (pixel shr 8 and 0xFF) < 90 && (pixel and 0xFF) < 90
        }
        // Four dates span 6–306 dp. Wednesday's gap must leave the Thursday point isolated.
        assertTrue("The first two days should be connected", hasLineAt(56))
        assertTrue("Wednesday should be empty", !hasLineAt(206))
        assertTrue("The last point should still be drawn", hasLineAt(306))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels; the legacy canvas draws nothing
    fun latestLabel_neverCoversTheLastStep_at100And200PercentText() {
        var scale by mutableFloatStateOf(1f)
        val width = 312.dp // a 360dp phone less its gutters
        composeRule.setContent {
            SpartanTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Box(Modifier.width(width)) {
                        TrendChart(
                            values = listOf(72.0, 65.0, 58.0, 50.0, 55.0, 60.0, 42.0), // falls into today
                            dayLabels = listOf("Tue", "Wed", "Thu", "Fri", "Sat", "Sun", "Today"),
                            color = Color.Red, // the line is the only fully red mark
                            summary = "Recovery 42%",
                            latestLabel = "42%",
                            usualLow = 56.0,
                            usualHigh = 63.0,
                            usualLabel = "Your usual 56–63%",
                        )
                    }
                }
            }
        }

        val px = composeRule.density.density
        // Points spread across the width inset by the 6dp dot: Sun is the sixth, Today the seventh.
        val step = (width.value - 12f) * px / 6
        val sun = 6f * px + step * 5
        val today = 6f * px + step * 6
        val lineRed = { p: Int -> (p shr 16 and 0xFF) > 204 && (p shr 8 and 0xFF) < 90 && (p and 0xFF) < 90 }
        for (fontScale in listOf(1f, 2f)) {
            scale = fontScale
            composeRule.waitForIdle()
            // Software-draw the window (captureToImage waits on a frame commit Robolectric never sends).
            val root = composeRule.activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
            // Every column between Sun and Today's dot must still show the line somewhere.
            val hidden = ((sun + 2 * px).toInt()..(today - 10 * px).toInt()).filter { x ->
                (0 until image.height).none { y -> lineRed(image.getPixel(x, y)) }
            }
            assertTrue("at ${fontScale}x the label hides columns $hidden of the last step", hidden.isEmpty())
        }
    }
}
