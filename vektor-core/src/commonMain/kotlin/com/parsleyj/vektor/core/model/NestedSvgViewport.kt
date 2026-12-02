package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size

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
