package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Gradients & patterns" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Linear gradient": multi-stop `<linearGradient>` plus `spreadMethod="reflect"`. */
internal val GRADIENT_LINEAR_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <linearGradient id="sunset" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#F5A623"/>
      <stop offset="0.5" stop-color="#D0021B"/>
      <stop offset="1" stop-color="#9013FE"/>
    </linearGradient>
    <linearGradient id="band" gradientUnits="userSpaceOnUse"
      x1="108" y1="0" x2="128" y2="0" spreadMethod="reflect">
      <stop offset="0" stop-color="#4A90D9"/>
      <stop offset="1" stop-color="#7ED321"/>
    </linearGradient>
  </defs>
  <rect x="12" y="20" width="80" height="60" fill="url(#sunset)"/>
  <rect x="108" y="20" width="80" height="60" fill="url(#band)"/>
</svg>
    """.trimIndent()

/** "Radial gradient": `<radialGradient>` with an off-center focal point (`fx`/`fy`). */
internal val GRADIENT_RADIAL_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <radialGradient id="sphere" cx="0.5" cy="0.5" r="0.5" fx="0.35" fy="0.3">
      <stop offset="0" stop-color="#FFFFFF"/>
      <stop offset="0.35" stop-color="#7ED321"/>
      <stop offset="1" stop-color="#0B5C1E"/>
    </radialGradient>
  </defs>
  <circle cx="100" cy="50" r="40" fill="url(#sphere)"/>
</svg>
    """.trimIndent()

/** "Pattern fill": a repeating `<pattern>` tile (`patternUnits="userSpaceOnUse"`). */
internal val PATTERN_TILE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <pattern id="dots" patternUnits="userSpaceOnUse" x="0" y="0" width="20" height="20">
      <rect x="0" y="0" width="20" height="20" fill="#4A90D9"/>
      <circle cx="10" cy="10" r="5" fill="#F5A623"/>
    </pattern>
  </defs>
  <rect x="20" y="10" width="160" height="80" fill="url(#dots)"/>
</svg>
    """.trimIndent()
