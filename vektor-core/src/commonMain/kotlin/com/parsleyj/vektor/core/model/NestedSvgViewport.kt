package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.InternalVektorApi
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.internal.domain.asContainerOrNull

/**
 * The viewport geometry of a nested `<svg>` that the parse-time lowering
 * (ADR-0019) would otherwise bake away, kept on the outer [SvgG] so pages
 * can be re-rooted and the writer can emit the `<svg>` again (ADR-0028 §1).
 *
 * The `x`/`y` origin is not kept: it is folded into the outer group's
 * transform, and the writer emits it there with `x = y = 0`.
 */
public data class NestedSvgViewport(
    /** The resolved viewport size in the parent's user units. */
    val size: Size,
    /** The authored `viewBox`, or `null`. */
    val viewBox: Rect?,
    /** The authored `preserveAspectRatio`. */
    val preserveAspectRatio: PreserveAspectRatio,
    /**
     * Whether `width` or `height` was authored. Only then does the viewport
     * clip (ADR-0019) and does the writer emit `width`/`height`; otherwise
     * the size follows the parent viewport.
     */
    val sizeAuthored: Boolean,
)

/**
 * The node whose children are those in the file. For a nested `<svg>` that is the group with the
 * fit of its `viewBox`, inside this one and behind the clip of the viewport; else this node.
 */
@InternalVektorApi
public fun SvgNode.childFrame(): SvgNode =
    when (this) {
        is SvgG -> {
            if (viewport == null) {
                this
            } else {
                contentOf(this)
            }
        }

        is SvgSvg,
        is SvgDefs,
        is SvgSymbol,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgGraphic,
        is SvgUse,
        is SvgFilter,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            this
        }
    }

private fun contentOf(nested: SvgG): SvgNode {
    val content = nested.children.singleOrNull()?.asContainerOrNull() ?: return nested
    return if (content.style.clipPath == null) {
        content
    } else {
        content.children.last()
    }
}
