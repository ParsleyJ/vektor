package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attribute
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf

private const val INSPECT_RECT_ID: String = "inspectRect"
private const val INSPECT_CIRCLE_ID: String = "inspectCircle"
private const val INSPECT_RECT_X: Float = 20f
private const val INSPECT_RECT_Y: Float = 30f
private const val INSPECT_RECT_WIDTH: Float = 80f
private const val INSPECT_RECT_HEIGHT: Float = 60f
private const val INSPECT_RECT_RX: Float = 6f
private const val INSPECT_CIRCLE_CX: Float = 150f
private const val INSPECT_CIRCLE_CY: Float = 125f
private const val INSPECT_CIRCLE_R: Float = 35f
private const val INSPECT_RECT_CSS: String = "#2d6cdf"
private const val INSPECT_CIRCLE_CSS: String = "#f3a712"
private const val INSPECT_SHAPE_NAME_RECT: String = "rect"
private const val INSPECT_SHAPE_NAME_CIRCLE: String = "circle"
private const val INSPECT_FIELD_GAP_DP: Int = 8
private const val LABEL_X: String = "x"
private const val LABEL_Y: String = "y"
private const val LABEL_WIDTH: String = "width"
private const val LABEL_HEIGHT: String = "height"
private const val LABEL_RX: String = "rx"
private const val LABEL_CX: String = "cx"
private const val LABEL_CY: String = "cy"
private const val LABEL_R: String = "r"
private const val LABEL_OPACITY: String = "opacity"
private const val INSPECT_COLUMN_GAP_DP: Int = 8

/**
 * One numeric attribute the inspector edits: [read] gets it from a document, [write]
 * returns a new document with it replaced (through `SvgDocument.set`).
 */
internal class InspectorField(
    internal val label: String,
    internal val read: (SvgDocument) -> Float,
    internal val write: (SvgDocument, Float) -> SvgDocument,
)

/** A node the inspector can focus, with the numeric fields it exposes. */
internal class InspectedShape(
    internal val label: String,
    internal val fields: List<InspectorField>,
)

/** The two focusable shapes of the inspector fixture, with their editable fields. */
internal fun inspectedShapes(): List<InspectedShape> =
    listOf(
        InspectedShape(label = INSPECT_SHAPE_NAME_RECT, fields = rectFields()),
        InspectedShape(label = INSPECT_SHAPE_NAME_CIRCLE, fields = circleFields()),
    )

/**
 * The inspector fixture: a rounded rect and a circle under a 200x200 root. Both shapes
 * are ordinary document nodes; the inspector never holds a copy of their attributes.
 */
internal fun buildInspectorDocument(): SvgDocument {
    val rect =
        Build.rect(
            x = INSPECT_RECT_X,
            y = INSPECT_RECT_Y,
            width = INSPECT_RECT_WIDTH,
            height = INSPECT_RECT_HEIGHT,
            rx = INSPECT_RECT_RX,
            style = Style(fill = Paint.Solid(color = color(css = INSPECT_RECT_CSS))),
            id = INSPECT_RECT_ID,
        )
    val circle =
        Build.circle(
            cx = INSPECT_CIRCLE_CX,
            cy = INSPECT_CIRCLE_CY,
            r = INSPECT_CIRCLE_R,
            style = Style(fill = Paint.Solid(color = color(css = INSPECT_CIRCLE_CSS))),
            id = INSPECT_CIRCLE_ID,
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            children = persistentListOf<SvgNode>(rect, circle),
        )
    return Build.document(root = root)
}

/**
 * **Live attribute inspector** demo: pick a shape, then edit its attributes as text. Every
 * parsable number is written with `set` as it is typed, so the render follows the document.
 */
@Composable
internal fun AttributeInspectorDemo() {
    val initial = remember { buildInspectorDocument() }
    var doc by remember { mutableStateOf(value = initial) }
    val shapes = remember { inspectedShapes() }
    var focused by remember { mutableStateOf(value = 0) }
    val shape = shapes[focused]
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp),
            verticalAlignment = Alignment.Top,
        ) {
            ReactiveCanvas(doc = doc, modifier = Modifier.weight(weight = 1f))
            Column(
                modifier = Modifier.weight(weight = 1f),
                verticalArrangement = Arrangement.spacedBy(space = INSPECT_COLUMN_GAP_DP.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(space = INSPECT_FIELD_GAP_DP.dp)) {
                    shapes.forEachIndexed { index, candidate ->
                        SelectableChip(label = candidate.label, selected = index == focused) { focused = index }
                    }
                }
                key(shape.label) {
                    for (field in shape.fields) {
                        InspectorNumberField(field = field, value = field.read(doc)) { typed ->
                            doc = field.write(doc, typed)
                        }
                    }
                }
            }
        }
        SvgSourceBox(document = doc)
    }
}

/** Editable text field for one [InspectorField]; a valid finite number is passed to [onNumber] as it is typed. */
@Composable
private fun InspectorNumberField(
    field: InspectorField,
    value: Float,
    onNumber: (Float) -> Unit,
) {
    var text by remember(key1 = field.label) { mutableStateOf(value = formatTenths(value = value)) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed
            val number = typed.toFloatOrNull()
            if (number != null && number.isFinite()) {
                onNumber(number)
            }
        },
        label = { Text(text = field.label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The editable fields of the inspector's rect. */
private fun rectFields(): List<InspectorField> =
    listOf(
        lensField(label = LABEL_X, id = INSPECT_RECT_ID, attr = SvgRect.X),
        lensField(label = LABEL_Y, id = INSPECT_RECT_ID, attr = SvgRect.Y),
        lensField(label = LABEL_WIDTH, id = INSPECT_RECT_ID, attr = SvgRect.Width),
        lensField(label = LABEL_HEIGHT, id = INSPECT_RECT_ID, attr = SvgRect.Height),
        InspectorField(
            label = LABEL_RX,
            read = { doc -> doc.get(svgId = INSPECT_RECT_ID, attr = SvgRect.Rx) ?: 0f },
            write = { doc, value -> doc.set(svgId = INSPECT_RECT_ID, attr = SvgRect.Rx, value = value) },
        ),
        opacityField(id = INSPECT_RECT_ID),
    )

/** The editable fields of the inspector's circle. */
private fun circleFields(): List<InspectorField> =
    listOf(
        lensField(label = LABEL_CX, id = INSPECT_CIRCLE_ID, attr = SvgCircle.Cx),
        lensField(label = LABEL_CY, id = INSPECT_CIRCLE_ID, attr = SvgCircle.Cy),
        lensField(label = LABEL_R, id = INSPECT_CIRCLE_ID, attr = SvgCircle.R),
        opacityField(id = INSPECT_CIRCLE_ID),
    )

/** A field backed by a typed `Float` lens on the node with SVG id [id]. */
private fun <N : SvgNode> lensField(
    label: String,
    id: String,
    attr: Attribute<N, Float>,
): InspectorField =
    InspectorField(
        label = label,
        read = { doc -> doc.get(svgId = id, attr = attr) },
        write = { doc, value -> doc.set(svgId = id, attr = attr, value = value) },
    )

/** The element `opacity` of the node with SVG id [id], read and written through its style. */
private fun opacityField(id: String): InspectorField =
    InspectorField(
        label = LABEL_OPACITY,
        read = { doc -> doc.get(svgId = id, attr = Attributes.Style).opacity ?: OPAQUE_ALPHA },
        write = {
            doc,
            value,
            ->
            doc.set(
                svgId = id,
                attr = Attributes.Style,
                value = doc.get(svgId = id, attr = Attributes.Style).copy(opacity = value),
            )
        },
    )
