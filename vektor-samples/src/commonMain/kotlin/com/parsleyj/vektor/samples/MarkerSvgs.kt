package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Markers" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Markers": marker-start/mid/end with `orient="auto"`, plus the two `markerUnits` modes. */
internal val MARKERS_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <defs>
    <marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5"
            markerWidth="6" markerHeight="6" orient="auto" overflow="visible">
      <path d="M 0 0 L 10 5 L 0 10 z" fill="#1B3A57"/>
    </marker>
    <marker id="dot" refX="3" refY="3"
            markerWidth="6" markerHeight="6" orient="auto">
      <circle cx="3" cy="3" r="2.5" fill="#D0021B"/>
    </marker>
    <marker id="arrowFixed" viewBox="0 0 10 10" refX="9" refY="5"
            markerWidth="6" markerHeight="6" orient="auto"
            markerUnits="userSpaceOnUse" overflow="visible">
      <path d="M 0 0 L 10 5 L 0 10 z" fill="#F5A623"/>
    </marker>
    <marker id="tail" viewBox="0 0 10 10" refX="1" refY="5"
            markerWidth="6" markerHeight="6" orient="auto-start-reverse" overflow="visible">
      <path d="M 0 0 L 10 5 L 0 10 z" fill="#7ED321"/>
    </marker>
  </defs>

  <!-- Zig-zag: arrowheads rotate per segment (orient="auto"), dots on interior vertices. -->
  <polyline points="20,30 60,80 100,30 140,80 180,30"
            fill="none" stroke="#4A90D9" stroke-width="3"
            marker-start="url(#tail)" marker-mid="url(#dot)" marker-end="url(#arrow)"/>

  <!-- markerUnits on a thick stroke: default strokeWidth (blue, scales up) vs
       userSpaceOnUse (orange, stays fixed). -->
  <polyline points="20,108 90,108"
            fill="none" stroke="#4A90D9" stroke-width="8"
            marker-end="url(#arrow)"/>
  <polyline points="110,108 180,108"
            fill="none" stroke="#1B3A57" stroke-width="8"
            marker-end="url(#arrowFixed)"/>
</svg>
    """.trimIndent()
