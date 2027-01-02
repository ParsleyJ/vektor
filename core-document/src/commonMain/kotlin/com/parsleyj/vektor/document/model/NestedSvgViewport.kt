package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size

/**
 * The viewport geometry of a nested `<svg>`, kept on its [SvgG].
 * Drawing applies its fit and clip to the group's children.
 *
 * The `x`/`y` origin is folded into the group's transform.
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
