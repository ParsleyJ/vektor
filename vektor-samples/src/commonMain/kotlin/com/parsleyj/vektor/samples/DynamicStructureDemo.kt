package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.remove
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val STACK_BASE_CSS: String = "#2f7d5b"
private const val STACK_CIRCLE_CSS: String = "#4a90e2"
private const val STACK_CIRCLE_STROKE_CSS: String = "#ffffff"
private const val STACK_BASE_X: Float = 15f
private const val STACK_BASE_Y: Float = 15f
private const val STACK_BASE_SIZE: Float = 40f
private const val STACK_ORIGIN: Float = 80f
private const val STACK_STEP: Float = 34f
private const val STACK_COLUMNS: Int = 3
private const val STACK_CIRCLE_RADIUS: Float = 14f
private const val STACK_CIRCLE_STROKE_WIDTH: Float = 2f
private const val STACK_INITIAL_COUNT: Int = 3
private const val ADD_LABEL: String = "Add circle"
private const val REMOVE_LABEL: String = "Remove last"
private const val FRONT_LABEL: String = "Bring to front"
private const val CIRCLE_LABEL: String = "Circle"
private const val NODE_COUNT_LABEL: String = "Nodes"

/**
 * The dynamic-structure state: the edited document, the id of the stack group that holds
 * the circles, the circles' ids in paint order (last is frontmost), the selected circle and
 * the index the next added circle takes its position from.
 */
internal data class StackState(
    val edited: EditedDocument,
    val stackId: NodeId,
    val order: List<NodeId>,
    val selected: NodeId?,
    val nextIndex: Int,
)

/** The initial stack: a static base rect beside a `<g>` holding [STACK_INITIAL_COUNT] circles. */
internal fun buildStackState(): StackState {
    val circles: List<SvgNode> = List(size = STACK_INITIAL_COUNT) { index -> stackCircle(index = index) }
    val base =
        Build.rect(
            x = STACK_BASE_X,
            y = STACK_BASE_Y,
            width = STACK_BASE_SIZE,
            height = STACK_BASE_SIZE,
            style = Style(fill = Paint.Solid(color = color(css = STACK_BASE_CSS))),
        )
    val stack = Build.g(children = circles.toPersistentList())
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            children = persistentListOf<SvgNode>(base, stack),
        )
    val doc = Build.document(root = root)
    return StackState(
        edited = EditedDocument(previous = doc, current = doc),
        stackId = stack.nodeId,
        order = circles.map { it.nodeId },
        selected = null,
        nextIndex = STACK_INITIAL_COUNT,
    )
}

/** Appends a new circle to the top of the stack. */
internal fun StackState.addCircle(): StackState {
    val circle = stackCircle(index = nextIndex)
    return copy(
        edited = edited.edit { doc -> doc.append(parentId = stackId, child = circle) },
        order = order + circle.nodeId,
        nextIndex = nextIndex + 1,
    )
}

/** Removes the last (frontmost) circle; does nothing when the stack is empty. */
internal fun StackState.removeLast(): StackState {
    if (order.isEmpty()) {
        return this
    }
    val last = order.last()
    val nextSelected: NodeId? =
        if (selected == last) {
            null
        } else {
            selected
        }
    return copy(
        edited = edited.edit { doc -> doc.remove(nodeId = last) },
        order = order.dropLast(n = 1),
        selected = nextSelected,
    )
}

/**
 * Moves the selected circle to the front: removed and appended again as the same node
 * instance, so it keeps its identity while its paint position changes. Does nothing when
 * no circle is selected.
 */
internal fun StackState.bringToFront(): StackState {
    val id = selected ?: return this
    val node = edited.current.findById(id = id) ?: return this
    return copy(
        edited = edited.edit { doc -> doc.remove(nodeId = id).append(parentId = stackId, child = node) },
        order = order.filter { it != id } + id,
    )
}

/** Selects the circle [id]. */
internal fun StackState.select(id: NodeId): StackState = copy(selected = id)

/**
 * **Dynamic structure** demo: add, remove and bring-to-front circles in a group through
 * `append`, `remove` and remove-then-append. The readout counts the nodes that kept their
 * instance across the last edit, so a reused circle or the base rect is visible as shared.
 */
@Composable
internal fun DynamicStructureDemo() {
    var state by remember { mutableStateOf(value = buildStackState()) }
    val doc: SvgDocument = state.edited.current
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc)
        SvgSourceBox(document = doc)
        Row(horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
            Button(onClick = { state = state.addCircle() }) { Text(text = ADD_LABEL) }
            OutlinedButton(onClick = { state = state.removeLast() }) { Text(text = REMOVE_LABEL) }
            OutlinedButton(onClick = { state = state.bringToFront() }) { Text(text = FRONT_LABEL) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
            state.order.forEachIndexed { index, id ->
                SelectableChip(label = "$CIRCLE_LABEL ${index + 1}", selected = state.selected == id) {
                    state = state.select(id = id)
                }
            }
        }
        IdentityReadout(
            shared = doc.sharedNodeCount(previous = state.edited.previous),
            total = doc.nodeList().size,
        )
        Text(text = "$NODE_COUNT_LABEL: ${doc.nodeList().size}", style = MaterialTheme.typography.bodySmall)
    }
}

/** A circle for paint slot [index], laid out on a small grid so overlaps show paint order. */
private fun stackCircle(index: Int): SvgCircle =
    Build.circle(
        cx = STACK_ORIGIN + (index % STACK_COLUMNS) * STACK_STEP,
        cy = STACK_ORIGIN + (index / STACK_COLUMNS) * STACK_STEP,
        r = STACK_CIRCLE_RADIUS,
        style =
            Style(
                fill = Paint.Solid(color = color(css = STACK_CIRCLE_CSS)),
                stroke = Paint.Solid(color = color(css = STACK_CIRCLE_STROKE_CSS)),
                strokeWidth = STACK_CIRCLE_STROKE_WIDTH,
            ),
    )
