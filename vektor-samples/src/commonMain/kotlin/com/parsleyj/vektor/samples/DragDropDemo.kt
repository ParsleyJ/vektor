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
import com.parsleyj.vektor.bringToFront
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
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val DRAG_HINT: String =
    "Press a shape to select it and bring it to the front, then drag it. Press empty space to deselect."
private const val DRAG_SELECTED_STROKE_CSS: String = "#ff7f0e"
private const val DRAG_SELECTED_STROKE_WIDTH: Float = 4f

private const val RECT_CSS: String = "#2f7d5b"
private const val CIRCLE_CSS: String = "#4a90e2"
private const val ELLIPSE_CSS: String = "#e2844a"
private const val TRIANGLE_CSS: String = "#9b59b6"
private const val BLOCK_CSS: String = "#c0392b"

private const val RECT_X: Float = 20f
private const val RECT_Y: Float = 25f
private const val RECT_WIDTH: Float = 50f
private const val RECT_HEIGHT: Float = 35f
private const val CIRCLE_CX: Float = 150f
private const val CIRCLE_CY: Float = 50f
private const val CIRCLE_R: Float = 22f
private const val ELLIPSE_CX: Float = 60f
private const val ELLIPSE_CY: Float = 150f
private const val ELLIPSE_RX: Float = 28f
private const val ELLIPSE_RY: Float = 16f
private const val TRIANGLE_LEFT_X: Float = 110f
private const val TRIANGLE_RIGHT_X: Float = 155f
private const val TRIANGLE_TOP_Y: Float = 100f
private const val TRIANGLE_TIP_X: Float = 132f
private const val TRIANGLE_TIP_Y: Float = 140f
private const val BLOCK_X: Float = 150f
private const val BLOCK_Y: Float = 160f
private const val BLOCK_SIZE: Float = 35f

/**
 * A draggable shape: its node id and the style it has while unselected. The selected outline is
 * derived from [baseStyle], so deselecting restores it exactly.
 */
internal data class DragShape(
    val nodeId: NodeId,
    val baseStyle: Style,
)

/**
 * The drag in progress: the shape and pointer being dragged, where the pointer went down in
 * document space, and the shape's translation at that moment ([origin]).
 */
internal data class DragGesture(
    val nodeId: NodeId,
    val pointerId: Long,
    val start: Point,
    val origin: Point,
)

/**
 * The drag-and-drop state: the edited document, the draggable shapes, the selected shape and
 * the gesture in progress, if any.
 */
internal data class DragState(
    val edited: EditedDocument,
    val shapes: List<DragShape>,
    val selected: NodeId?,
    val gesture: DragGesture?,
)

/** The initial canvas: five shapes of different kinds, none selected and none translated. */
internal fun buildDragState(): DragState {
    val rectStyle = Style(fill = Paint.Solid(color(RECT_CSS)))
    val circleStyle = Style(fill = Paint.Solid(color(CIRCLE_CSS)))
    val ellipseStyle = Style(fill = Paint.Solid(color(ELLIPSE_CSS)))
    val triangleStyle = Style(fill = Paint.Solid(color(TRIANGLE_CSS)))
    val blockStyle = Style(fill = Paint.Solid(color(BLOCK_CSS)))
    val rect =
        Build.rect(x = RECT_X, y = RECT_Y, width = RECT_WIDTH, height = RECT_HEIGHT, style = rectStyle)
    val circle = Build.circle(cx = CIRCLE_CX, cy = CIRCLE_CY, r = CIRCLE_R, style = circleStyle)
    val ellipse = Build.ellipse(cx = ELLIPSE_CX, cy = ELLIPSE_CY, rx = ELLIPSE_RX, ry = ELLIPSE_RY, style = ellipseStyle)
    val triangle =
        Build.polygon(
            points =
                persistentListOf(
                    Point(TRIANGLE_LEFT_X, TRIANGLE_TOP_Y),
                    Point(TRIANGLE_RIGHT_X, TRIANGLE_TOP_Y),
                    Point(TRIANGLE_TIP_X, TRIANGLE_TIP_Y),
                ),
            style = triangleStyle,
        )
    val block = Build.rect(x = BLOCK_X, y = BLOCK_Y, width = BLOCK_SIZE, height = BLOCK_SIZE, style = blockStyle)
    val nodes: List<SvgNode> = listOf(rect, circle, ellipse, triangle, block)
    val root =
        Build.svg(
            viewBox = Rect(0f, 0f, REACTIVE_VIEWBOX_SIZE, REACTIVE_VIEWBOX_SIZE),
            children = nodes.toPersistentList(),
        )
    val doc = Build.document(root)
    val shapes =
        listOf(
            DragShape(rect.nodeId, rectStyle),
            DragShape(circle.nodeId, circleStyle),
            DragShape(ellipse.nodeId, ellipseStyle),
            DragShape(triangle.nodeId, triangleStyle),
            DragShape(block.nodeId, blockStyle),
        )
    return DragState(edited = EditedDocument(previous = doc, current = doc), shapes = shapes, selected = null, gesture = null)
}

