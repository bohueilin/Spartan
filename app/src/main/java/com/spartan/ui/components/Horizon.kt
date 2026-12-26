package com.spartan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.Scene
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

/** Clear sky above the scale, so a score of 100 stays under the date. */
private val Headroom = 8.dp

private val SunRadius = 22.dp
private val SunGap = 10.dp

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

/** How far above the horizon [score] sits when 100 is [plot] tall: a true scale, never stretched. */
internal fun scoreHeight(score: Float, plot: Float): Float = score.coerceIn(0f, 100f) / 100f * plot

/** The sun's centre: 73% across, or further left when large text needs the room for its number. */
internal fun sunCentre(width: Float, numberWidth: Float, radius: Float, gap: Float, gutter: Float): Float =
    minOf(width * 0.73f, width - gutter - numberWidth - gap - radius)

/** The height of the 0 to 100 scale. Short windows get less picture, so the first step stays on screen. */
internal fun plotHeight(windowHeight: Dp): Dp = (windowHeight * 0.13f).coerceIn(84.dp, 116.dp)

/** From the bottom of the header to where the picture has faded into the page. */
internal fun pictureHeight(windowHeight: Dp): Dp = Headroom + plotHeight(windowHeight) + Ground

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

/**
 * Today's recovery as the sun over the hills. Its height is [score] on a true 0 to 100 scale and the
 * pale band is the person's own usual range on the same scale, so "higher or lower than usual" is
 * seen before it is read. Without a [score] there is no sun, never a zero.
 *
 * The sun rises once, on the first sight of the day's score ([playOnce], [onPlayed]); the number
 * beside it never moves or counts. Reduced motion and the calmer theme show it in place. The picture
 * is silent to TalkBack: the caller speaks the reading.
 *
 * [header] sits on the sky and [content] below the hills. [modifier] is for the scale and [content]
 * together and leaves the header out, so a caller can make them one button.
 */
@Composable
fun Horizon(
    scene: Scene,
    score: Int?,
    usual: ClosedFloatingPointRange<Float>?,
    modifier: Modifier = Modifier,
    number: String = "",
    caption: String = "",
    usualLabel: String = "",
    playOnce: Boolean = false,
    onPlayed: () -> Unit = {},
    header: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val window = LocalConfiguration.current.screenHeightDp.dp
    val plot = plotHeight(window)
    val numberStyle = MaterialTheme.typography.headlineMedium
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val captionStyle = MaterialTheme.typography.labelSmall
    // Room for "100%" and the caption at the current text size, so the sun does not shift as scores change.
    val numberWidth = remember(numberStyle, captionStyle, caption, density) {
        maxOf(measurer.measure("100%", numberStyle, density = density).size.width, measurer.measure(caption, captionStyle, density = density).size.width).toFloat()
    }
    fun sunX(width: Float) = with(density) { sunCentre(width, numberWidth, SunRadius.toPx(), SunGap.toPx(), pageGutter(width)) }

    val reducedMotion = rememberReducedMotion()
    // Decided once per visit: the caller turning playOnce off after onPlayed must not cut it short.
    val playback = remember { oneShotPlayback(endState = score != null, changedWhileShown = playOnce, reducedMotion = reducedMotion) }
    val latestOnPlayed by rememberUpdatedState(onPlayed)
    val risen = remember { Animatable(if (playback == OneShot.PLAY_ONCE) BELOW_THE_HILLS else score?.toFloat() ?: 0f) }
    var reported by remember { mutableStateOf(false) }
    LaunchedEffect(score, reducedMotion) {
        val target = score?.toFloat() ?: return@LaunchedEffect
        if (playOnce && !reported) {
            reported = true
            latestOnPlayed()
        }
        if (reducedMotion) risen.snapTo(target) else risen.animateTo(target, Motion.measure())
    }

    var headerHeight by remember { mutableIntStateOf(0) }
    Column(
        Modifier.fillMaxWidth().drawWithCache {
            val scale = plot.toPx()
            val horizon = headerHeight + Headroom.toPx() + scale
            val sky = Brush.verticalGradient(scene.sky, endY = horizon + 8.dp.toPx())
            val x = sunX(size.width)
            val hills = hills(scene, horizon, x)
            val sun = sun(scene, SunRadius.toPx())
            onDrawBehind {
                drawRect(sky)
                if (usual != null) {
                    val top = horizon - scoreHeight(usual.endInclusive, scale)
                    // Never thinner than a line you can see, even when every recent day matched.
                    val height = maxOf(horizon - scoreHeight(usual.start, scale) - top, 3.dp.toPx())
                    drawRect(scene.band, Offset(0f, top), Size(size.width, height))
                }
                if (score != null) sun(Offset(x, horizon - risen.value / 100f * scale))
                hills()
            }
        },
    ) {
        Box(Modifier.onSizeChanged { headerHeight = it.height }) { header() }
        Column(modifier.fillMaxWidth()) {
            val ink = MaterialTheme.colorScheme.onSurface
            Layout(
                content = {
                    Text(number, style = numberStyle, color = ink, maxLines = 1, softWrap = false)
                    Text(caption, style = captionStyle, color = ink, maxLines = 1, softWrap = false)
                    Text(usualLabel, style = captionStyle, color = ink)
                },
                modifier = Modifier.semantics { if (score != null) oneShot = if (reducedMotion) OneShot.SHOW_FINAL else playback },
            ) { (numberText, captionText, usualText), constraints ->
                val gutter = pageGutter(constraints.maxWidth.toFloat())
                val horizon = (Headroom + plot).toPx()
                val x = sunX(constraints.maxWidth.toFloat())
                val beside = (x + (SunRadius + SunGap).toPx()).toInt()
                val value = numberText.measure(Constraints())
                val name = captionText.measure(Constraints())
                val label = usualText.measure(Constraints(maxWidth = (x - (SunRadius + SunGap).toPx() - gutter).toInt().coerceAtLeast(0)))
                layout(constraints.maxWidth, pictureHeight(window).roundToPx()) {
                    val sunY = horizon - scoreHeight(score?.toFloat() ?: 0f, plot.toPx())
                    // Centred on the sun as one block, which also keeps the caption off the hills on a low day.
                    val underNumber = value.height - 3.dp.toPx()
                    val top = sunY - (underNumber + name.height) / 2f
                    value.place(beside, top.toInt())
                    name.place(beside, (top + underNumber).toInt())
                    if (usual != null) {
                        // On the band's upper edge, or under the band when that would run into the header.
                        val above = horizon - scoreHeight(usual.endInclusive, plot.toPx()) - label.height - 2.dp.toPx()
                        val below = horizon - scoreHeight(usual.start, plot.toPx()) + 2.dp.toPx()
                        label.place(gutter.toInt(), (if (above >= -Headroom.toPx()) above else below).toInt())
                    }
                }
            }
            content()
        }
    }
}

/** Where the sun starts its one rise of the day: just behind the hills. */
private const val BELOW_THE_HILLS = -45f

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
