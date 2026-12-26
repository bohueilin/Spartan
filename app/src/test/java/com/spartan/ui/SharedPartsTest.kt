package com.spartan.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.spartan.domain.engine.RecoveryZone
import com.spartan.ui.components.ClockDialog
import com.spartan.ui.components.DetailPage
import com.spartan.ui.components.DetailScaffold
import com.spartan.ui.components.DisclosureRow
import com.spartan.ui.components.Landscape
import com.spartan.ui.components.PrimaryButton
import com.spartan.ui.components.RowGroup
import com.spartan.ui.components.SpartanSheet
import com.spartan.ui.components.SwitchRow
import com.spartan.ui.components.TabHeader
import com.spartan.ui.theme.Scene
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.dayScene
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

/** The rows and sheet every settings page is made of. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SharedPartsTest {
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

    @Test
    fun aDisclosureStaysClosedUntilPressedAndSaysWhichItIs() {
        compose.setContent { SpartanTheme { RowGroup { DisclosureRow("How it works", "In short") { Text("The long part") } } } }

        val row = compose.onNodeWithText("How it works")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).assertHeightIsAtLeast(48.dp)
        compose.onAllNodesWithText("The long part").assertCountEquals(0)

        row.performClick()
        compose.onNodeWithText("The long part").assertIsDisplayed()
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))

        row.performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("The long part").assertCountEquals(0)
    }

    @Test
    fun aSwitchRowIsOneSwitchNamedByItsTitle() {
        compose.setContent {
            var on by remember { mutableStateOf(false) }
            SpartanTheme { RowGroup { SwitchRow("Calmer theme", on, { on = it }, subtitle = "Quieter colors") } }
        }

        val row = compose.onNodeWithText("Calmer theme")
        row.assertIsOff().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        row.performClick()
        row.assertIsOn()
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
    }

    @Test
    fun aSheetKeepsItsActionsInReachUnderALongBody() {
        compose.setContent {
            SpartanTheme {
                SpartanSheet("Wind down", onDismiss = {}, actions = { Text("Mark as done") }) {
                    Column { repeat(80) { Text("Line $it") } }
                }
            }
        }

        compose.onNode(isHeading()).assertIsDisplayed()
        compose.onNodeWithText("Wind down").assertIsDisplayed()
        compose.onNodeWithText("Mark as done").assertIsDisplayed()
    }

    @Test
    fun theClockStartsAtTheGivenTimeAndGivesBackMinutesAfterMidnight() {
        var picked: Int? = null
        compose.setContent { SpartanTheme { ClockDialog("Usual bedtime", 22 * 60 + 30, { picked = it }, {}) } }

        compose.onNodeWithText("Usual bedtime").assertIsDisplayed()
        compose.onNodeWithText("PM").performClick()
        compose.onNodeWithText("Save").performClick()
        assertEquals(22 * 60 + 30, picked)
    }

    @Test
    fun theClockFollowsTheDevicesTwentyFourHourSetting() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, "24")
        compose.setContent { SpartanTheme { ClockDialog("Usual bedtime", 22 * 60 + 30, {}, {}) } }

        compose.onAllNodesWithText("PM").assertCountEquals(0)
        compose.onNodeWithText("Cancel").assertIsDisplayed()
    }

    @Test
    fun aPageSaysWhatItIsForUnderItsTitle() {
        compose.setContent { SpartanTheme { DetailPage("Reminders", {}, intro = "Choose when Spartan may notify you.") {} } }

        compose.onNodeWithText("Reminders").assertIsDisplayed()
        compose.onNodeWithText("Choose when Spartan may notify you.").assertIsDisplayed()
        compose.onAllNodesWithText("Sample data").assertCountEquals(0)
    }

    @Test
    fun aPageOfSampleReadingsSaysSoInItsBar() {
        var opened = 0
        compose.setContent { SpartanTheme { DetailScaffold("HRV", {}, onSampleData = { opened++ }) {} } }

        compose.onNodeWithText("Sample data").assertIsDisplayed().performClick()
        assertEquals(1, opened)
    }

    @Test
    fun aSampleLabelThatHasToWrap_startsAtTheSameEdgeAsTheTabName() {
        compose.setContent { SpartanTheme { Box(Modifier.width(100.dp)) { TabHeader("Insights", "Today", onSampleData = {}) } } }

        val tab = compose.onNodeWithText("Insights").getUnclippedBoundsInRoot()
        val label = compose.onNodeWithText("Sample data", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("wrapped: $tab $label", label.top >= tab.bottom)
        assertEquals(tab.left, label.left)
    }

    @Test
    @Config(qualifiers = "w800dp-h1280dp")
    fun aPagesButtonIsNoWiderThanThePage_onATablet() {
        compose.setContent {
            SpartanTheme { DetailScaffold("Log a session", {}, bottomBar = { PrimaryButton("Save session", {}, Modifier.fillMaxWidth()) }) {} }
        }

        val title = compose.onNode(isHeading()).getUnclippedBoundsInRoot()
        val button = compose.onNodeWithText("Save session").getUnclippedBoundsInRoot()
        assertEquals(title.left, button.left)
        assertEquals(560.dp, button.right - button.left)
    }

    /** The words start right below the picture, and a glow behind them reads as a stain. */
    @Test
    @Config(qualifiers = "night")
    fun aLargeSunsGlowStaysInThePicture() {
        lateinit var view: View
        lateinit var scene: Scene
        compose.setContent {
            SpartanTheme {
                view = LocalView.current.rootView
                scene = dayScene(RecoveryZone.YELLOW)
                Column(Modifier.fillMaxSize().background(scene.page)) {
                    Landscape(scene, 160.dp, sunRadius = 56.dp) { Spacer(Modifier.height(160.dp)) }
                }
            }
        }

        compose.waitForIdle()
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        val below = (160 * view.resources.displayMetrics.density).toInt() + 4
        val stained = (0 until view.width).filter { image.getPixel(it, below) != scene.page.toArgb() }
        assertTrue("columns with glow under the picture: ${stained.size}", stained.isEmpty())
    }

    /** At this width the last word would stand alone if each line simply took all it could hold. */
    @Test
    fun noTextStyleLeavesOneWordAloneOnTheLastLine() {
        val alone = mutableListOf<String>()
        compose.setContent {
            SpartanTheme {
                val measurer = rememberTextMeasurer()
                val type = MaterialTheme.typography
                listOf(type.displaySmall, type.headlineLarge, type.titleMedium, type.bodyLarge, type.bodyMedium, type.bodySmall).forEach { style ->
                    val sentence = "Gentle movement suits a lower-recovery day."
                    val room = measurer.measure(sentence.removeSuffix(" day."), style).size.width + 2
                    val laidOut = measurer.measure(sentence, style, constraints = Constraints(maxWidth = room))
                    val last = laidOut.lineCount - 1
                    alone += sentence.substring(laidOut.getLineStart(last), laidOut.getLineEnd(last))
                }
            }
        }

        compose.waitForIdle()
        assertTrue("last lines: $alone", alone.none { it.trim() == "day." })
    }

    /** Moving between tabs must not make their names jump, and Progress has no sample label. */
    @Test
    fun theHeadlineStartsAtTheSameHeight_withOrWithoutASampleLabel() {
        compose.setContent {
            SpartanTheme {
                Row {
                    Box(Modifier.width(200.dp)) { TabHeader("Insights", "With", onSampleData = {}) }
                    Box(Modifier.width(200.dp)) { TabHeader("Progress", "Without") }
                }
            }
        }

        fun textTop(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top
        assertEquals(textTop("Insights"), textTop("Progress"))
        assertEquals(textTop("With"), textTop("Without"))
    }
}
