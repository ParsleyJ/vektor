package com.parsleyj.vektor.testsupport

import com.parsleyj.vektor.core.Color

/**
 * Shared palette of fully-resolved test colors, replacing the inline
 * `Color.Resolved(...)` quadruples re-declared across every module's
 * test sets. Channels are normalised to `[0, 1]` to match
 * [Color.Resolved]'s contract.
 *
 * Issue #57 migrates the ~30 inline palettes onto these constants and may
 * extend the set; #52 only stands the object up.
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
