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
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.get
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.set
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
 * The transform-handles state: the edited document, the editable shapes, the selected shape, its
 * handle nodes (in paint order, on top of the shapes) and the gesture in progress.
 */
internal data class TransformState(
    val edited: EditedDocument,
    val shapes: List<HandleShape>,
    val selected: NodeId?,
    val handles: List<HandleNode>,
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
            style = Style(fill = Paint.Solid(color(RECT_CSS))),
        )
    val ellipse =
        Build.ellipse(
            cx = ELLIPSE_CX,
            cy = ELLIPSE_CY,
            rx = ELLIPSE_RX,
            ry = ELLIPSE_RY,
            style = Style(fill = Paint.Solid(color(ELLIPSE_CSS))),
        )
    val root =
        Build.svg(
            viewBox = Rect(0f, 0f, REACTIVE_VIEWBOX_SIZE, REACTIVE_VIEWBOX_SIZE),
            children = persistentListOf<SvgNode>(rect, ellipse),
        )
    val doc = Build.document(root)
    val shapes =
        listOf(
            HandleShape(rect.nodeId, Rect(RECT_X, RECT_Y, RECT_WIDTH, RECT_HEIGHT)),
            HandleShape(
                ellipse.nodeId,
                Rect(
                    ELLIPSE_CX - ELLIPSE_RX,
                    ELLIPSE_CY - ELLIPSE_RY,
                    ELLIPSE_RX * 2f,
                    ELLIPSE_RY * 2f,
                ),
            ),
        )
    return TransformState(
        edited = EditedDocument(previous = doc, current = doc),
        shapes = shapes,
        selected = null,
        handles = emptyList(),
        gesture = null,
    )
}

/**
 * Pure reducer for the transform demo: a press on a handle starts a resize or rotate, a press on a
 * shape selects it and starts a body drag, and a press on empty space deselects. A move of the
 * pressed pointer writes the shape's matrix and places its handles; a release ends the gesture.
 */
internal fun reduceTransform(
    state: TransformState,
    event: SvgPointerEvent,
): TransformState =
    when (event.kind) {
        SvgPointerKind.Down -> pressTransform(state, event)
        SvgPointerKind.Move -> moveTransform(state, event)
        SvgPointerKind.Up, SvgPointerKind.Cancel -> releaseTransform(state, event)
        SvgPointerKind.Scroll -> state
    }

/** Routes a press: a handle hit starts its gesture, a shape hit selects it and starts a body drag. */
private fun pressTransform(
    state: TransformState,
    event: SvgPointerEvent,
): TransformState {
    val handle = state.handles.firstOrNull { it.node.nodeId == event.hit }
    if (handle != null) {
        return startHandle(state, handle.kind, event)
    }
    val shape = state.shapes.firstOrNull { it.nodeId == event.hit }
    if (shape == null) {
        return state.select(null)
    }
    val selected =
        if (shape.nodeId == state.selected) {
            state
        } else {
            state.select(shape.nodeId)
        }
    val matrix = selected.edited.current.get(shape.nodeId, Attributes.Transform)
    return selected.copy(
        gesture = TranslateGesture(shape.nodeId, event.pointerId, matrix, event.position),
    )
}

/** Begins a resize of the selected shape from [kind], or a rotation when [kind] is the rotate handle. */
private fun startHandle(
    state: TransformState,
    kind: HandleKind,
    event: SvgPointerEvent,
): TransformState {
    val nodeId = state.selected ?: return state
    val bounds = boundsOf(state, nodeId)
    val matrix = state.edited.current.get(nodeId, Attributes.Transform)
    val gesture: HandleGesture =
        if (kind == HandleKind.Rotate) {
            RotateGesture(
                nodeId = nodeId,
                pointerId = event.pointerId,
                startMatrix = matrix,
                centre = matrix.apply(edgePoint(bounds, 0, 0)),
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
 * and [placeShape] writes it together with the handles. Other pointers and hover are ignored.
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
                translatedMatrix(gesture.startMatrix, gesture.startPointer, event.position)
            }

            is ResizeGesture -> {
                resizedMatrix(gesture.startMatrix, gesture.bounds, gesture.kind, event.position, event.shift)
            }

            is RotateGesture -> {
                rotatedMatrix(gesture.startMatrix, gesture.centre, gesture.startPointer, event.position)
            }
        }
    return placeShape(state, gesture.nodeId, matrix)
}

/**
 * Writes [matrix] to the shape [nodeId] and moves each of its handles to where the new matrix puts
 * them. Only those ten nodes change; the rest of the document keeps its instances.
 */
private fun placeShape(
    state: TransformState,
    nodeId: NodeId,
    matrix: Affine,
): TransformState {
    val bounds = boundsOf(state, nodeId)
    val edited =
        state.edited.edit { doc ->
            val moved = doc.set(nodeId, Attributes.Transform, matrix)
            state.handles.fold(moved) { acc, handle ->
                acc.set(handle.node.nodeId, Attributes.Transform, handleTransform(matrix, bounds, handle.kind))
            }
        }
    return state.copy(edited = edited)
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

/**
 * Selects [next] (or none): the old handles are removed and, for a shape, a fresh handle set is
 * appended on top of the document at that shape's current matrix.
 */
internal fun TransformState.select(next: NodeId?): TransformState {
    val shape = shapes.firstOrNull { it.nodeId == next }
    val matrix: Affine =
        if (shape == null) {
            Affine.identity()
        } else {
            edited.current.get(shape.nodeId, Attributes.Transform)
        }
    val fresh: List<HandleNode> =
        if (shape == null) {
            emptyList()
        } else {
            selectionHandles(shape.bounds, matrix)
        }
    val rootId = edited.current.root.nodeId
    val updated =
        edited.edit { doc ->
            val cleared = handles.fold(doc) { acc, handle -> acc.remove(handle.node.nodeId) }
            fresh.fold(cleared) { acc, handle -> acc.append(rootId, handle.node) }
        }
    return copy(edited = updated, selected = shape?.nodeId, handles = fresh, gesture = null)
}

/** The untransformed box of the shape [nodeId]; the shape must be one of [TransformState.shapes]. */
private fun boundsOf(
    state: TransformState,
    nodeId: NodeId,
): Rect = requireNotNull(state.shapes.firstOrNull { it.nodeId == nodeId }) { "no editable shape with id $nodeId" }.bounds

/**
 * **Transform handles** demo: selecting a shape shows eight resize handles and a rotate handle as
 * SVG nodes of the same document. Each gesture writes one transform matrix to the shape and moves
 * its handle nodes; the matrix maths lives in pure, tested functions.
 */
@Composable
internal fun TransformHandlesDemo() {
    var state by remember { mutableStateOf(buildTransformState()) }
    val doc: SvgDocument = state.edited.current
    Column(verticalArrangement = Arrangement.spacedBy(REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc, onPointerEvent = { event -> state = reduceTransform(state, event) })
        Text(text = TRANSFORM_HINT, style = MaterialTheme.typography.bodySmall)
        SvgSourceBox(doc)
    }
}
