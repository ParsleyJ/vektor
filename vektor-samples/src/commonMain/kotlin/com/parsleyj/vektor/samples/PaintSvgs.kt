package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Paint & color" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Fill colors & currentColor": hex, `rgb()`, `hsl()`, named colors and `currentColor` inheritance. */
internal val PAINT_FILL_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <rect x="12" y="20" width="30" height="40" fill="#4A90D9"/>
  <rect x="50" y="20" width="30" height="40" fill="rgb(126, 211, 33)"/>
  <rect x="88" y="20" width="30" height="40" fill="hsl(291, 64%, 42%)"/>
  <rect x="126" y="20" width="30" height="40" fill="tomato"/>
  <g color="#F5A623">
    <circle cx="179" cy="40" r="20" fill="currentColor"/>
  </g>
</svg>
    """.trimIndent()

/** "Fill rule": the same self-intersecting star with `nonzero` vs `evenodd`. */
internal val PAINT_FILLRULE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <path
    d="M50 8 L61 42 L97 42 L68 63 L79 96 L50 75 L21 96 L32 63 L3 42 L39 42 Z"
    fill="#4A90D9"
    fill-rule="nonzero"/>
  <path
    d="M150 8 L161 42 L197 42 L168 63 L179 96 L150 75 L121 96 L132 63 L103 42 L139 42 Z"
    fill="#4A90D9"
    fill-rule="evenodd"/>
</svg>
    """.trimIndent()

/** "Paint order": default fill-then-stroke vs `paint-order: stroke`. */
internal val PAINT_PAINTORDER_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <circle
    cx="55" cy="50" r="30"
    fill="#7ED321"
    stroke="#1B2A4A"
    stroke-width="16"/>
  <circle
    cx="145" cy="50" r="30"
    fill="#7ED321"
    stroke="#1B2A4A"
    stroke-width="16"
    paint-order="stroke"/>
</svg>
    """.trimIndent()
