package com.spartan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Scene
import com.spartan.ui.theme.TodayColors
import com.spartan.ui.theme.rememberReducedMotion
import kotlin.math.floor

/**
 * One line of hills, in dp: a [seed], how wide its waves are, how many finer waves sit on top and how
 * strong they are, how far it rises, and where its middle sits below the score-0 line. The same
 * numbers always grow the same hills at any width, so there is no picture to ship or crop.
 */
internal class Hill(val seed: Int, val wave: Float, val detail: Int, val roughness: Float, val rise: Float, val base: Float)

/** Farthest first. The first has its summit on the left and a valley where the sun sits ([VALLEY]). */
internal val Hills = listOf(
    Hill(seed = 28, wave = 150f, detail = 6, roughness = 0.52f, rise = 46f, base = -8f),
    Hill(seed = 29, wave = 190f, detail = 5, roughness = 0.48f, rise = 22f, base = 10f),
    Hill(seed = 30, wave = 230f, detail = 4, roughness = 0.42f, rise = 14f, base = 25f),
    Hill(seed = 31, wave = 300f, detail = 3, roughness = 0.36f, rise = 10f, base = 40f),
)

/** Where the farthest hills dip, in dp from the left. The scene is shifted so the sun is always over it. */
private const val VALLEY = 300f

/** From the score-0 line down to where only page colour is left. */
internal val Ground = 60.dp

/** Repeatable noise between -1 and 1 for a whole number. */
private fun noise(seed: Int, at: Int): Float {
    var h = at * 374761393 + seed * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f * 2f - 1f
}

/** A slow wave with finer ones on top, between -1 and 1. */
private fun waves(seed: Int, x: Float, detail: Int, roughness: Float): Float {
    var sum = 0f
    var total = 0f
    var strength = 1f
    var at = x
    repeat(detail) { octave ->
        val left = floor(at).toInt()
        val part = at - left
        sum += strength * (noise(seed + octave, left) * (1 - part) + noise(seed + octave, left + 1) * part)
        total += strength
        strength *= roughness
        at *= 2
    }
    return sum / total
}

/** How far below the score-0 line [hill] tops out at [x], in dp. Negative is above the line. */
internal fun hillTop(hill: Hill, x: Float): Float = hill.base - hill.rise * waves(hill.seed, x / hill.wave, hill.detail, hill.roughness)

/** Prepares the sun and its glow: solid just past the edge, so the edge stays clear on a pale sky, then gone. */
private fun CacheDrawScope.sun(scene: Scene, radius: Float): DrawScope.(Offset) -> Unit {
    val reach = maxOf(radius, 1f) * 2.2f
    val edge = (radius + 2.dp.toPx()) / reach
    val glow = Brush.radialGradient(
        edge to scene.glow, edge + 0.08f to scene.glow.copy(alpha = scene.glow.alpha / 2), 1f to scene.glow.copy(alpha = 0f),
        center = Offset.Zero, radius = reach,
    )
    return { centre ->
        translate(centre.x, centre.y) {
            drawCircle(glow, reach, Offset.Zero)
            drawCircle(scene.sun, radius, Offset.Zero)
        }
    }
}

/** Prepares the four lines of hills and their pines, [ground] px down, with the valley at [valley] px. */
internal fun CacheDrawScope.hills(scene: Scene, ground: Float, valley: Float): DrawScope.() -> Unit {
    val step = 3f
    val shift = VALLEY - valley / density
    val columns = (size.width / density / step).toInt() + 2
    val floor = size.height
    val lines = Hills.mapIndexed { i, hill ->
        val path = Path()
        for (c in 0 until columns) {
            val x = c * step
            val y = ground + hillTop(hill, x + shift) * density
            if (c == 0) path.moveTo(0f, y) else path.lineTo(x * density, y)
        }
        path.lineTo((columns - 1) * step * density, floor)
        path.lineTo(0f, floor)
        path.close()
        val near = i == Hills.lastIndex
        val top = ground + (hill.base - hill.rise) * density
        // Each line fades toward the page as if into mist. The nearest one becomes the page.
        val end = if (near) ground + (Ground.value - 4f) * density else ground + (hill.base + 60f) * density
        path to Brush.verticalGradient(listOf(scene.hills[i], if (near) scene.page else lerp(scene.hills[i], scene.page, 0.5f)), top, end)
    }
    val trees = pines(ground, shift)
    return {
        lines.forEachIndexed { i, (path, brush) ->
            if (i == lines.lastIndex) drawPath(trees, scene.trees)
            drawPath(path, brush)
        }
    }
}

