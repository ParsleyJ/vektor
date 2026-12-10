package com.parsleyj.vektor.samples

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.documentToCanvas
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.get
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** Touch radius around a handle centre, in dp: the handle is drawn smaller than the area that grabs it. */
internal const val HANDLE_SLOP_DP: Float = 24f

/** Half the side of a drawn square handle (and the rotate handle's radius), in dp, at every zoom. */
internal const val HANDLE_HALF_SIZE_DP: Float = 4f
private const val HANDLE_STROKE_DP: Float = 1.5f
private const val HANDLE_STROKE_ARGB: Long = 0xFF4A90E2

/**
 * Where the handles sit on screen: [toScreen] maps document space to canvas pixels and [slopPx] is the
 * touch radius around a handle centre, in pixels, so a handle is as easy to grab at any zoom.
 */
internal data class HandleView(
    val toScreen: Affine,
    val slopPx: Float,
)

/** A handle as the overlay draws and picks it: its kind and its centre in canvas pixels. */
internal data class ScreenHandle(
    val kind: HandleKind,
    val centre: Point,
)

/** Below this |determinant| the screen mapping is singular (a zero-sized canvas), so nothing is picked. */
private const val MIN_SCREEN_DETERMINANT: Float = 1e-7f

/**
 * Over the selected shape's body a handle grabs only within this fraction of the box's shorter screen
 * side, so on a shape shrunk below the slop the body stays grabbable. A zero-extent box (a collapsed
 * axis) gets slop 0 over its body: its handles are then grabbed only from outside the shape.
 */
private const val BODY_SLOP_FRACTION: Float = 0.25f

/** A view with document space as screen space, for callers without a canvas (tests). */
internal val DOCUMENT_HANDLE_VIEW: HandleView = HandleView(Affine.identity(), HANDLE_SLOP_DP)

/** The selected shape's handles in canvas pixels under [toScreen], or none without a selection. */
internal fun screenHandles(
    state: TransformState,
    toScreen: Affine,
): List<ScreenHandle> {
    val nodeId = state.selected ?: return emptyList()
    val bounds = boundsOf(state, nodeId)
    val placement = toScreen * state.edited.current.get(nodeId, Attributes.Transform)
    return HandleKind.entries.map { kind -> ScreenHandle(kind, placement.apply(handleLocalPoint(bounds, kind))) }
}

/**
 * The handle nearest to [position] (document space) within [view]'s slop, measured in canvas pixels.
 * When [overBody] (the press hit the selected shape) the slop is capped to a quarter of the box's shorter
 * screen side, so a tiny shape's body is not swallowed by its handles. A singular [HandleView.toScreen]
 * (zero-sized canvas, first composition) picks nothing.
 */
internal fun pickHandle(
    state: TransformState,
    view: HandleView,
    position: Point,
    overBody: Boolean,
): HandleKind? {
    val toScreen = view.toScreen
    val determinant = toScreen.a * toScreen.d - toScreen.b * toScreen.c
    if (!determinant.isFinite() || abs(determinant) < MIN_SCREEN_DETERMINANT) {
        return null
    }
    val pointer = toScreen.apply(position)
    val handles = screenHandles(state, toScreen)
    val nearest = handles.minByOrNull { handle -> handleDistance(handle.centre, pointer) } ?: return null
    val slop =
        if (overBody) {
            min(view.slopPx, shorterSide(handles) * BODY_SLOP_FRACTION)
        } else {
            view.slopPx
        }
    if (handleDistance(nearest.centre, pointer) > slop) {
        return null
    }
    return nearest.kind
}

/** The shorter side of the selection box drawn through [handles], in canvas pixels. */
private fun shorterSide(handles: List<ScreenHandle>): Float {
    val corners = handles.associate { handle -> handle.kind to handle.centre }
    val northWest = corners.getValue(HandleKind.NorthWest)
    return min(
        handleDistance(northWest, corners.getValue(HandleKind.NorthEast)),
        handleDistance(northWest, corners.getValue(HandleKind.SouthWest)),
    )
}

private fun handleDistance(
    a: Point,
    b: Point,
): Float = hypot(a.x - b.x, a.y - b.y)

/**
 * The reactive canvas with the selection box and handles of [transform] drawn on top in screen space.
 * Each pointer event reaches [onPointerEvent] with the [HandleView] of the current canvas size, so the
 * reducer picks handles with a slop in pixels.
 *
 * A handle pressed over empty space reports no hit, so Vektor does not consume its moves (ADR-0033) and an
 * enclosing scrollable would steal the drag. While [isDragging] (read live at each event) the canvas box
 * consumes every pressed pointer change after Vektor has seen it.
 */
@Composable
internal fun HandlesCanvas(
    doc: SvgDocument,
    transform: TransformState,
    isDragging: () -> Boolean,
    onPointerEvent: (SvgPointerEvent, HandleView) -> Unit,
) {
    var canvasSize by remember { mutableStateOf(Size.Zero) }
    val slopPx = with(LocalDensity.current) { HANDLE_SLOP_DP.dp.toPx() }
    val toScreen = documentToCanvas(doc.root.viewBox, canvasSize, layoutDirection = LocalLayoutDirection.current)
    val view = HandleView(toScreen, slopPx)
    val dragging = rememberUpdatedState(isDragging)
    ReactiveCanvas(
        doc = doc,
        modifier = Modifier.fillMaxWidth().pointerInput(Unit) { consumeWhileDragging(dragging) },
        onPointerEvent = { event -> onPointerEvent(event, view) },
        overlay = {
            Canvas(modifier = Modifier.matchParentSize().onSizeChanged { size -> canvasSize = size.toSize() }) {
                drawHandles(screenHandles(transform, view.toScreen))
            }
        },
    )
}

/** Consumes the pressed changes of each event while a gesture is in progress; never ends on its own. */
private suspend fun PointerInputScope.consumeWhileDragging(dragging: State<() -> Boolean>) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (dragging.value()) {
                consumePressed(event.changes)
            }
        }
    }
}

/** Consumes each pressed change in [changes]. */
private fun consumePressed(changes: List<PointerInputChange>) {
    for (change in changes) {
        if (change.pressed) {
            change.consume()
        }
    }
}

/** Draws the selection outline through the corner handles, then each handle at a fixed screen size. */
private fun DrawScope.drawHandles(handles: List<ScreenHandle>) {
    if (handles.isEmpty()) {
        return
    }
    val stroke = Color(HANDLE_STROKE_ARGB)
    val corners = handles.filter { it.kind.xSign != 0 && it.kind.ySign != 0 }.map { Offset(it.centre.x, it.centre.y) }
    drawPoints(corners + corners.first(), PointMode.Polygon, stroke, strokeWidth = HANDLE_STROKE_DP.dp.toPx())
    val half = HANDLE_HALF_SIZE_DP.dp.toPx()
    for (handle in handles) {
        val centre = Offset(handle.centre.x, handle.centre.y)
        if (handle.kind == HandleKind.Rotate) {
            drawCircle(Color.White, half, centre)
            drawCircle(stroke, half, centre, style = Stroke(HANDLE_STROKE_DP.dp.toPx()))
        } else {
            val topLeft = Offset(centre.x - half, centre.y - half)
            drawRect(Color.White, topLeft, Size(half * 2f, half * 2f))
            drawRect(stroke, topLeft, Size(half * 2f, half * 2f), style = Stroke(HANDLE_STROKE_DP.dp.toPx()))
        }
    }
}
