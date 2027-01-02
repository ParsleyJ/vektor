package com.parsleyj.vektor.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private const val MINI_EDITOR_HINT: String =
    "Press a shape to select it, drag its body or a handle, and release to record one undo step. " +
        "Arm Add rect or Add ellipse, then press empty canvas to place one. Swatches fill the selection."
private const val SWATCH_SIZE_DP: Int = 28
private const val DISABLED_SWATCH_ALPHA: Float = 0.38f
private const val SWATCH_OPAQUE_ALPHA: Float = 1f
private const val SWATCH_RED_CSS: String = "#e74c3c"
private const val SWATCH_GREEN_CSS: String = "#2ecc71"
private const val SWATCH_BLUE_CSS: String = "#3498db"
private const val SWATCH_YELLOW_CSS: String = "#f1c40f"
private const val SWATCH_RED_ARGB: Long = 0xFFE74C3CL
private const val SWATCH_GREEN_ARGB: Long = 0xFF2ECC71L
private const val SWATCH_BLUE_ARGB: Long = 0xFF3498DBL
private const val SWATCH_YELLOW_ARGB: Long = 0xFFF1C40FL
private const val TOOLBAR_LABEL_SELECT: String = "Select"
private const val TOOLBAR_LABEL_ADD_RECT: String = "Add rect"
private const val TOOLBAR_LABEL_ADD_ELLIPSE: String = "Add ellipse"
private const val TOOLBAR_LABEL_DELETE: String = "Delete"
private const val TOOLBAR_LABEL_DUPLICATE: String = "Duplicate"
private const val TOOLBAR_LABEL_UNDO: String = "Undo"
private const val TOOLBAR_LABEL_REDO: String = "Redo"

/** A colour the swatches set as the fill of the selection: its CSS value and the same colour for drawing. */
internal data class EditorSwatch(
    val css: String,
    val argb: Long,
)

/**
 * **Mini editor** demo: the drag and transform handles of the two demos above on one canvas, with an
 * add/delete/duplicate/fill toolbar and undo and redo over document snapshots.
 */
@Composable
internal fun MiniEditorDemo() {
    var state by remember { mutableStateOf(value = initialMiniEditorState()) }
    val doc = state.transform.edited.current
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        EditorToolbar(state = state, onChange = { step -> state = step(state) })
        HandlesCanvas(
            doc = doc,
            transform = state.transform,
            isDragging = { state.transform.gesture != null },
            onPointerEvent = {
                event,
                view,
                ->
                state = reduceMiniEditor(state = state, event = event, view = view)
            },
        )
        Text(text = MINI_EDITOR_HINT, style = MaterialTheme.typography.bodySmall)
        SvgSourceBox(document = doc)
    }
}

/**
 * The editor's toolbar. Every button reports its change as a function of the state, which [onChange]
 * applies. Buttons that do not apply now are disabled: the actions need a selection, undo and redo
 * need a history entry to move to.
 */
@Composable
private fun EditorToolbar(
    state: MiniEditorState,
    onChange: ((MiniEditorState) -> MiniEditorState) -> Unit,
) {
    val hasSelection = state.transform.selected != null
    Row(
        modifier = Modifier.horizontalScroll(state = rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp / 2),
    ) {
        ToolButton(label = TOOLBAR_LABEL_SELECT, selected = state.armed == null) {
            onChange { editor -> armEditorTool(state = editor, kind = null) }
        }
        ToolButton(label = TOOLBAR_LABEL_ADD_RECT, selected = state.armed == EditorShapeKind.Rectangle) {
            onChange { editor -> armEditorTool(state = editor, kind = EditorShapeKind.Rectangle) }
        }
        ToolButton(label = TOOLBAR_LABEL_ADD_ELLIPSE, selected = state.armed == EditorShapeKind.Ellipse) {
            onChange { editor -> armEditorTool(state = editor, kind = EditorShapeKind.Ellipse) }
        }
        ActionButton(label = TOOLBAR_LABEL_DELETE, enabled = hasSelection) { onChange(::deleteSelected) }
        ActionButton(label = TOOLBAR_LABEL_DUPLICATE, enabled = hasSelection) { onChange(::duplicateSelected) }
        ActionButton(label = TOOLBAR_LABEL_UNDO, enabled = state.history.canUndo) { onChange(::undoEditor) }
        ActionButton(label = TOOLBAR_LABEL_REDO, enabled = state.history.canRedo) { onChange(::redoEditor) }
        editorSwatches().forEach { swatch ->
            SwatchButton(swatch = swatch, enabled = hasSelection) {
                onChange { editor -> setSelectedFill(state = editor, css = swatch.css) }
            }
        }
    }
}

/** A tool button: filled while it is the active tool, outlined otherwise. */
@Composable
private fun ToolButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    if (selected) {
        Button(onClick = onClick) { Text(text = label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(text = label) }
    }
}

/** An action button, disabled when [enabled] is false. */
@Composable
private fun ActionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(onClick = onClick, enabled = enabled) { Text(text = label) }
}

/** A round colour swatch; faded and inert while there is no selection to fill. */
@Composable
private fun SwatchButton(
    swatch: EditorSwatch,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val alpha: Float =
        if (enabled) {
            SWATCH_OPAQUE_ALPHA
        } else {
            DISABLED_SWATCH_ALPHA
        }
    Box(
        modifier =
            Modifier
                .size(size = SWATCH_SIZE_DP.dp)
                .clip(shape = CircleShape)
                .background(color = Color(color = swatch.argb).copy(alpha = alpha))
                .clickable(enabled = enabled, onClick = onClick),
    )
}

/** The fills the swatches offer. */
internal fun editorSwatches(): List<EditorSwatch> =
    listOf(
        EditorSwatch(css = SWATCH_RED_CSS, argb = SWATCH_RED_ARGB),
        EditorSwatch(css = SWATCH_GREEN_CSS, argb = SWATCH_GREEN_ARGB),
        EditorSwatch(css = SWATCH_BLUE_CSS, argb = SWATCH_BLUE_ARGB),
        EditorSwatch(css = SWATCH_YELLOW_CSS, argb = SWATCH_YELLOW_ARGB),
    )