/** Stands of small pines along the nearest line. */
private fun CacheDrawScope.pines(ground: Float, shift: Float): Path {
    val near = Hills.last()
    val spacing = 11f
    val path = Path()
    val first = floor(shift / spacing).toInt()
    val last = ((size.width / density + shift) / spacing).toInt() + 1
    for (i in first..last) {
        if (waves(near.seed + 50, i / 9f, 2, 0.5f) < 0.02f) continue // open ground between the stands
        val x = i * spacing + noise(near.seed + 60, i) * 4f
        val height = 9f + 12f * (noise(near.seed + 70, i) + 1f) / 2f
        val foot = ground / density + hillTop(near, x) + 2f
        val half = height * 0.27f
        fun px(dx: Float) = (x - shift + dx) * density
        fun py(up: Float) = (foot - up) * density
        path.moveTo(px(0f), py(height))
        for (k in 1..4) {
            path.lineTo(px(half * k / 4f), py(height - height * k / 4.5f))
            path.lineTo(px(half * k / 8f), py(height - height * k / 4.5f))
        }
        for (k in 4 downTo 1) {
            path.lineTo(px(-half * k / 8f), py(height - height * k / 4.5f))
            path.lineTo(px(-half * k / 4f), py(height - height * k / 4.5f))
        }
        path.close()
    }
    return path
}

/** The marker and both ends of the usual share one scale, inset so 0 and 100 stay whole. */
internal fun scoreX(score: Float, width: Float, radius: Float): Float =
    radius + (width - 2 * radius) * score.coerceIn(0f, 100f) / 100f

/** The score is readable immediately. Only the marker moves, once per cycle. */
@Composable
internal fun RecoveryScale(
    colors: TodayColors,
    score: Int,
    usual: ClosedFloatingPointRange<Float>?,
    playOnce: Boolean,
    onPlayed: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    // Reporting playback changes playOnce. Keep this visit's animation running through that update.
    val playback = remember { oneShotPlayback(endState = true, changedWhileShown = playOnce, reducedMotion = reduced) }
    val marker = remember { Animatable(if (playback == OneShot.PLAY_ONCE) 0f else score.toFloat()) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(score, reduced) {
        val animate = first && playback == OneShot.PLAY_ONCE && !reduced
        if (first && playOnce) onPlayed()
        first = false
        if (animate) marker.animateTo(score.toFloat(), tween(300)) else marker.snapTo(score.toFloat())
    }
    Canvas(
        Modifier.fillMaxWidth().height(24.dp).semantics { oneShot = if (reduced) OneShot.SHOW_FINAL else playback },
    ) {
        val radius = 12.dp.toPx()
        fun x(value: Float) = scoreX(value, size.width, radius)
        val half = 7.dp.toPx()
        val line = 2.dp.toPx()
        drawRoundRect(
            colors.ink, Offset(line / 2, center.y - half), Size(size.width - line, 2 * half), CornerRadius(half), style = Stroke(line),
        )
        if (usual != null) {
            val left = x(usual.start)
            val width = maxOf(x(usual.endInclusive) - left, 3.dp.toPx())
            drawRect(colors.ink.copy(alpha = 0.8f), Offset(left, center.y - half), Size(width, 2 * half))
        }
        val point = Offset(x(marker.value), center.y)
        drawCircle(colors.ink, radius, point)
        drawCircle(colors.fill, radius - line, point)
        drawCircle(colors.ink, radius - 5.dp.toPx(), point)
    }
}

/**
 * The same hills with no reading in them, for the end of Today's path and for the first screen. The
 * picture is [height] tall and fades into [Scene.page]; [content] is laid over it from the top and
 * keeps its words below it. With a [sunRadius], a large sun comes up behind the hills once.
 */
@Composable
fun Landscape(
    scene: Scene,
    height: Dp,
    modifier: Modifier = Modifier,
    sunRadius: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var seen by rememberSaveable { mutableStateOf(false) }
    val rise = remember { Animatable(if (seen) 1f else 0f) }
    LaunchedEffect(reducedMotion) {
        seen = true
        if (reducedMotion) rise.snapTo(1f) else rise.animateTo(1f, Motion.measure())
    }
    Column(
        modifier.fillMaxWidth().drawWithCache {
            val horizon = (height - Ground).toPx()
            val sky = Brush.verticalGradient(scene.sky, endY = horizon + 8.dp.toPx())
            val x = size.width * 0.73f
            val radius = sunRadius.toPx()
            val sun = sun(scene, radius)
            val hills = hills(scene, horizon, x)
            onDrawBehind {
                drawRect(sky)
                // A large sun's glow reaches past the picture, where the words are.
                if (radius > 0f) clipRect { sun(Offset(x, horizon - radius * 0.3f + radius * 1.6f * (1f - rise.value))) }
                hills()
            }
        },
        content = content,
    )
}
