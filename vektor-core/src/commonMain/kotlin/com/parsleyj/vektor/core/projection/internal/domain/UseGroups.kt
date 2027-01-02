package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.internal.domain.asGroupOrNull
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toPersistentMap

// The projection must know two of the groups that the expansion of a `<use>`
// makes. Each says in its `data` what it stands for: every copy of a node keeps
// its `data`, and `data` never reaches the output. The keys hold a space, so no
// attribute of a document can have such a name.

private const val SHAPE_COPY_KEY = "use shape"
private const val SYMBOL_WIDTH_KEY = "use symbol width"
private const val SYMBOL_HEIGHT_KEY = "use symbol height"

/** The `data` of a group around the copy of one shape, next to the [own] entries of the `<use>`. */
internal fun shapeCopyData(own: ImmutableMap<String, String>): ImmutableMap<String, String> =
    own.toPersistentMap().put(key = SHAPE_COPY_KEY, value = "")

/** This node when it is a group around the copy of one shape, else `null`. */
internal fun SvgNode.asShapeCopyOrNull(): SvgG? =
    if (SHAPE_COPY_KEY in data) {
        asGroupOrNull()
    } else {
        null
    }

/**
 * The `data` of a group with the content of a `<symbol>`, which stands in a viewport of its own.
 * A side that is `null` is as long as that side of the viewport around the group.
 */
internal fun symbolContentData(
    width: Float?,
    height: Float?,
): ImmutableMap<String, String> =
    buildMap {
        width?.let { put(key = SYMBOL_WIDTH_KEY, value = it.toString()) }
        height?.let { put(key = SYMBOL_HEIGHT_KEY, value = it.toString()) }
    }.toPersistentMap()

/** The viewport inside [node], which stands in [around], when it has the content of a `<symbol>`; else [around]. */
internal fun symbolViewportInside(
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
