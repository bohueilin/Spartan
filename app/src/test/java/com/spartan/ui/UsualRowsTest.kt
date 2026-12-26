package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.Signal
import com.spartan.domain.engine.SignalPosition
import com.spartan.domain.model.MetricType
import com.spartan.ui.components.UsualReading
import com.spartan.ui.components.UsualRows
import com.spartan.ui.components.usualOffset
import com.spartan.ui.components.usualX
import com.spartan.ui.theme.SpartanTheme
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/** Today's dot against your usual: the picture must always agree with the word. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UsualRowsTest {
    private val compose = createComposeRule()

    /** Release-variant tests have no test activity in their manifest, so it is registered here. */
    @get:Rule val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            Shadows.shadowOf(context.packageManager).addOrUpdateActivity(ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = context.packageName
            })
        }
    }).around(compose)

    private fun signal(latest: Double, low: Double?, high: Double?, position: SignalPosition) =
        Signal(MetricType.HRV_RMSSD, latest, listOf(latest), low, high, position)

    @Test
    fun offset_isZeroInTheMiddleOfYourUsual_andOneAtItsEdges() {
        assertEquals(0f, usualOffset(signal(60.0, 50.0, 70.0, SignalPosition.WITHIN))!!, 0.001f)
        assertEquals(1f, usualOffset(signal(70.0, 50.0, 70.0, SignalPosition.WITHIN))!!, 0.001f)
        assertEquals(-2f, usualOffset(signal(40.0, 50.0, 70.0, SignalPosition.BELOW))!!, 0.001f)
        assertNull(usualOffset(signal(40.0, null, null, SignalPosition.LEARNING)))
    }

    @Test
    fun aUsualOfOneSingleValue_stillPlacesTheDotOnTheRightSide() {
        assertEquals(0f, usualOffset(signal(60.0, 60.0, 60.0, SignalPosition.WITHIN))!!, 0.001f)
        assertTrue(usualOffset(signal(61.0, 60.0, 60.0, SignalPosition.ABOVE))!! > 1f)
        assertTrue(usualOffset(signal(59.0, 60.0, 60.0, SignalPosition.BELOW))!! < -1f)
    }

    @Test
    fun theDotSitsWhollyInsideYourUsual_orWhollyOutsideIt_andNeverLeavesTheTrack() {
        val half = 20f
        val end = 60f
        val radius = 7f
        fun x(offset: Float) = usualX(offset, half, end, radius)
        for (inside in listOf(-1f, -0.4f, 0f, 0.9f, 1f)) assertTrue(abs(x(inside)) + radius <= half + 0.01f)
        for (outside in listOf(-40f, -1.01f, 1.01f, 1.5f, 3f, 900f)) {
            assertTrue("$outside", abs(x(outside)) - radius > half)
            assertTrue("$outside", abs(x(outside)) + radius <= end + 0.01f)
        }
        assertTrue(x(1.2f) < x(2f))
        assertEquals(-x(1.7f), x(-1.7f), 0.001f)
    }

    @Test
    fun aRow_isOneSpokenButton_thatOpensItsReading() {
        var opened = false
        compose.setContent {
            SpartanTheme {
                UsualRows(
                    listOf(
                        UsualReading("HRV", "58 ms", offset = -2f, spoken = "HRV 58 ms, below your usual", onClickLabel = "Open HRV", onClick = { opened = true }),
                        UsualReading("Strain", "9.4", offset = null, spoken = "Strain 9.4, learning your usual", onClickLabel = "Open strain", onClick = {}),
                    ),
                )
            }
        }
        compose.onNodeWithContentDescription("HRV 58 ms, below your usual").assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(opened)
        assertEquals(
            "Open HRV",
            compose.onNodeWithContentDescription("HRV 58 ms, below your usual").fetchSemanticsNode().config[SemanticsActions.OnClick].label,
        )
        // The three words over the picture stay silent: every row already says where it sits.
        compose.onNodeWithText("Usual").assertDoesNotExist()
    }
}
