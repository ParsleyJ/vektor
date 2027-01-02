package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf

private const val TRANSFORM_HINT: String =
    "Select a shape, then drag a handle: corners scale about the opposite corner (shift keeps the aspect), " +
        "edges stretch one axis, the round handle rotates about the centre, and the body moves the shape. " +
        "Every change is one transform matrix on the shape."
private const val RECT_CSS: String = "#2f7d5b"
private const val ELLIPSE_CSS: String = "#e2844a"
private const val RECT_X: Float = 30f
private const val RECT_Y: Float = 40f
private const val RECT_WIDTH: Float = 70f
private const val RECT_HEIGHT: Float = 50f
private const val ELLIPSE_CX: Float = 150f
private const val ELLIPSE_CY: Float = 120f
private const val ELLIPSE_RX: Float = 30f
private const val ELLIPSE_RY: Float = 20f

/** A shape the handles can edit: its node id and its untransformed box in its own coordinates. */
internal data class HandleShape(
    val nodeId: NodeId,
    val bounds: Rect,
)

/**
 * A drag of a handle or of the body, begun at [startMatrix]. Every move recomputes the matrix from
 * the start, so a drag never accumulates rounding from its own earlier moves.
 */
internal sealed interface HandleGesture {
    public val nodeId: NodeId
    public val pointerId: Long
    public val startMatrix: Affine
}

/** Dragging the body: moves the shape by the pointer offset from [startPointer]. */
internal data class TranslateGesture(
    override val nodeId: NodeId,
    override val pointerId: Long,
    override val startMatrix: Affine,
    val startPointer: Point,
) : HandleGesture

/** Dragging a scale handle of [kind] on a shape whose untransformed box is [bounds]. */
internal data class ResizeGesture(
    override val nodeId: NodeId,
    override val pointerId: Long,
    override val startMatrix: Affine,
    val bounds: Rect,
    val kind: HandleKind,
) : HandleGesture

/** Dragging the rotate handle: turns about [centre] by the angle swept from [startPointer]. */
internal data class RotateGesture(
    override val nodeId: NodeId,
    override val pointerId: Long,
    override val startMatrix: Affine,
    val centre: Point,
    val startPointer: Point,
) : HandleGesture

/**
 * The transform-handles state: the edited document, the editable shapes, the selected shape and the
 * gesture in progress. The handles are not part of the document: the overlay draws them from the
 * selected shape's matrix.
 */
internal data class TransformState(
    val edited: EditedDocument,
    val shapes: List<HandleShape>,
    val selected: NodeId?,
    val gesture: HandleGesture?,
)

/** The initial canvas: a rect and an ellipse, neither selected and both untransformed. */
internal fun buildTransformState(): TransformState {
    val rect =
        Build.rect(
            x = RECT_X,
            y = RECT_Y,
            width = RECT_WIDTH,
            height = RECT_HEIGHT,
            style = Style(fill = Paint.Solid(color = color(css = RECT_CSS))),
        )
    val ellipse =
        Build.ellipse(
            cx = ELLIPSE_CX,
            cy = ELLIPSE_CY,
            rx = ELLIPSE_RX,
            ry = ELLIPSE_RY,
            style = Style(fill = Paint.Solid(color = color(css = ELLIPSE_CSS))),
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            children = persistentListOf<SvgNode>(rect, ellipse),
        )
    val doc = Build.document(root = root)
    val shapes =
        listOf(
            HandleShape(
                nodeId = rect.nodeId,
                bounds = Rect(x = RECT_X, y = RECT_Y, width = RECT_WIDTH, height = RECT_HEIGHT),
            ),
            HandleShape(
                nodeId = ellipse.nodeId,
                bounds =
                    Rect(
                        x = ELLIPSE_CX - ELLIPSE_RX,
                        y = ELLIPSE_CY - ELLIPSE_RY,
                        width = ELLIPSE_RX * 2f,
                        height = ELLIPSE_RY * 2f,
                    ),
            ),
        )
    return TransformState(
        edited = EditedDocument(previous = doc, current = doc),
        shapes = shapes,
        selected = null,
        gesture = null,
    )
}

/**
 * Pure reducer for the transform demo: a press within [view]'s slop of a handle starts a resize or
 * rotate, a press on a shape selects it and starts a body drag, and a press on empty space deselects.
 * A move of the pressed pointer writes the shape's matrix; a release ends the gesture.
 */
internal fun reduceTransform(
    state: TransformState,
    event: SvgPointerEvent,
    view: HandleView,
): TransformState =
    when (event.kind) {
        SvgPointerKind.Down -> pressTransform(state = state, event = event, view = view)
        SvgPointerKind.Move -> moveTransform(state = state, event = event)
        SvgPointerKind.Up, SvgPointerKind.Cancel -> releaseTransform(state = state, event = event)
        SvgPointerKind.Scroll -> state
    }

