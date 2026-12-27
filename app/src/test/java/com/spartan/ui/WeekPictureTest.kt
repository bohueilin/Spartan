package com.spartan.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.components.WeekPicture
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.weekBlockColors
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
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/**
 * The week over the hills: TalkBack hears every day once, with its date and whether anything was
 * done; a done day carries a check, so nobody has to tell teal from grey; a day that is not known is
 * not drawn; and the names under the marks never run together, on a small phone at the largest text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h400dp-xhdpi")
class WeekPictureTest {

    private val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** As in TrendChartTest: release-variant unit tests have no ui-test-manifest activity entry. */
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

    private val today = LocalDate.of(2026, 12, 24)

    private fun show(days: List<Boolean>, fontScale: Float = 1f) {
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SpartanTheme {
                    val block = weekBlockColors(dark = false, calm = false)
                    Box(Modifier.background(block.fill).padding(horizontal = 20.dp)) { WeekPicture(days, today, block) }
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** Everything TalkBack can stop on, in order. */
    private fun spoken(): List<String> =
        composeRule.onAllNodes(SemanticsMatcher("speaks") { SemanticsProperties.ContentDescription in it.config || SemanticsProperties.Text in it.config })
            .fetchSemanticsNodes().map { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.single() ?: node.config[SemanticsProperties.Text].single().text
            }

    private fun day(daysAgo: Long, done: Boolean): String {
        val date = today.minusDays(daysAgo).format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
        return "$date, ${if (done) "action completed" else "no action logged"}"
    }

    /** Software-draws the window (captureToImage waits on a frame commit Robolectric never sends). */
    private fun draw(): Bitmap {
        val root = composeRule.activity.window.decorView
        return Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
    }

    @Test
    fun theWeek_isOneStop_oldestFirst_andTodayLast() {
        show(listOf(true, false, false, true, false, false, true))

        assertEquals(
            listOf(listOf(day(6, true), day(5, false), day(4, false), day(3, true), day(2, false), day(1, false), day(0, true)).joinToString(". ")),
            spoken(),
        )
    }

    @Test
    fun aDayThatIsNotKnown_isNotDrawnOrSpoken() {
        show(listOf(true, false))
        assertEquals(listOf(day(1, true) + ". " + day(0, false)), spoken())
    }

    @Test
    fun withNoDaysKnown_thereIsNoPicture() {
        show(emptyList())
        assertEquals(emptyList<String>(), spoken())
        composeRule.onNode(SemanticsMatcher("root") { it.isRoot }).fetchSemanticsNode().children.forEach { assertEquals(0, it.size.height) }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels; the legacy canvas draws nothing
    fun aDoneDay_isACheckOnATile_andAnyOtherAnEmptyOutline() {
        show(listOf(true, false, true, false, false, false, true))
        val image = draw()

        // Seven equal tiles, 6dp apart, inside the 20dp gutters. All end 72dp down; today's is the taller.
        val tile = (image.width / 2 - 40 - 6 * 6) / 7f
        fun colours(mark: Int): Set<Int> {
            val x = 20 + mark * (tile + 6) + tile / 2
            val y = if (mark == 6) 36 else 44
            return (-7..7).flatMap { dy -> (-7..7).map { dx -> image.getPixel(((x + dx) * 2).toInt(), (y + dy) * 2) } }.toSet()
        }
        for (done in listOf(0, 2, 6)) assertTrue("day $done has no check: ${contrast(colours(done))}", contrast(colours(done)) >= 3.0)
        for (open in listOf(1, 3, 4, 5)) assertTrue("day $open is not empty: ${contrast(colours(open))}", contrast(colours(open)) < 1.1)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h500dp-xhdpi")
    fun onASmallPhone_theSevenNamesStayApart() {
        show(List(7) { false })
        assertEquals(7, namesApart(1f))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w320dp-h500dp-xhdpi")
    fun atDoubleText_theSevenNamesStillStayApart() {
        show(List(7) { false }, fontScale = 2f)
        assertEquals(7, namesApart(2f))
    }

    /** How many separate words stand in the line of names: runs of ink with 4dp or more clear between them. */
    private fun namesApart(fontScale: Float): Int {
        val image = draw()
        val rows = (78 * 2)..((74 + (18 * fontScale).toInt()) * 2)
        // Nothing is drawn in the gutter, so its colour is each line's own background.
        val ink = (0 until image.width).filter { x -> rows.any { y -> luminance(image.getPixel(x, y)).let { abs(it - luminance(image.getPixel(4, y))) > 0.12 } } }
        return ink.zipWithNext().count { (a, b) -> b - a >= 4 * 2 } + 1
    }

    private fun contrast(colours: Set<Int>): Double {
        val light = colours.map(::luminance)
        return (light.max() + 0.05) / (light.min() + 0.05)
    }

    private fun luminance(pixel: Int): Double = android.graphics.Color.luminance(pixel).toDouble()
}
