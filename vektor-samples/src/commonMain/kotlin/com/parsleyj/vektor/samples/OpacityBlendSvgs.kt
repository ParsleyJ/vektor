package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Opacity & blend" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Opacity": `fill-opacity` / `stroke-opacity` per channel vs whole-element `opacity`. */
internal val OPACITY_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <rect x="0" y="0" width="200" height="100" fill="#F5A623"/>
  <g>
    <rect x="14" y="22" width="40" height="40" fill="#1B2A4A"/>
    <circle cx="40" cy="62" r="22" fill="#D0021B" fill-opacity="0.45"
      stroke="#1B2A4A" stroke-width="6"/>
  </g>
  <g>
    <rect x="80" y="22" width="40" height="40" fill="#1B2A4A"/>
    <circle cx="106" cy="62" r="22" fill="#7ED321"
      stroke="#1B2A4A" stroke-width="6" stroke-opacity="0.4"/>
  </g>
  <g opacity="0.5">
    <rect x="146" y="22" width="40" height="40" fill="#1B2A4A"/>
    <circle cx="172" cy="62" r="22" fill="#4A90D9"
      stroke="#1B2A4A" stroke-width="6"/>
  </g>
</svg>
    """.trimIndent()

/** "Blend modes & isolation": `mix-blend-mode` over a gradient backdrop, with and without `isolation`. */
internal val BLEND_MODE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <linearGradient id="backdrop" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#F5A623"/>
      <stop offset="1" stop-color="#4A90D9"/>
    </linearGradient>
  </defs>
  <rect x="0" y="0" width="200" height="100" fill="url(#backdrop)"/>
  <g>
    <circle cx="36" cy="42" r="26" fill="#D0021B" style="mix-blend-mode:multiply"/>
    <circle cx="62" cy="42" r="26" fill="#7ED321" style="mix-blend-mode:screen"/>
    <circle cx="49" cy="68" r="26" fill="#9013FE" style="mix-blend-mode:overlay"/>
  </g>
  <g style="isolation:isolate">
    <circle cx="138" cy="42" r="26" fill="#D0021B" style="mix-blend-mode:multiply"/>
    <circle cx="164" cy="42" r="26" fill="#7ED321" style="mix-blend-mode:screen"/>
    <circle cx="151" cy="68" r="26" fill="#9013FE" style="mix-blend-mode:overlay"/>
  </g>
</svg>
    """.trimIndent()
