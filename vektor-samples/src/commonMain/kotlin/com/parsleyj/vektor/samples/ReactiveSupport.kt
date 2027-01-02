package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import kotlin.math.roundToInt

internal const val REACTIVE_CANVAS_HEIGHT_DP: Int = 240
internal const val REACTIVE_CONTROL_GAP_DP: Int = 12
internal const val REACTIVE_VIEWBOX_SIZE: Float = 200f
private const val REACTIVE_BORDER_WIDTH_DP: Int = 1
private const val CHIP_CORNER_RADIUS_DP: Int = 8
private const val CHIP_PADDING_DP: Int = 8
private const val TENTHS_PER_UNIT: Int = 10
private const val NODE_IDENTITY_LABEL: String = "Nodes kept identity"

/**
 * The document before an edit ([previous]) and after it ([current]). Keeping both lets a
 * readout compare node instances across the last edit without any extra bookkeeping.
 *
 * @property previous the document the last edit started from.
 * @property current the document the render currently shows.
 */
internal class EditedDocument(
    internal val previous: SvgDocument,
    internal val current: SvgDocument,
)

/** Applies [transform] to [EditedDocument.current], making the result the new current document. */
internal fun EditedDocument.edit(transform: (SvgDocument) -> SvgDocument): EditedDocument =
    EditedDocument(previous = current, current = transform(current))

/** Every node of this document in document order (root first). */
internal fun SvgDocument.nodeList(): List<SvgNode> {
    val nodes = mutableListOf<SvgNode>()
    walk { node -> nodes.add(element = node) }
    return nodes
}

/**
 * How many nodes of this document are the very same instances as the node with the same
 * [NodeId] in [previous]. Rebuilt ancestors of an edit are new instances and do not count;
 * untouched subtrees do, which is the structural-sharing invariant the demos prove.
 */
internal fun SvgDocument.sharedNodeCount(previous: SvgDocument): Int {
    val previousById: Map<NodeId, SvgNode> = previous.nodeList().associateBy { it.nodeId }
    return nodeList().count { node -> previousById[node.nodeId] === node }
}

/**
 * The shared canvas frame of the reactive demos, drawing [doc] at a fixed height. [onPointerEvent]
 * receives the pointer input over the document when given (the editable demos use it). [overlay] is
 * drawn on top of the document in the same box; it should not take pointer input, so events reach [doc].
 */
@Composable
internal fun ReactiveCanvas(
    doc: SvgDocument,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onPointerEvent: ((SvgPointerEvent) -> Unit)? = null,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier =
            modifier
                .height(height = REACTIVE_CANVAS_HEIGHT_DP.dp)
                .border(width = REACTIVE_BORDER_WIDTH_DP.dp, color = MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(document = doc, modifier = Modifier.fillMaxSize(), onPointerEvent = onPointerEvent)
        overlay()
    }
}

/** Readout of how many of the [total] nodes kept their instance across the last edit. */
@Composable
internal fun IdentityReadout(
    shared: Int,
    total: Int,
) {
    Text(
        text = "$NODE_IDENTITY_LABEL: $shared / $total",
        style = MaterialTheme.typography.bodySmall,
    )
}

/** A selectable label chip: filled when [selected], tonal otherwise. Touch and mouse both reach [onSelect]. */
@Composable
internal fun SelectableChip(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val background =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        }
    val foreground =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        color = background,
        shape = RoundedCornerShape(size = CHIP_CORNER_RADIUS_DP.dp),
        modifier = Modifier.clickable(onClick = onSelect),
    ) {
        Text(
            text = label,
            color = foreground,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = CHIP_PADDING_DP.dp, vertical = CHIP_PADDING_DP.dp),
        )
    }
}

/** A labelled slider whose current value is shown to one decimal place. */
@Composable
internal fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValue: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp / 2)) {
        Text(text = "$label: ${formatTenths(value = value)}", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value,
            onValueChange = onValue,
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Formats [value] with one decimal place, e.g. `2.5`, using common-only arithmetic. */
internal fun formatTenths(value: Float): String {
    val tenths = (value * TENTHS_PER_UNIT).roundToInt()
    return "${tenths / TENTHS_PER_UNIT}.${tenths % TENTHS_PER_UNIT}"
}
