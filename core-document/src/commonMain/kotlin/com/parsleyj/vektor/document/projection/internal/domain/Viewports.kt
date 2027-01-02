package com.parsleyj.vektor.document.projection.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull

private const val DEFAULT_FONT_SIZE: Float = 16f

/** `data` key of a `<symbol>` viewport's width. */
@InternalVektorApi
public const val SYMBOL_WIDTH_KEY: String = "use symbol width"

/** `data` key of a `<symbol>` viewport's height. */
@InternalVektorApi
public const val SYMBOL_HEIGHT_KEY: String = "use symbol height"

/** The size of the viewport that [root] sets up for its content, or `null` when it states none. */
@InternalVektorApi
public fun rootViewportOf(root: SvgSvg): Size? =
    root.viewBox?.let { box -> Size(width = box.width, height = box.height) } ?: absoluteSizeOf(root = root)

/** The size of the viewport that a nested `<svg>`, lowered to the group [node], sets up for its content. */
@InternalVektorApi
public fun nestedViewportOf(node: SvgNode): Size? =
    node.asGroupOrNull()?.viewport?.let { viewport ->
        viewport.viewBox?.let { box -> Size(width = box.width, height = box.height) } ?: viewport.size
    }

/**
 * The size of the viewport that the children of [node] stand in, when [node] stands in [around].
 * A walk down the tree carries it, so that nothing has to look it up per element.
 *
 * Unlike [viewportAround], it counts the content of a `<symbol>` that a `<use>` copied: there the
 * place of the copy is known.
 */
@InternalVektorApi
public fun viewportInside(
    node: SvgNode,
    around: Size?,
): Size? = nestedViewportOf(node = node) ?: symbolViewportInside(node = node, around = around)

/** The `width` and `height` of [root], or `null` unless both are given and neither is a percentage. */
private fun absoluteSizeOf(root: SvgSvg): Size? {
    val fontSize = root.style.fontSize ?: DEFAULT_FONT_SIZE
    val width = absoluteOrNull(length = root.width, fontSize = fontSize) ?: return null
    val height = absoluteOrNull(length = root.height, fontSize = fontSize) ?: return null
    return Size(width = width, height = height)
}

private fun absoluteOrNull(
    length: Length?,
    fontSize: Float,
): Float? =
    if (length == null || length.unit == LengthUnit.PERCENT) {
        null
    } else {
        length.resolve(ctx = LengthContext(viewportRefLength = 0f, fontSize = fontSize))
    }

/** The viewport inside [node], which stands in [around], when it has the content of a `<symbol>`; else [around]. */
@InternalVektorApi
public fun symbolViewportInside(
    node: SvgNode,
    around: Size?,
): Size? {
    val width = node.data[SYMBOL_WIDTH_KEY]?.toFloat()
    val height = node.data[SYMBOL_HEIGHT_KEY]?.toFloat()
    return if (width == null && height == null) {
        around
    } else {
        sizeOrNull(width = width ?: around?.width, height = height ?: around?.height)
    }
}

private fun sizeOrNull(
    width: Float?,
    height: Float?,
): Size? =
    if (width == null || height == null) {
        null
    } else {
        Size(width = width, height = height)
    }
