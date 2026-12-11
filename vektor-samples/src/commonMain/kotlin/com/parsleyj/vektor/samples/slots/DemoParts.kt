package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.core.geometry.Affine

private const val DEMO_GAP_DP: Int = 8
private const val MIN_VIEW_ZOOM: Float = 1f
private const val MAX_VIEW_ZOOM: Float = 8f

/** One demo screen: a one-line [caption] saying what to try and what should happen, then [content]. */
@Composable
internal fun DemoColumn(
    caption: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(DEMO_GAP_DP.dp)) {
        Text(caption, style = MaterialTheme.typography.bodyMedium)
        content()
    }
}

/** The canvas frame for the spread: full width, 2:1, and clipped to its bounds (`Vektor` does not clip itself). */
internal fun Modifier.spreadFrame(): Modifier = fillMaxWidth().aspectRatio(SPREAD_ASPECT_RATIO).clipToBounds()

/** A labelled on/off switch. */
@Composable
internal fun LabeledSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(DEMO_GAP_DP.dp), verticalAlignment = Alignment.CenterVertically) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
        Text(label)
    }
}

/** A row of single-choice chips: [options] by label, [selected] highlighted, [onSelect] with the chosen index. */
@Composable
internal fun ChoiceRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(DEMO_GAP_DP.dp)) {
        options.forEachIndexed { index, label ->
            FilterChip(selected = index == selected, onClick = { onSelect(index) }, label = { Text(label) })
        }
    }
}

/**
 * Declares one element slot per spread photo. [geometryOf] gives a photo's geometry (null keeps the
 * element's own box); it is read in layout and draw only. [content] fills each slot.
 */
@Composable
internal fun VektorSlotScope.PhotoSlots(
    clippingOf: (SpreadPhoto) -> SlotClipping = { SlotClipping.Template },
    geometryOf: (SpreadPhoto) -> SlotGeometry? = { null },
    content: @Composable (SpreadPhoto) -> Unit,
) {
    for (photo in SPREAD_PHOTOS) {
        key(photo.id) {
            Slot(
                key = photo.id,
                placement = SlotPlacement.Element(photo.id),
                geometry = { geometryOf(photo) },
                clipping = clippingOf(photo),
            ) {
                content(photo)
            }
        }
    }
}

/** One-finger pan and two-finger pinch that drive [VektorViewState.viewTransform] about the touch centroid. */
internal fun Modifier.panZoomGestures(viewState: VektorViewState): Modifier =
    pointerInput(viewState) {
        detectTransformGestures { centroid, pan, zoom, _ ->
            viewState.viewTransform = pannedAndZoomed(viewState.viewTransform, centroid, pan, zoom)
        }
    }

/** [view] zoomed by [zoom] about [centroid] then moved by [pan]; [view] itself when the zoom leaves its limits. */
internal fun pannedAndZoomed(
    view: Affine,
    centroid: Offset,
    pan: Offset,
    zoom: Float,
): Affine {
    val about = Affine.translate(centroid.x, centroid.y) * Affine.scale(zoom, zoom) * Affine.translate(-centroid.x, -centroid.y)
    val next = Affine.translate(pan.x, pan.y) * about * view
    return if (next.a in MIN_VIEW_ZOOM..MAX_VIEW_ZOOM) {
        next
    } else {
        view
    }
}
