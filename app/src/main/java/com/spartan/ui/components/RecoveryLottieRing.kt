package com.spartan.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import com.spartan.R
import com.spartan.ui.theme.Motion
import com.spartan.ui.theme.rememberReducedMotion
import org.json.JSONArray

/** Preserve the supplied artwork, replacing its example endpoint before Lottie parses it. */
internal fun recoveryRingJson(source: String, score: Int): String {
    val json = androidLottieJson(source)
    val groups = json.getJSONArray("layers").getJSONObject(0).getJSONArray("shapes")
    val items = groups.getJSONObject(1).getJSONArray("it")
    for (index in 0 until items.length()) {
        val shape = items.getJSONObject(index)
        when (shape.getString("ty")) {
            "tm" -> shape.getJSONObject("e").getJSONArray("k").getJSONObject(1)
                .getJSONArray("s").put(0, score.coerceIn(0, 100))
            // Butt caps stop at the measured angle rather than extending beyond the real value.
            "st" -> shape.put("lc", 1)
        }
    }
    // Lottie paints shape groups back to front; keep the value arc above its track.
    json.getJSONArray("layers").getJSONObject(0).put("shapes", JSONArray().put(groups.get(1)).put(groups.get(0)))
    return json.toString()
}

/** A cropped, recoloured v2 ring. The parent provides its spoken score/zone; artwork is silent. */
@Composable
internal fun RecoveryLottieRing(
    score: Int,
    arcColor: Color,
    trackColor: Color,
    playOnce: Boolean,
    onPlayed: () -> Unit,
    modifier: Modifier,
    strokeWidth: Dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val playback = remember { oneShotPlayback(true, playOnce, reducedMotion) }
    val reveal = remember { Animatable(if (playback == OneShot.PLAY_ONCE) 0f else 1f) }
    val latestOnPlayed by rememberUpdatedState(onPlayed)
    LaunchedEffect(Unit) { if (playOnce) latestOnPlayed() }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) reveal.snapTo(1f) else reveal.animateTo(1f, Motion.measure())
    }
    val resources = LocalContext.current.resources
    val source = remember(resources) { resources.openRawResource(R.raw.spartan_ring_v2).bufferedReader().use { it.readText() } }
    val json = remember(source, score) { recoveryRingJson(source, score) }
    val composition by rememberLottieComposition(LottieCompositionSpec.JsonString(json))
    val colors = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, trackColor.toArgb(), "ring", "track", "**"),
        rememberLottieDynamicProperty(LottieProperty.STROKE_COLOR, arcColor.toArgb(), "ring", "fill", "**"),
    )
    val effectivePlayback = if (reducedMotion) OneShot.SHOW_FINAL else playback
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val artwork = Modifier.fillMaxSize().clearAndSetSemantics { oneShot = effectivePlayback }
        if (composition != null) {
            LottieAnimation(
                composition, progress = { if (reducedMotion) 1f else reveal.value },
                modifier = artwork, dynamicProperties = colors, contentScale = RingCrop,
            )
        } else {
            Canvas(artwork) {
                val stroke = strokeWidth.toPx()
                val origin = Offset(stroke / 2, stroke / 2)
                val bounds = Size(size.width - stroke, size.height - stroke)
                drawArc(trackColor, 0f, 360f, false, origin, bounds, style = Stroke(stroke))
                val progress = if (reducedMotion || playback == OneShot.SHOW_FINAL) 1f else reveal.value
                drawArc(arcColor, -90f, 360 * ringFraction(score) * progress, false, origin, bounds, style = Stroke(stroke))
            }
        }
        content()
    }
}

private object RingCrop : ContentScale {
    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        // The source is 320x240; the ring and stroke occupy a centred 196x196 square.
        val factor = dstSize.minDimension / (srcSize.width * 196f / 320f)
        return ScaleFactor(factor, factor)
    }
}
