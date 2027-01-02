package com.parsleyj.vektor.samples

import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.get

/** The two kinds of shape the mini editor draws; a duplicate is rebuilt as the same kind. */
internal enum class EditorShapeKind {
    Rectangle,
    Ellipse,
}

/**
 * One undo point: the document, the shapes it holds and their kinds. The selection is not part of it;
 * undo restores it separately.
 */
internal data class EditorSnapshot(
    val content: SvgDocument,
    val shapes: List<HandleShape>,
    val kinds: Map<NodeId, EditorShapeKind>,
)

/** Position of the rectangle in the transform demo's initial shape list. */
private const val RECTANGLE_INDEX: Int = 0

/** Position of the ellipse in the transform demo's initial shape list. */
private const val ELLIPSE_INDEX: Int = 1

/**
 * The mini editor's state: the selection-and-handles state from the transform demo, the kind of
 * each shape, the shape kind an add tool is armed with (null for the select tool) and the history.
 */
internal data class MiniEditorState(
    val transform: TransformState,
    val kinds: Map<NodeId, EditorShapeKind>,
    val armed: EditorShapeKind?,
    val history: EditorHistory<EditorSnapshot>,
)

/**
 * The editor at its start: the transform demo's rectangle and ellipse, the select tool armed, and a
 * history whose only entry is that document.
 */
internal fun initialMiniEditorState(): MiniEditorState {
    val transform = buildTransformState()
    val kinds =
        mapOf(
            transform.shapes[RECTANGLE_INDEX].nodeId to EditorShapeKind.Rectangle,
            transform.shapes[ELLIPSE_INDEX].nodeId to EditorShapeKind.Ellipse,
        )
    val snapshot = EditorSnapshot(content = transform.edited.current, shapes = transform.shapes, kinds = kinds)
    return MiniEditorState(transform = transform, kinds = kinds, armed = null, history = historyOf(initial = snapshot))
}

/**
 * Pure reducer for the mini editor. A press on empty canvas while an add tool is armed places that
 * shape there; everything else goes to [reduceTransform], which selects and drags. A gesture that
 * changed the selected shape's matrix is one history entry, recorded on its release.
 */
internal fun reduceMiniEditor(
    state: MiniEditorState,
    event: SvgPointerEvent,
    view: HandleView,
): MiniEditorState {
    val armed = state.armed
    if (event.kind == SvgPointerKind.Down && armed != null && event.hit == null) {
        return addShapeAt(state = state, kind = armed, centre = event.position)
    }
    val gesture = state.transform.gesture
    val next = state.copy(transform = reduceTransform(state = state.transform, event = event, view = view))
    if (gesture == null || next.transform.gesture != null) {
        return next
    }
    val changed =
        next.transform.edited.current
            .get(id = gesture.nodeId, attr = Attributes.Transform) != gesture.startMatrix
    return if (changed) {
        commitState(state = next)
    } else {
        next
    }
}

/** Arms [kind] for the next press on empty canvas, or disarms every add tool when [kind] is null. */
internal fun armEditorTool(
    state: MiniEditorState,
    kind: EditorShapeKind?,
): MiniEditorState = state.copy(armed = kind)

/** Steps back one history entry; the selection is kept when its shape is still in that entry. */
internal fun undoEditor(state: MiniEditorState): MiniEditorState =
    if (state.history.canUndo) {
        restoreSnapshot(state = state, history = state.history.undo())
    } else {
        state
    }

/** Steps forward one history entry; the selection is kept when its shape is still in that entry. */
internal fun redoEditor(state: MiniEditorState): MiniEditorState =
    if (state.history.canRedo) {
        restoreSnapshot(state = state, history = state.history.redo())
    } else {
        state
    }

/** Records the current document as a new history entry. */
internal fun commitState(state: MiniEditorState): MiniEditorState =
    state.copy(history = state.history.push(snapshot = snapshotOf(state = state)))

/** The current document with the shapes and kinds that go with it. */
private fun snapshotOf(state: MiniEditorState): EditorSnapshot =
    EditorSnapshot(content = state.transform.edited.current, shapes = state.transform.shapes, kinds = state.kinds)

/**
 * Puts [history]'s present snapshot on screen. The selection is re-applied when its shape survived,
 * so its handles follow the shape's restored matrix.
 */
private fun restoreSnapshot(
    state: MiniEditorState,
    history: EditorHistory<EditorSnapshot>,
): MiniEditorState {
    val snapshot = history.present
    val selected = state.transform.selected
    val unselected =
        state.transform.copy(
            edited = EditedDocument(previous = state.transform.edited.current, current = snapshot.content),
            shapes = snapshot.shapes,
            selected = null,
            gesture = null,
        )
    val restored =
        if (snapshot.shapes.any { it.nodeId == selected }) {
            unselected.select(next = selected)
        } else {
            unselected
        }
    return state.copy(transform = restored, kinds = snapshot.kinds, armed = null, history = history)
}
