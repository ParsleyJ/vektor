package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.document.paint.Color

/**
 * Shared palette of fully-resolved test colors — the single source for the
 * common `Color.Resolved(...)` quadruples that test sets across every module
 * reference. Channels are normalised to `[0, 1]` to match
 * [Color.Resolved]'s contract.
 *
 * Only the broadly-shared primaries live here; a color used by a single test
 * (e.g. SVG-keyword dark green `(0, 0.5, 0, 1)`) stays local to that test.
 */
public object TestColors {
    /** Opaque red `(1, 0, 0, 1)`. */
    public val RED: Color.Resolved = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)

    /** Opaque green `(0, 1, 0, 1)`. */
    public val GREEN: Color.Resolved = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f)

    /** Opaque blue `(0, 0, 1, 1)`. */
    public val BLUE: Color.Resolved = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

    /** Opaque white `(1, 1, 1, 1)`. */
    public val WHITE: Color.Resolved = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f)

    /** Opaque black `(0, 0, 0, 1)`. */
    public val BLACK: Color.Resolved = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)
}