/**
 * Pure reducer for the drag demo: a press selects the shape under the pointer (or deselects on
 * empty space) and starts a drag, a move of the pressed pointer writes the shape's translate, and
 * a release ends the drag. Hover moves, wheel scrolls and other pointers change nothing.
 */
internal fun reduceDrag(
    state: DragState,
    event: SvgPointerEvent,
): DragState =
    when (event.kind) {
        SvgPointerKind.Down -> pressDrag(state, event)
        SvgPointerKind.Move -> moveDrag(state, event)
        SvgPointerKind.Up, SvgPointerKind.Cancel -> releaseDrag(state, event)
        SvgPointerKind.Scroll -> state
    }

/** Selects the shape under the press and starts dragging it from its current translate. */
private fun pressDrag(
    state: DragState,
    event: SvgPointerEvent,
): DragState {
    val shape = state.shapes.firstOrNull { it.nodeId == event.hit }
    if (shape == null) {
        return state.select(null)
    }
    val selected = state.select(shape.nodeId)
    val transform = selected.edited.current.get(shape.nodeId, Attributes.Transform)
    return selected.copy(
        gesture = DragGesture(shape.nodeId, event.pointerId, event.position, Point(transform.e, transform.f)),
    )
}

/**
 * Writes the dragged shape's translate: the origin plus the pointer's offset since the press. The
 * transform is replaced, never composed, so repeated moves do not accumulate.
 */
private fun moveDrag(
    state: DragState,
    event: SvgPointerEvent,
): DragState {
    val gesture = state.gesture
    if (gesture == null || gesture.pointerId != event.pointerId) {
        return state
    }
    val translate =
        Affine.translate(
            gesture.origin.x + event.position.x - gesture.start.x,
            gesture.origin.y + event.position.y - gesture.start.y,
        )
    return state.copy(
        edited = state.edited.edit { doc -> doc.set(gesture.nodeId, Attributes.Transform, translate) },
    )
}

/** Ends the drag of [event]'s pointer; other pointers are ignored. */
private fun releaseDrag(
    state: DragState,
    event: SvgPointerEvent,
): DragState {
    val gesture = state.gesture
    if (gesture == null || gesture.pointerId != event.pointerId) {
        return state
    }
    return state.copy(gesture = null)
}

/**
 * Selects [next] (or none): the previous shape loses its outline, [next] gets one and is raised
 * to the front with `bringToFront`, which keeps its node instance.
 */
private fun DragState.select(next: NodeId?): DragState =
    copy(
        edited = edited.edit { doc -> applySelection(doc, shapes, selected, next) },
        selected = next,
    )

/** Unoutlines [previous], then outlines and raises [next] when there is one. */
private fun applySelection(
    doc: SvgDocument,
    shapes: List<DragShape>,
    previous: NodeId?,
    next: NodeId?,
): SvgDocument {
    val cleared: SvgDocument =
        if (previous == null) {
            doc
        } else {
            restyle(doc, shapes, previous, selected = false)
        }
    if (next == null) {
        return cleared
    }
    return restyle(cleared.bringToFront(next), shapes, next, selected = true)
}

/** Gives the shape [id] its selected outline or its base style. */
private fun restyle(
    doc: SvgDocument,
    shapes: List<DragShape>,
    id: NodeId,
    selected: Boolean,
): SvgDocument {
    val shape = requireNotNull(shapes.firstOrNull { it.nodeId == id }) { "no draggable shape with id $id" }
    val style =
        if (selected) {
            shape.baseStyle.copy(
                stroke = Paint.Solid(color(DRAG_SELECTED_STROKE_CSS)),
                strokeWidth = DRAG_SELECTED_STROKE_WIDTH,
            )
        } else {
            shape.baseStyle
        }
    return doc.set(id, Attributes.Style, style)
}

/**
 * **Drag and drop** demo: shapes on a canvas are hit by pointer down, selected and raised with
 * `bringToFront`, and dragged by writing one translate per move through `set`. Only the dragged
 * node and the root are rebuilt per move; the other shapes keep their instances.
 */
@Composable
internal fun DragDropDemo() {
    var state by remember { mutableStateOf(buildDragState()) }
    val doc: SvgDocument = state.edited.current
    Column(verticalArrangement = Arrangement.spacedBy(REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc, onPointerEvent = { event -> state = reduceDrag(state, event) })
        Text(text = DRAG_HINT, style = MaterialTheme.typography.bodySmall)
        SvgSourceBox(doc)
    }
}
