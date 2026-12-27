package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.core.app.ApplicationProvider
import com.spartan.ui.screens.StatusStrip
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.TodayColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/** The clock stays readable on whichever block is behind it, also while one tab fades into the next. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp")
class StatusStripTest {

    private val compose = createAndroidComposeRule<ComponentActivity>()

    /** As in CalmThemeTest: release-variant unit tests have no ui-test-manifest activity entry. */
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
    }).around(compose)

    private val teal = TodayColors(Color(0xFF0B5D4E), Color.White)
    private val yellow = TodayColors(Color(0xFFFFC72E), Color.Black)

    @Test
    fun theIcons_followTheTabThatIsOpen_andGoBackToThePagesOwnAfterIt() {
        // A light page starts with dark icons, as the app does.
        compose.runOnIdle { compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars = true } }
        var open by mutableStateOf(listOf(yellow))
        compose.setContent {
            SpartanTheme { open.forEach { block -> key(block) { StatusStrip(block, Color.White, rememberLazyListState()) } } }
        }
        fun darkIcons(shown: List<TodayColors>): Boolean {
            compose.runOnIdle { open = shown }
            compose.waitForIdle()
            return compose.runOnIdle { compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars } }
        }
        assertEquals("yellow", true, darkIcons(listOf(yellow)))
        assertEquals("teal fading in", false, darkIcons(listOf(yellow, teal)))
        assertEquals("yellow gone", false, darkIcons(listOf(teal)))
        assertEquals("a white page", true, darkIcons(emptyList()))
    }
}
