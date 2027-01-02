package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.internal.domain.asGroupOrNull
import com.parsleyj.vektor.document.projection.internal.domain.SYMBOL_HEIGHT_KEY
import com.parsleyj.vektor.document.projection.internal.domain.SYMBOL_WIDTH_KEY
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.toPersistentMap

// The projection must know two of the groups that the expansion of a `<use>`
// makes. Each says in its `data` what it stands for: every copy of a node keeps
// its `data`, and `data` never reaches the output. The keys hold a space, so no
// attribute of a document can have such a name.

private const val SHAPE_COPY_KEY = "use shape"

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
