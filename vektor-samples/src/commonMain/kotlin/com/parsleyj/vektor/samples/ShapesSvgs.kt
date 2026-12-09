package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Shapes & paths" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Rectangles": sharp and rounded (`rx`/`ry`) corners, filled and outlined. */
internal val SHAPES_RECT_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <rect x="12" y="20" width="48" height="60" fill="#4A90D9"/>
  <rect x="76" y="20" width="48" height="60" rx="14" ry="14" fill="#7ED321"/>
  <rect x="140" y="20" width="48" height="60" fill="none" stroke="#D0021B" stroke-width="4"/>
</svg>
    """.trimIndent()

/** "Circle, ellipse & lines": one each of `<circle>`, `<ellipse>`, `<line>`, `<polyline>`, `<polygon>`. */
internal val SHAPES_BASIC_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <circle cx="30" cy="30" r="22" fill="#4A90D9"/>
  <ellipse cx="100" cy="30" rx="34" ry="20" fill="#F5A623"/>
  <line x1="14" y1="70" x2="70" y2="70" stroke="#D0021B" stroke-width="4"/>
  <polyline points="86,80 104,60 122,80 140,60" fill="none" stroke="#7ED321" stroke-width="4"/>
  <polygon points="170,58 188,72 181,92 159,92 152,72" fill="#9013FE"/>
</svg>
    """.trimIndent()

/** "Path commands": a single `<path>` exercising M L C Q A Z. */
internal val SHAPES_PATH_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <path d="M 20 60
           C 40 10, 70 10, 90 60
           Q 110 100, 130 60
           A 25 25 0 0 1 180 60
           L 180 80
           L 20 80
           Z"
        fill="#4A90D9" stroke="#1B3A57" stroke-width="3"/>
</svg>
    """.trimIndent()
