package com.spartan.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import com.spartan.ui.components.SpartanSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.spartan.R
import com.spartan.data.profile.ProfileCrop
import com.spartan.ui.theme.MinTouchTarget
import com.spartan.ui.theme.Radius
import com.spartan.ui.theme.Spacing
import kotlin.math.roundToInt

/** Sliders make every crop adjustment available to TalkBack, keyboard and switch-access users. */
@Composable
internal fun ProfilePhotoCropDialog(
    source: Bitmap,
    busy: Boolean,
    onSave: (ProfileCrop) -> Unit,
    onCancel: () -> Unit,
) {
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    var horizontal by rememberSaveable { mutableFloatStateOf(.5f) }
    var vertical by rememberSaveable { mutableFloatStateOf(.5f) }
    val image = remember(source) { source.asImageBitmap() }
    val crop = ProfileCrop(zoom, horizontal, vertical)
    val previewDescription = stringResource(R.string.profile_photo_crop_preview)
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(Spacing.lg).widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(Radius.hero),
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(Spacing.xxl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.profile_photo_crop_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth().semantics { heading() })
                Text(stringResource(R.string.profile_photo_crop_body), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Canvas(
                    Modifier.widthIn(max = 360.dp).fillMaxWidth().aspectRatio(1f)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .semantics { contentDescription = previewDescription },
                ) {
                    val bounds = crop.bounds(source.width, source.height)
                    drawImage(image, srcOffset = IntOffset(bounds.left, bounds.top),
                        srcSize = IntSize(bounds.width(), bounds.height()),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                    // Dim what the round avatar cuts off, so the preview shows the circle the profile will.
                    clipPath(Path().apply { addOval(Rect(Offset.Zero, size)) }, ClipOp.Difference) {
                        drawRect(Color.Black.copy(alpha = 0.45f))
                    }
                    drawCircle(Color.White, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                }
                // At this zoom the square may already span a side of the photo: then that slider moves nothing.
                val side = minOf(source.width, source.height) / zoom
                CropControl(stringResource(R.string.profile_photo_zoom), zoom, 1f..3f, !busy) { zoom = it }
                CropControl(stringResource(R.string.profile_photo_horizontal), horizontal, 0f..1f, !busy && source.width - side >= 1f,
                    stringResource(R.string.profile_photo_zoom_to_move_horizontal)) { horizontal = it }
                CropControl(stringResource(R.string.profile_photo_vertical), vertical, 0f..1f, !busy && source.height - side >= 1f,
                    stringResource(R.string.profile_photo_zoom_to_move_vertical)) { vertical = it }
                // Stack action labels naturally at larger font scales; each owns a 48dp target.
                Button(onClick = { onSave(crop) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.sm).heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.profile_photo_save))
                }
                TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)) {
                    Text(stringResource(R.string.profile_photo_cancel))
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CropControl(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    disabledHint: String? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { invisibleToUser() })
        SpartanSlider(
            value = value, onValueChange = onChange, valueRange = range, enabled = enabled,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
        if (!enabled && disabledHint != null) {
            Text(disabledHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
