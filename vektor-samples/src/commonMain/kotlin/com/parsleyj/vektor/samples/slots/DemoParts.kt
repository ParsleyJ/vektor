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
import com.parsleyj.vektor.document.geometry.Affine

private const val DEMO_GAP_DP: Int = 8
private const val MIN_VIEW_ZOOM: Float = 1f
private const val MAX_VIEW_ZOOM: Float = 8f

/** One demo screen: a one-line [caption] saying what to try and what should happen, then [content]. */
@Composable
internal fun DemoColumn(
    caption: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(space = DEMO_GAP_DP.dp)) {
        Text(text = caption, style = MaterialTheme.typography.bodyMedium)
        content()
    }
}

/** The canvas frame for the board: full width, 2:1, and clipped to its bounds (`Vektor` does not clip itself). */
internal fun Modifier.boardFrame(): Modifier = fillMaxWidth().aspectRatio(ratio = BOARD_ASPECT_RATIO).clipToBounds()

/** A labelled on/off switch. */
@Composable
internal fun LabeledSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(space = DEMO_GAP_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(checked = checked, onCheckedChange = onCheckedChange)
        Text(text = label)
    }
}

/** A row of single-choice chips: [options] by label, [selected] highlighted, [onSelect] with the chosen index. */
@Composable
internal fun ChoiceRow(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(space = DEMO_GAP_DP.dp)) {
        options.forEachIndexed { index, label ->
            FilterChip(selected = index == selected, onClick = { onSelect(index) }, label = { Text(text = label) })
        }
    }
}

/**
 * Declares one element slot per board tile. [geometryOf] gives a tile's geometry (null keeps the
 * element's own box); it is read in layout and draw only. [content] fills each slot.
 */
@Composable
internal fun VektorSlotScope.TileSlots(
    clippingOf: (BoardTile) -> SlotClipping = { SlotClipping.Template },
    geometryOf: (BoardTile) -> SlotGeometry? = { null },
    content: @Composable (BoardTile) -> Unit,
) {
    for (tile in BOARD_TILES) {
        key(tile.id) {
            Slot(
                key = tile.id,
                placement = SlotPlacement.Element(id = tile.id),
                geometry = { geometryOf(tile) },
                clipping = clippingOf(tile),
            ) {
                content(tile)
            }
        }
    }
}

/** One-finger pan and two-finger pinch that drive [VektorViewState.viewTransform] about the touch centroid. */
internal fun Modifier.panZoomGestures(viewState: VektorViewState): Modifier =
    pointerInput(key1 = viewState) {
        detectTransformGestures { centroid, pan, zoom, _ ->
            viewState.viewTransform =
                pannedAndZoomed(view = viewState.viewTransform, centroid = centroid, pan = pan, zoom = zoom)
        }
    }

/** [view] zoomed by [zoom] about [centroid] then moved by [pan]; [view] itself when the zoom leaves its limits. */
internal fun pannedAndZoomed(
    view: Affine,
    centroid: Offset,
    pan: Offset,
    zoom: Float,
): Affine {
    val about =
        Affine.translate(tx = centroid.x, ty = centroid.y) * Affine.scale(sx = zoom, sy = zoom) *
            Affine.translate(tx = -centroid.x, ty = -centroid.y)
    val next = Affine.translate(tx = pan.x, ty = pan.y) * about * view
    return if (next.a in MIN_VIEW_ZOOM..MAX_VIEW_ZOOM) {
        next
    } else {
        view
    }
}
