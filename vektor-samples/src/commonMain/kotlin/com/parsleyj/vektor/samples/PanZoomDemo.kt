package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.set

private const val PAN_ZOOM_HINT: String =
    "Drag to pan, scroll the wheel to zoom about the pointer, or pinch two pointers to zoom about " +
        "their midpoint. Reset returns to the whole document."
private const val PAN_ZOOM_RESET_LABEL: String = "Reset"
private const val PAN_ZOOM_READOUT_PREFIX: String = "Zoom"
private const val PAN_ZOOM_READOUT_SUFFIX: String = "x"

/**
 * The pan-and-zoom demo's state: the edited document (whose root viewBox mirrors [pan]) and the
 * viewer state that drives it.
 */
internal data class PanZoomDemoState(
    val edited: EditedDocument,
    val pan: PanZoomState,
)

/** The viewer at its start: the scene with the whole square viewBox and no pointers pressed. */
internal fun initialPanZoomDemoState(): PanZoomDemoState {
    val doc = buildPanZoomDocument()
    return PanZoomDemoState(edited = EditedDocument(previous = doc, current = doc), pan = initialPanZoomState())
}

/**
 * The viewBox the last composition drew, in which the library reports every pointer position. It is a
 * plain holder rather than state, so writing it never triggers a recomposition; [PanZoomDemo] assigns
 * it after each composition.
 */
internal class PanZoomFrame {
    internal var view: Rect = fullViewBox()
}

/**
 * Pure reducer for the viewer: a press tracks its pointer, a move of a tracked pointer pans (one
 * pointer) or pinches (two), a release forgets the pointer, and a wheel scroll zooms about the
 * pointer. Each event position is in [frameView], the viewBox of the last composition, which can be
 * behind [state] when several events arrive before the next recomposition, so it is first mapped into
 * the current viewBox. The viewBox it produces is written into the document by [reducePanZoomDemo].
 */
internal fun reducePanZoom(
    state: PanZoomState,
    frameView: Rect,
    event: SvgPointerEvent,
): PanZoomState {
    val local = event.copy(position = remapPoint(event.position, frameView, state.viewBox))
    return when (local.kind) {
        SvgPointerKind.Down -> pressPointer(state, local)
        SvgPointerKind.Move -> movePointer(state, local)
        SvgPointerKind.Up, SvgPointerKind.Cancel -> state.copy(pointers = state.pointers - local.pointerId)
        SvgPointerKind.Scroll -> wheelZoom(state, local)
    }
}

/** Starts tracking a pointer, unless the viewer already tracks [PAN_ZOOM_MAX_POINTERS] others. */
private fun pressPointer(
    state: PanZoomState,
    event: SvgPointerEvent,
): PanZoomState {
    if (event.pointerId in state.pointers || state.pointers.size >= PAN_ZOOM_MAX_POINTERS) {
        return state
    }
    return state.copy(pointers = state.pointers + (event.pointerId to event.position))
}

/**
 * Pans by the moved pointer's offset when it is alone, or pinches with the other tracked pointer.
 * The moved pointer is then stored at its new position in the new viewBox frame.
 */
private fun movePointer(
    state: PanZoomState,
    event: SvgPointerEvent,
): PanZoomState {
    val previous = state.pointers[event.pointerId] ?: return state
    val others = state.pointers - event.pointerId
    val moved: PanZoomState =
        if (others.isEmpty()) {
            state.moveView(panView(state.viewBox, Point(event.position.x - previous.x, event.position.y - previous.y)))
        } else {
            val other = others.values.first()
            pinch(state, previous, other, event.position, other)
        }
    val storedAt = remapPoint(event.position, state.viewBox, moved.viewBox)
    return moved.copy(pointers = moved.pointers + (event.pointerId to storedAt))
}

/** Zooms about the pointer by a factor that grows with the wheel's scroll, clamped per event. */
private fun wheelZoom(
    state: PanZoomState,
    event: SvgPointerEvent,
): PanZoomState {
    val factor = (1f - event.scrollDelta.y * WHEEL_ZOOM_PER_UNIT).coerceIn(WHEEL_FACTOR_MIN, WHEEL_FACTOR_MAX)
    return state.zoomAround(event.position, factor)
}

/**
 * Applies a viewer event to the demo: the viewer reduces it, read under [frameView], and when the
 * viewBox changed the root is rewritten with `set`, which leaves every scene node the same instance.
 */
internal fun reducePanZoomDemo(
    state: PanZoomDemoState,
    frameView: Rect,
    event: SvgPointerEvent,
): PanZoomDemoState = adoptPanZoom(state, reducePanZoom(state.pan, frameView, event))

/** Puts the viewer back to the whole document, dropping any pointers still tracked. */
internal fun resetPanZoomDemo(state: PanZoomDemoState): PanZoomDemoState = adoptPanZoom(state, initialPanZoomState())

/** Makes [pan] the viewer state, writing its viewBox into the root when that changed. */
private fun adoptPanZoom(
    state: PanZoomDemoState,
    pan: PanZoomState,
): PanZoomDemoState {
    if (pan.viewBox == state.pan.viewBox) {
        return state.copy(pan = pan)
    }
    val edited =
        state.edited.edit { doc ->
            doc.set(doc.root.nodeId, SvgSvg.ViewBox, pan.viewBox)
        }
    return PanZoomDemoState(edited = edited, pan = pan)
}

/**
 * **Pan and zoom viewer** demo: drag pans, the wheel zooms about the pointer, and two pointers pinch
 * about their midpoint. Each change rewrites only the root viewBox, so every scene node keeps its
 * instance while the view moves.
 */
@Composable
internal fun PanZoomDemo() {
    var state by remember { mutableStateOf(initialPanZoomDemoState()) }
    val frame = remember { PanZoomFrame() }
    val doc: SvgDocument = state.edited.current
    val composed: Rect = state.pan.viewBox
    SideEffect { frame.view = composed }
    Column(verticalArrangement = Arrangement.spacedBy(REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc, onPointerEvent = { event -> state = reducePanZoomDemo(state, frame.view, event) })
        Row(
            horizontalArrangement = Arrangement.spacedBy(REACTIVE_CONTROL_GAP_DP.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$PAN_ZOOM_READOUT_PREFIX: ${formatTenths(zoomOf(state.pan.viewBox))}$PAN_ZOOM_READOUT_SUFFIX",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = { state = resetPanZoomDemo(state) }) {
                Text(text = PAN_ZOOM_RESET_LABEL)
            }
        }
        Text(text = PAN_ZOOM_HINT, style = MaterialTheme.typography.bodySmall)
        SvgSourceBox(doc)
    }
}
