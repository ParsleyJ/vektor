package com.parsleyj.vektor.document.style

import com.parsleyj.vektor.document.geometry.Length

/**
 * The value of the deprecated `clip` presentation property (SVG 1.1
 * `clip="rect(...)"`, distinct from the modern [ClipPathValue] `clip-path`).
 *
 * Either the [Auto] keyword (no clipping rectangle) or a [Rect] of four
 * edges authored as `rect(top, right, bottom, left)`, each edge being a
 * length offset or `auto`. `null` on [Style.clip] means none/unset — the
 * absence is carried by the nullable field rather than a variant here,
 * mirroring [ClipPathValue].
 *
 * **NOT inherited.** Applies only to elements that establish a new viewport.
 *
 * **Currently only `<image>` elements honour this property;** other
 * viewport-establishing elements are not yet supported.
 */
public sealed interface ClipValue {
    /** The `auto` keyword: no clipping rectangle is established. */
    public data object Auto : ClipValue

    /**
     * The `rect(top, right, bottom, left)` form: a clipping rectangle whose
     * four edges are each a [ClipEdge] (a length offset or `auto`). Each value
     * insets its edge from the element's corresponding reference edge — `top`
     * and `left` from the top and left edges, `right` and `bottom` inward from
     * the right and bottom edges — so `rect(10,10,10,10)` insets the box by 10
     * on all sides. (Matches resvg's interpretation of the deprecated property.)
     */
    public data class Rect(
        /** The top edge, inset downward from the element's top edge. */
        val top: ClipEdge,
        /** The right edge, inset leftward from the element's right edge. */
        val right: ClipEdge,
        /** The bottom edge, inset upward from the element's bottom edge. */
        val bottom: ClipEdge,
        /** The left edge, inset rightward from the element's left edge. */
        val left: ClipEdge,
    ) : ClipValue
}

/**
 * One edge of a deprecated `clip="rect(...)"` clipping rectangle.
 *
 * Either the [Auto] keyword (the edge coincides with the element's
 * corresponding reference edge) or a concrete [Offset] length that insets
 * the edge from that reference edge.
 */
public sealed interface ClipEdge {
    /** The `auto` keyword: this edge coincides with the element's reference edge. */
    public data object Auto : ClipEdge

    /** A concrete edge position: the [length] inset from the reference edge. */
    public data class Offset(
        val length: Length,
    ) : ClipEdge
}