/** Routes a press: a handle hit starts its gesture, a shape hit selects it and starts a body drag. */
private fun pressTransform(
    state: TransformState,
    event: SvgPointerEvent,
    view: HandleView,
): TransformState {
    val handle =
        pickHandle(
            state = state,
            view = view,
            position = event.position,
            overBody =
                event.hit != null && event.hit == state.selected,
        )
    if (handle != null) {
        return startHandle(state = state, kind = handle, event = event)
    }
    val shape = state.shapes.firstOrNull { it.nodeId == event.hit }
    if (shape == null) {
        return state.select(next = null)
    }
    val selected =
        if (shape.nodeId == state.selected) {
            state
        } else {
            state.select(next = shape.nodeId)
        }
    val matrix = selected.edited.current.get(id = shape.nodeId, attr = Attributes.Transform)
    return selected.copy(
        gesture =
            TranslateGesture(
                nodeId = shape.nodeId,
                pointerId = event.pointerId,
                startMatrix = matrix,
                startPointer = event.position,
            ),
    )
}

/** Begins a resize of the selected shape from [kind], or a rotation when [kind] is the rotate handle. */
private fun startHandle(
    state: TransformState,
    kind: HandleKind,
    event: SvgPointerEvent,
): TransformState {
    val nodeId = state.selected ?: return state
    val bounds = boundsOf(state = state, nodeId = nodeId)
    val matrix = state.edited.current.get(id = nodeId, attr = Attributes.Transform)
    val gesture: HandleGesture =
        if (kind == HandleKind.Rotate) {
            RotateGesture(
                nodeId = nodeId,
                pointerId = event.pointerId,
                startMatrix = matrix,
                centre = matrix.apply(p = edgePoint(bounds = bounds, xSign = 0, ySign = 0)),
                startPointer = event.position,
            )
        } else {
            ResizeGesture(
                nodeId = nodeId,
                pointerId = event.pointerId,
                startMatrix = matrix,
                bounds = bounds,
                kind = kind,
            )
        }
    return state.copy(gesture = gesture)
}

/**
 * Applies the pressed pointer's move: the gesture's matrix function gives the shape's new matrix,
 * which is written to the shape. Other pointers and hover are ignored.
 */
private fun moveTransform(
    state: TransformState,
    event: SvgPointerEvent,
): TransformState {
    val gesture = state.gesture
    if (gesture == null || gesture.pointerId != event.pointerId) {
        return state
    }
    val matrix: Affine =
        when (gesture) {
            is TranslateGesture -> {
                translatedMatrix(
                    start = gesture.startMatrix,
                    startPointer = gesture.startPointer,
                    pointer = event.position,
                )
            }

            is ResizeGesture -> {
                resizedMatrix(
                    start = gesture.startMatrix,
                    bounds = gesture.bounds,
                    kind = gesture.kind,
                    pointer = event.position,
                    keepAspect = event.shift,
                )
            }

            is RotateGesture -> {
                rotatedMatrix(
                    start = gesture.startMatrix,
                    centre = gesture.centre,
                    startPointer = gesture.startPointer,
                    pointer = event.position,
                )
            }
        }
    return state.copy(
        edited =
            state.edited.edit { doc ->
                doc.set(id = gesture.nodeId, attr = Attributes.Transform, value = matrix)
            },
    )
}

/** Ends the gesture of [event]'s pointer; other pointers are ignored. */
private fun releaseTransform(
    state: TransformState,
    event: SvgPointerEvent,
): TransformState {
    val gesture = state.gesture
    if (gesture == null || gesture.pointerId != event.pointerId) {
        return state
    }
    return state.copy(gesture = null)
}

/** Selects [next], or nothing when [next] is not an editable shape; the document is untouched. */
internal fun TransformState.select(next: NodeId?): TransformState =
    copy(selected = shapes.firstOrNull { it.nodeId == next }?.nodeId, gesture = null)

/** The untransformed box of the shape [nodeId]; the shape must be one of [TransformState.shapes]. */
internal fun boundsOf(
    state: TransformState,
    nodeId: NodeId,
): Rect =
    requireNotNull(
        value =
            state.shapes.firstOrNull {
                it.nodeId == nodeId
            },
    ) { "no editable shape with id $nodeId" }.bounds

/**
 * **Transform handles** demo: selecting a shape shows eight resize handles and a rotate handle drawn
 * by a Compose overlay in screen space, outside the document. Each gesture writes one transform matrix
 * to the shape; the matrix maths lives in pure, tested functions.
 */
@Composable
internal fun TransformHandlesDemo() {
    var state by remember { mutableStateOf(value = buildTransformState()) }
    val doc: SvgDocument = state.edited.current
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        HandlesCanvas(
            doc = doc,
            transform = state,
            isDragging = { state.gesture != null },
            onPointerEvent = { event, view -> state = reduceTransform(state = state, event = event, view = view) },
        )
        Text(text = TRANSFORM_HINT, style = MaterialTheme.typography.bodySmall)
        SvgSourceBox(document = doc)
    }
}
