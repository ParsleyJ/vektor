package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Stroke" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Stroke width & line caps": `butt` / `round` / `square` against reference lines. */
internal val STROKE_CAPS_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <line x1="40" y1="25" x2="160" y2="25" stroke="#4A90D9" stroke-width="14" stroke-linecap="butt"/>
  <line x1="40" y1="50" x2="160" y2="50" stroke="#F5A623" stroke-width="14" stroke-linecap="round"/>
  <line x1="40" y1="75" x2="160" y2="75" stroke="#7ED321" stroke-width="14" stroke-linecap="square"/>
  <line x1="40" y1="10" x2="40" y2="90" stroke="#333333" stroke-width="1"/>
  <line x1="160" y1="10" x2="160" y2="90" stroke="#333333" stroke-width="1"/>
</svg>
    """.trimIndent()

/** "Dash array & offset": `stroke-dasharray` patterns and a non-zero `stroke-dashoffset`. */
internal val STROKE_DASH_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <line x1="20" y1="20" x2="180" y2="20" stroke="#4A90D9" stroke-width="6" stroke-dasharray="8 4"/>
  <line x1="20" y1="40" x2="180" y2="40" stroke="#F5A623" stroke-width="6" stroke-dasharray="2 6"/>
  <line x1="20" y1="60" x2="180" y2="60" stroke="#7ED321" stroke-width="6" stroke-dasharray="12 4 2 4"/>
  <line x1="20" y1="80" x2="180" y2="80" stroke="#D0021B" stroke-width="6" stroke-dasharray="8 4" stroke-dashoffset="6"/>
</svg>
    """.trimIndent()

/** "Line joins & miter limit": `miter` / `round` / `bevel` plus a low `stroke-miterlimit`. */
internal val STROKE_JOINS_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <polyline points="20,75 40,25 60,75" fill="none" stroke="#4A90D9" stroke-width="12" stroke-linejoin="miter"/>
  <polyline points="80,75 100,25 120,75" fill="none" stroke="#F5A623" stroke-width="12" stroke-linejoin="round"/>
  <polyline points="140,75 160,25 180,75" fill="none" stroke="#7ED321" stroke-width="12" stroke-linejoin="bevel"/>
  <polyline points="30,95 36,80 42,95" fill="none" stroke="#D0021B" stroke-width="10" stroke-linejoin="miter" stroke-miterlimit="1.5"/>
</svg>
    """.trimIndent()
