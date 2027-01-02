package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.set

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
    val bounds = Rect(x = centre.x - half, y = centre.y - half, width = ADD_SHAPE_SIZE, height = ADD_SHAPE_SIZE)
    val style = Style(fill = Paint.Solid(color = color(css = DEFAULT_FILL_CSS)))
    val node = shapeNode(kind = kind, bounds = bounds, style = style, transform = Affine.identity())
    val transform = state.transform
    val rootId = transform.edited.current.root.nodeId
    val added =
        transform.copy(
            edited = transform.edited.edit { doc -> doc.append(parentId = rootId, child = node) },
            shapes = transform.shapes + HandleShape(nodeId = node.nodeId, bounds = bounds),
        )
    val next =
        state.copy(
            transform = added.select(next = node.nodeId),
            kinds = state.kinds + (node.nodeId to kind),
            armed = null,
        )
    return commitState(state = next)
}

/** Removes the selected shape. Does nothing with no selection. */
internal fun deleteSelected(state: MiniEditorState): MiniEditorState {
    val id = state.transform.selected ?: return state
    val cleared = state.transform.select(next = null)
    val next =
        cleared.copy(
            edited = cleared.edited.edit { doc -> doc.remove(nodeId = id) },
            shapes = cleared.shapes.filterNot { it.nodeId == id },
        )
    return commitState(state = state.copy(transform = next, kinds = state.kinds - id))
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
    val style = doc.get(id = source, attr = Attributes.Style)
    val matrix = doc.get(id = source, attr = Attributes.Transform)
    val copyMatrix = Affine.translate(tx = DUPLICATE_OFFSET, ty = DUPLICATE_OFFSET) * matrix
    val node = shapeNode(kind = kind, bounds = shape.bounds, style = style, transform = copyMatrix)
    val cleared = state.transform.select(next = null)
    val rootId = doc.root.nodeId
    val withCopy =
        cleared.copy(
            edited = cleared.edited.edit { current -> current.append(parentId = rootId, child = node) },
            shapes = cleared.shapes + HandleShape(nodeId = node.nodeId, bounds = shape.bounds),
        )
    val next =
        state.copy(
            transform = withCopy.select(next = node.nodeId),
            kinds = state.kinds + (node.nodeId to kind),
        )
    return commitState(state = next)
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
            .get(id = id, attr = Attributes.Style)
            .copy(fill = Paint.Solid(color = color(css = css)))
    val next =
        transform.copy(
            edited = transform.edited.edit { doc -> doc.set(id = id, attr = Attributes.Style, value = style) },
        )
    return commitState(state = state.copy(transform = next))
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
