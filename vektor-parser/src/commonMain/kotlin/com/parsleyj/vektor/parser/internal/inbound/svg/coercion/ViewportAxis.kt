package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Size
import kotlin.math.sqrt

/**
 * The viewport reference axis for percentage coordinate resolution
 * (SVG §7.10): x-coordinates and widths scale the viewport WIDTH,
 * y-coordinates and heights the HEIGHT, radii/other distances the
 * normalized diagonal `sqrt((w² + h²) / 2)`.
 */
internal enum class ViewportAxis {
    /** x-coordinates and widths → viewport width. */
    HORIZONTAL,

    /** y-coordinates and heights → viewport height. */
    VERTICAL,

    /** Radii and other distances → `sqrt((w² + h²) / 2)`. */
    DIAGONAL,
}

/** The length of this viewport that percentages on the [axis] measure. */
internal fun Size.along(axis: ViewportAxis): Float =
    when (axis) {
        ViewportAxis.HORIZONTAL -> width
        ViewportAxis.VERTICAL -> height
        ViewportAxis.DIAGONAL -> sqrt(x = (width * width + height * height) / 2f)
    }
