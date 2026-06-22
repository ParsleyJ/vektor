package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.core.paint.Color

/**
 * Shared palette of fully-resolved test colors — the single source for the
 * common `Color.Resolved(...)` quadruples that test sets across every module
 * reference. Channels are normalised to `[0, 1]` to match
 * [Color.Resolved]'s contract.
 *
 * Only the broadly-shared primaries live here; a color used by a single test
 * (e.g. SVG-keyword dark green `(0, 0.5, 0, 1)`) stays local to that test.
 */
object TestColors {
    /** Opaque red `(1, 0, 0, 1)`. */
    val RED = Color.Resolved(1f, 0f, 0f, 1f)

    /** Opaque green `(0, 1, 0, 1)`. */
    val GREEN = Color.Resolved(0f, 1f, 0f, 1f)

    /** Opaque blue `(0, 0, 1, 1)`. */
    val BLUE = Color.Resolved(0f, 0f, 1f, 1f)

    /** Opaque white `(1, 1, 1, 1)`. */
    val WHITE = Color.Resolved(1f, 1f, 1f, 1f)

    /** Opaque black `(0, 0, 0, 1)`. */
    val BLACK = Color.Resolved(0f, 0f, 0f, 1f)
}
