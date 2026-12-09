package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Clip & mask" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Clip path": `clipPathUnits` userSpaceOnUse vs objectBoundingBox. */
internal val CLIP_PATH_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <linearGradient id="clipFill" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#F5A623"/>
      <stop offset="1" stop-color="#D0021B"/>
    </linearGradient>
    <clipPath id="circleUser" clipPathUnits="userSpaceOnUse">
      <circle cx="50" cy="50" r="32"/>
    </clipPath>
    <clipPath id="circleBox" clipPathUnits="objectBoundingBox">
      <circle cx="0.5" cy="0.5" r="0.4"/>
    </clipPath>
  </defs>
  <rect x="18" y="18" width="64" height="64" fill="url(#clipFill)" clip-path="url(#circleUser)"/>
  <rect x="118" y="18" width="64" height="64" fill="url(#clipFill)" clip-path="url(#circleBox)"/>
</svg>
    """.trimIndent()

/** "Mask (luminance)": a white-to-black gradient mask fading the fill out. */
internal val MASK_LUMINANCE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <linearGradient id="lumaRamp" x1="0" y1="0" x2="1" y2="0">
      <stop offset="0" stop-color="#FFFFFF"/>
      <stop offset="1" stop-color="#000000"/>
    </linearGradient>
    <mask id="lumaMask">
      <rect x="20" y="20" width="160" height="60" fill="url(#lumaRamp)"/>
    </mask>
  </defs>
  <rect x="20" y="20" width="160" height="60" fill="#4A90E2" mask="url(#lumaMask)"/>
</svg>
    """.trimIndent()

/** "Mask (alpha)": `mask-type="alpha"` coverage from three fill-opacity bands. */
internal val MASK_ALPHA_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <mask id="alphaMask" mask-type="alpha">
      <rect x="20" y="20" width="50" height="60" fill="#000000" fill-opacity="1"/>
      <rect x="75" y="20" width="50" height="60" fill="#000000" fill-opacity="0.5"/>
      <rect x="130" y="20" width="50" height="60" fill="#000000" fill-opacity="0.15"/>
    </mask>
  </defs>
  <rect x="20" y="20" width="160" height="60" fill="#7ED321" mask="url(#alphaMask)"/>
</svg>
    """.trimIndent()
