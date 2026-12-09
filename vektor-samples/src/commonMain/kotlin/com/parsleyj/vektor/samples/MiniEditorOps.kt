package com.parsleyj.vektor.samples

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.get
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.set

/** Side of a shape placed by an add tool, in document units. */
internal const val ADD_SHAPE_SIZE: Float = 40f

/** How far a duplicate is moved right and down from its source, in document units. */
internal const val DUPLICATE_OFFSET: Float = 12f

/**
 * Adds a shape of [kind] centred on [centre], selects it and disarms the add tool. Records one
 * history entry.
 */
internal fun addShapeAt(
    state: MiniEditorState,
    kind: EditorShapeKind,
    centre: Point,
): MiniEditorState {
    val half = ADD_SHAPE_SIZE / 2f
    val bounds = Rect(centre.x - half, centre.y - half, ADD_SHAPE_SIZE, ADD_SHAPE_SIZE)
    val style = Style(fill = Paint.Solid(color(DEFAULT_FILL_CSS)))
    val node = shapeNode(kind, bounds, style, Affine.identity())
    val transform = state.transform
    val rootId = transform.edited.current.root.nodeId
    val added =
        transform.copy(
            edited = transform.edited.edit { doc -> doc.append(rootId, node) },
            shapes = transform.shapes + HandleShape(node.nodeId, bounds),
        )
    val next =
        state.copy(
            transform = added.select(node.nodeId),
            kinds = state.kinds + (node.nodeId to kind),
            armed = null,
        )
    return commitState(next)
}

/** Removes the selected shape and its handles. Does nothing with no selection. */
internal fun deleteSelected(state: MiniEditorState): MiniEditorState {
    val id = state.transform.selected ?: return state
    val cleared = state.transform.select(null)
    val next =
        cleared.copy(
            edited = cleared.edited.edit { doc -> doc.remove(id) },
            shapes = cleared.shapes.filterNot { it.nodeId == id },
        )
    return commitState(state.copy(transform = next, kinds = state.kinds - id))
}

/**
 * Adds a copy of the selected shape, moved by [DUPLICATE_OFFSET] and given a fresh node id, and
 * selects the copy. Does nothing with no selection.
 */
internal fun duplicateSelected(state: MiniEditorState): MiniEditorState {
    val source = state.transform.selected ?: return state
    val shape = state.transform.shapes.firstOrNull { it.nodeId == source } ?: return state
    val kind = state.kinds[source] ?: return state
    val doc = state.transform.edited.current
    val style = doc.get(source, Attributes.Style)
    val matrix = doc.get(source, Attributes.Transform)
    val copyMatrix = Affine.translate(DUPLICATE_OFFSET, DUPLICATE_OFFSET) * matrix
    val node = shapeNode(kind, shape.bounds, style, copyMatrix)
    val cleared = state.transform.select(null)
    val rootId = doc.root.nodeId
    val withCopy =
        cleared.copy(
            edited = cleared.edited.edit { current -> current.append(rootId, node) },
            shapes = cleared.shapes + HandleShape(node.nodeId, shape.bounds),
        )
    val next =
        state.copy(
            transform = withCopy.select(node.nodeId),
            kinds = state.kinds + (node.nodeId to kind),
        )
    return commitState(next)
}

/** Fills the selected shape with the colour [css]. Does nothing with no selection. */
internal fun setSelectedFill(
    state: MiniEditorState,
    css: String,
): MiniEditorState {
    val id = state.transform.selected ?: return state
    val transform = state.transform
    val style =
        transform.edited.current
            .get(id, Attributes.Style)
            .copy(fill = Paint.Solid(color(css)))
    val next =
        transform.copy(
            edited = transform.edited.edit { doc -> doc.set(id, Attributes.Style, style) },
        )
    return commitState(state.copy(transform = next))
}

/** A node of [kind] whose own box is [bounds], drawn with [style] and placed by [transform]. */
internal fun shapeNode(
    kind: EditorShapeKind,
    bounds: Rect,
    style: Style,
    transform: Affine,
): SvgNode =
    when (kind) {
        EditorShapeKind.Rectangle -> {
            Build.rect(
                x = bounds.x,
                y = bounds.y,
                width = bounds.width,
                height = bounds.height,
                style = style,
                transform = transform,
            )
        }

        EditorShapeKind.Ellipse -> {
            Build.ellipse(
                cx = bounds.x + bounds.width / 2f,
                cy = bounds.y + bounds.height / 2f,
                rx = bounds.width / 2f,
                ry = bounds.height / 2f,
                style = style,
                transform = transform,
            )
        }
    }

private const val DEFAULT_FILL_CSS: String = "#9b59b6"
