package com.spartan.ui.theme

import android.provider.Settings
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Spartan design tokens — a small, disciplined system so every screen reads as one product.
 * Spacing follows a 4/8/12/16/20/24 scale; radii, motion timings, and readiness-band colors are
 * centralized so nothing drifts.
 */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val section = 32.dp // between page sections
}

/**
 * Corner radii, the one source for both SpartanShapes (Theme.kt) and hand-drawn shapes: chip = shapes
 * extraSmall, tile = small, medium = medium, card = large, extraLarge = extraLarge. Metric and action
 * cards are [card] (20dp), the one hero per screen is [hero] (28dp), chips and the primary button are
 * full pills (CircleShape). The action row's completion morph runs card → extraLarge (20 → 28dp).
 */
object Radius {
    val chip = 8.dp
    val tile = 14.dp
    val medium = 16.dp
    val card = 20.dp
    val extraLarge = 28.dp
    val hero = extraLarge
}

/** Every action row and icon button is at least this tall and wide, even when its icon is smaller. */
val MinTouchTarget = 48.dp

/**
 * Motion is spring-based and only answers a state change — checking an action, revealing the
 * verdict, drawing a chart. Nothing loops, and every caller checks [rememberReducedMotion] first and
 * shows the final state instead. The tween durations remain for opacity fades.
 */
object Motion {
    const val fast = 140      // micro-interactions (check-off)
    const val medium = 220    // card expand / state change

    /**
     * For anything that draws a real value — the recovery ring, a chart line. Critically damped, so
     * it never overshoots: a ring for 64% must never show 66% on its way there.
     */
    fun <T> measure(): SpringSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessVeryLow)

    /** A layout or colour settling after a state change (expand, reflow, container tint). */
    fun <T> settle(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)

    /** A shape giving way under the finger: quick, with a little life. Never for a value. */
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 0.6f, stiffness = 800f)
}

/**
 * True while the calmer theme is on. [SpartanTheme] provides it and [rememberReducedMotion] reads
 * it, so the calmer theme stills the motion that checks rememberReducedMotion: sweeps, expands,
 * item placements and the one-shot Lottie moments. Library motion that never asks (sheet slides,
 * switch thumbs) follows only the system reduce-motion setting.
 */
val LocalCalmMode = staticCompositionLocalOf { false }

/**
 * True when the user has disabled animations system-wide (animator duration scale 0) or turned on
 * the calmer theme ([LocalCalmMode]). Movement animations (sweeps, expands, placements), list-item
 * fades and the one-shot moments (ring sweep, chart draw-in, check pop) show their final state
 * straight away; a one-shot is still used up, so it never plays later on an ordinary visit.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val resolver = context.contentResolver
    fun animationsOff() = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    var systemAnimationsOff by remember(resolver) { mutableStateOf(animationsOff()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { systemAnimationsOff = animationsOff() }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        systemAnimationsOff = animationsOff()
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return systemAnimationsOff || LocalCalmMode.current
}

/**
 * The completion check uses Spartan teal and its accessible on-primary check mark. ≥3:1 against the row surface and between circle and mark.
 */
@Composable
fun completionGreen(): Color = MaterialTheme.colorScheme.primary

@Composable
fun onCompletionGreen(): Color = MaterialTheme.colorScheme.onPrimary
