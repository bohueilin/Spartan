package com.spartan.ui

import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.model.KeyPath
import com.airbnb.lottie.value.LottieValueCallback
import com.spartan.R
import com.spartan.ui.components.CompletionCheck
import com.spartan.ui.components.OneShot
import com.spartan.ui.components.OneShotKey
import com.spartan.ui.theme.SpartanTheme
import com.spartan.ui.theme.LocalCalmMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The one-shot Lottie moments on the JVM: shipped files parse with their documented timelines,
 * the runtime v2 adaptations draw real values and recoloured pixels (native graphics), and
 * the check plays once only on a change the user saw — never on a screen visit or with
 * reduce-motion on. A plain Application keeps
 * app start-up (Hilt, WorkManager) out of UI tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LottieMomentsTest {

    private val composeRule = createComposeRule()

    /**
     * ComponentActivity, which the compose rule launches, is declared by ui-test-manifest — a
     * debugImplementation dependency. Release-variant unit tests (Kover's report runs them) have no
     * such entry, so register it with Robolectric's package manager before the rule starts.
     */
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

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun restoreAnimatorScale() {
        setAnimatorScale(1f)
    }

    /** Reduce-motion as the system expresses it: animator duration scale 0. */
    private fun setAnimatorScale(scale: Float) {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
    }

    private fun load(rawRes: Int): LottieComposition {
        val result = LottieCompositionFactory.fromRawResSync(context, rawRes, null)
        return requireNotNull(result.value) { "res/raw failed to parse: ${result.exception}" }
    }

    private fun assertPlayback(expected: OneShot) {
        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true)
            .assert(SemanticsMatcher.expectValue(OneShotKey, expected))
    }

    /** Draws [composition] at [progress] into a bitmap of its own size, after [setUp] (recolouring). */
    private fun render(composition: LottieComposition, progress: Float, setUp: LottieDrawable.() -> Unit): Bitmap {
        val bounds = composition.bounds
        val bitmap = Bitmap.createBitmap(bounds.width(), bounds.height(), Bitmap.Config.ARGB_8888)
        val drawable = LottieDrawable()
        drawable.setComposition(composition)
        drawable.setUp()
        drawable.setBounds(0, 0, bounds.width(), bounds.height())
        drawable.progress = progress
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    /** The pixel at composition-unit coordinates, for a composition [unitWidth] units wide. */
    private fun Bitmap.unitPixel(x: Float, y: Float, unitWidth: Float): Int {
        val pxPerUnit = width / unitWidth
        return getPixel((x * pxPerUnit).toInt(), (y * pxPerUnit).toInt())
    }

    // --- The shipped files ---

    @Test
    fun suppliedCheckoffParsesWithRealLottie() {
        assertEquals(72f, load(R.raw.spartan_checkoff_v2).durationFrames, 0.02f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun suppliedCheckoff_drawsRecolouredCircleAndCheck() {
        val source = context.resources.openRawResource(R.raw.spartan_checkoff_v2).bufferedReader().use { it.readText() }
        val composition = requireNotNull(LottieCompositionFactory.fromJsonStringSync(com.spartan.ui.components.checkoffJson(source), null).value)
        val bitmap = render(composition, 1f) {
            addValueCallback(KeyPath("check-circle", "circle", "**"), LottieProperty.COLOR, LottieValueCallback(Color.RED))
            addValueCallback(KeyPath("check-circle", "check", "**"), LottieProperty.STROKE_COLOR, LottieValueCallback(Color.BLUE))
        }
        assertEquals("circle fill", Color.RED, bitmap.unitPixel(120f, 50f, 240f))
        assertEquals("check stroke", Color.BLUE, bitmap.unitPixel(114f, 98f, 240f))
        bitmap.recycle()
    }

    // --- CompletionCheck ---

    @Test
    fun completionCheck_alreadyDoneOnAVisit_showsTheFinalFrame_withoutAutoplay() {
        composeRule.setContent { SpartanTheme { CompletionCheck(done = true) } }
        assertPlayback(OneShot.SHOW_FINAL)
        // A visual inside the caller's 48dp target, never the target itself.
        composeRule.onNode(SemanticsMatcher.keyIsDefined(OneShotKey), useUnmergedTree = true).assertWidthIsEqualTo(32.dp)
    }

    @Test
    fun completionCheck_checkedWhileShown_playsOnce_andUncheckingShowsTheStart() {
        var done by mutableStateOf(false)
        composeRule.setContent { SpartanTheme { CompletionCheck(done = done) } }
        assertPlayback(OneShot.SHOW_START)
        done = true
        assertPlayback(OneShot.PLAY_ONCE)
        done = false
        assertPlayback(OneShot.SHOW_START)
    }

    @Test
    fun completionCheck_reducedMotion_showsTheFinalFrame() {
        setAnimatorScale(0f)
        var done by mutableStateOf(false)
        composeRule.setContent { SpartanTheme { CompletionCheck(done = done) } }
        done = true
        assertPlayback(OneShot.SHOW_FINAL)
    }

    @Test
    fun completionCheck_reducedMotionDuringPlaybackConsumesTheAnimation() {
        var calmer by mutableStateOf(false)
        var done by mutableStateOf(false)
        composeRule.setContent {
            SpartanTheme {
                CompositionLocalProvider(LocalCalmMode provides calmer) { CompletionCheck(done) }
            }
        }
        done = true
        assertPlayback(OneShot.PLAY_ONCE)
        calmer = true
        assertPlayback(OneShot.SHOW_FINAL)
        calmer = false
        assertPlayback(OneShot.SHOW_FINAL)
    }

    // --- rememberCompletionMorph ---
}
