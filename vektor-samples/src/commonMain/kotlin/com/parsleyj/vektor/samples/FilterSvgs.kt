package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Filters" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Gaussian blur": a sharp circle beside its `feGaussianBlur` copy. */
internal val FILTER_BLUR_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <filter id="blur" x="-50%" y="-50%" width="200%" height="200%">
      <feGaussianBlur stdDeviation="4"/>
    </filter>
  </defs>

  <!-- Sharp original on the left. -->
  <circle cx="55" cy="50" r="28" fill="#4A90D9"/>

  <!-- Same circle softened by feGaussianBlur on the right. -->
  <circle cx="145" cy="50" r="28" fill="#4A90D9" filter="url(#blur)"/>
</svg>
    """.trimIndent()

/** "Drop shadow": `feDropShadow` lifting a rounded rect off the background. */
internal val FILTER_DROPSHADOW_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <filter id="shadow" x="-50%" y="-50%" width="200%" height="200%">
      <feDropShadow dx="4" dy="4" stdDeviation="3"
                    flood-color="#1B3A57" flood-opacity="0.6"/>
    </filter>
  </defs>

  <!-- Plain rounded rect on the left. -->
  <rect x="20" y="30" width="60" height="40" rx="8" fill="#F5A623"/>

  <!-- Same rect lifted off the background by feDropShadow on the right. -->
  <rect x="120" y="30" width="60" height="40" rx="8" fill="#F5A623"
        filter="url(#shadow)"/>
</svg>
    """.trimIndent()

/** "Color matrix": `feColorMatrix` saturate and hueRotate variants. */
internal val FILTER_COLORMATRIX_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 210 100">
  <defs>
    <linearGradient id="rainbow" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0" stop-color="#D0021B"/>
      <stop offset="0.5" stop-color="#F5A623"/>
      <stop offset="1" stop-color="#4A90D9"/>
    </linearGradient>
    <!-- One primitive per filter: desaturate. -->
    <filter id="desat" x="-20%" y="-20%" width="140%" height="140%">
      <feColorMatrix type="saturate" values="0.2"/>
    </filter>
    <!-- One primitive per filter: rotate hue 120 degrees. -->
    <filter id="hue" x="-20%" y="-20%" width="140%" height="140%">
      <feColorMatrix type="hueRotate" values="120"/>
    </filter>
  </defs>

  <!-- Colorful original on the left. -->
  <rect x="10" y="25" width="50" height="50" rx="6" fill="url(#rainbow)"/>

  <!-- Desaturated (saturate 0.2) in the middle. -->
  <rect x="80" y="25" width="50" height="50" rx="6" fill="url(#rainbow)"
        filter="url(#desat)"/>

  <!-- Hue-rotated 120 degrees on the right. -->
  <rect x="150" y="25" width="50" height="50" rx="6" fill="url(#rainbow)"
        filter="url(#hue)"/>
</svg>
    """.trimIndent()

/** "Component transfer & offset": `feComponentTransfer` channel tables and an `feOffset` shift. */
internal val FILTER_COMPONENT_OFFSET_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <!-- One primitive per filter: remap each channel through a table. -->
    <filter id="posterize" x="-20%" y="-20%" width="140%" height="140%">
      <feComponentTransfer>
        <feFuncR type="table" tableValues="0 0.5 1"/>
        <feFuncG type="table" tableValues="0 0.5 1"/>
        <feFuncB type="table" tableValues="1 0.5 0"/>
      </feComponentTransfer>
    </filter>
    <!-- One primitive per filter: shift the graphic. -->
    <filter id="shift" x="-20%" y="-20%" width="140%" height="140%">
      <feOffset dx="14" dy="10"/>
    </filter>
  </defs>

  <!-- Channels remapped by feComponentTransfer on the left. -->
  <rect x="20" y="30" width="60" height="40" rx="6" fill="#7ED321"
        filter="url(#posterize)"/>

  <!-- Same shape (faint original, then offset copy) by feOffset on the right. -->
  <rect x="120" y="30" width="60" height="40" rx="6" fill="#4A90D9"
        opacity="0.25"/>
  <rect x="120" y="30" width="60" height="40" rx="6" fill="#4A90D9"
        filter="url(#shift)"/>
</svg>
    """.trimIndent()

/** "Morphology & convolve": `feMorphology` dilate and an `feConvolveMatrix` edge-detect kernel. */
internal val FILTER_MORPH_CONVOLVE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <defs>
    <!-- One primitive per filter: dilate fattens the strokes. -->
    <filter id="dilate" x="-20%" y="-20%" width="140%" height="140%">
      <feMorphology operator="dilate" radius="2"/>
    </filter>
    <!-- One primitive per filter: edge-detect kernel. -->
    <filter id="edges" x="-20%" y="-20%" width="140%" height="140%">
      <feConvolveMatrix order="3"
                        kernelMatrix="0 -1 0 -1 4 -1 0 -1 0"
                        divisor="1" bias="0" preserveAlpha="true"/>
    </filter>
  </defs>

  <!-- Thin star on the left, dilated thicker by feMorphology. -->
  <path d="M 50 18 L 59 40 L 82 40 L 63 54 L 70 78 L 50 63 L 30 78 L 37 54 L 18 40 L 41 40 Z"
        fill="none" stroke="#1B3A57" stroke-width="1.5"
        filter="url(#dilate)"/>

  <!-- Filled blob on the right, edge-detected by feConvolveMatrix. -->
  <circle cx="150" cy="50" r="32" fill="#F5A623"
          filter="url(#edges)"/>
</svg>
    """.trimIndent()
