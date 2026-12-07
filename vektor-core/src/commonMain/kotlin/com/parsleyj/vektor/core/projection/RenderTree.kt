package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument

/**
 * The document's tight content bounds in **user (viewBox) space**: the
 * union of every projected node's stroke-aware bounds mapped through its CTM.
 *
 * Returns `Rect(0, 0, 0, 0)` for a document that projects to nothing
 * (no geometry, or all nodes empty).
 *
 * Slots are excluded (`isSlot = { false }`): any node that would normally
 * be treated as a slot placeholder contributes its geometric bounds rather
 * than being pruned.
 *
 * @return Tight union of all projected node bounds in viewBox coordinates,
 *   or `Rect(0, 0, 0, 0)` if the document is empty.
 *
 * **Gotcha:** [Renderable.TextLike] nodes contribute a glyph-less core
 * estimate only — true glyph metrics are unavailable at this layer, so the
 * returned bounds may under-report text extents.
 */
public fun SvgDocument.intrinsicBounds(): Rect =
    VektorPipeline.renderTree(this).fold(Rect(0f, 0f, 0f, 0f)) { acc, r ->
        val mapped = mappedBounds(r)
        if (acc.isEmpty) {
            mapped
        } else if (mapped.isEmpty) {
            acc
        } else {
            acc.union(mapped)
        }
    }

/**
 * Maps a [Renderable]'s local bounds through its CTM, recursing into
 * [Renderable.Container.children]. Empty children are skipped in the union.
 */
private fun mappedBounds(r: Renderable): Rect =
    when (r) {
        is PathLike -> {
            r.ctm.apply(r.localBounds)
        }

        is ImageLike -> {
            r.ctm.apply(r.localBounds)
        }

        is TextLike -> {
            r.ctm.apply(r.localBounds)
        }

        is SlotMarker -> {
            r.ctm.apply(r.localBounds)
        }

        is Container -> {
            val childUnion =
                r.children
                    .map { mappedBounds(it) }
                    .filterNot { it.isEmpty }
                    .reduceOrNull(Rect::union)
                    ?: Rect(0f, 0f, 0f, 0f)
            r.ctm.apply(childUnion)
        }
    }
