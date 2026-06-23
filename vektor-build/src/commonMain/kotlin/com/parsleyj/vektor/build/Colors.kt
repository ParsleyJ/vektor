package com.parsleyj.vektor.build

import com.parsleyj.vektor.core.paint.Color

/** Terse `Color.Resolved` from 0..255 integer RGB channels, opaque alpha. */
fun rgb(
    r: Int,
    g: Int,
    b: Int,
): Color.Resolved = TODO("C6: color helpers")

/** Terse `Color.Resolved` from 0..255 integer RGB channels plus a 0..1 alpha. */
fun rgba(
    r: Int,
    g: Int,
    b: Int,
    a: Float,
): Color.Resolved = TODO("C6: color helpers")

/** Parse a hex color, tolerating a missing leading `#` (e.g. `f00`, `#ff0000`). */
fun hex(value: String): Color = TODO("C6: color helpers")

/** Parse any CSS color string (named, `rgb()`, `currentColor`, ...) via `Color.parse`. */
fun color(css: String): Color = TODO("C6: color helpers")
