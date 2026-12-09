package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Tiny 1.2 & misc" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "solidColor, viewport-fill & non-scaling-stroke": the SVG Tiny 1.2 trio. */
internal val TINY_PAINT_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 110" viewport-fill="#FAFAFA" viewport-fill-opacity="1">
  <defs>
    <solidColor id="brand" solid-color="#4A90D9" solid-opacity="0.9"/>
  </defs>
  <text x="8" y="16" font-family="sans-serif" font-size="9" fill="#333333">solidColor paint + viewport-fill</text>
  <circle cx="40" cy="60" r="26" fill="url(#brand)"/>
  <text x="8" y="100" font-family="sans-serif" font-size="9" fill="#333333">scaling stroke</text>
  <text x="116" y="100" font-family="sans-serif" font-size="9" fill="#333333">non-scaling-stroke</text>
  <g transform="translate(96 28) scale(4)">
    <rect x="0" y="0" width="11" height="11" fill="none" stroke="#D0021B" stroke-width="1"/>
    <rect x="14" y="0" width="11" height="11" fill="none" stroke="#417505" stroke-width="1" vector-effect="non-scaling-stroke"/>
  </g>
</svg>
    """.trimIndent()

/** "Embedded image": a data-URI raster fitted `xMidYMid meet` vs stretched `none`. */
internal val IMAGE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 110">
  <text x="8" y="14" font-family="sans-serif" font-size="9" fill="#333333">xMidYMid meet</text>
  <text x="116" y="14" font-family="sans-serif" font-size="9" fill="#333333">none (stretched)</text>
  <rect x="8" y="22" width="80" height="70" fill="none" stroke="#999999" stroke-width="1"/>
  <image x="8" y="22" width="80" height="70" preserveAspectRatio="xMidYMid meet" image-rendering="pixelated"
    href="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="/>
  <rect x="116" y="22" width="80" height="70" fill="none" stroke="#999999" stroke-width="1"/>
  <image x="116" y="22" width="80" height="70" preserveAspectRatio="none" image-rendering="pixelated"
    href="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="/>
</svg>
    """.trimIndent()

/** "Title, desc & metadata": accessibility elements parsed (content description), not painted. */
internal val A11Y_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 110">
  <title>Sun icon</title>
  <desc>A yellow sun with eight rays, used as a brightness control.</desc>
  <metadata>
    <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:dc="http://purl.org/dc/elements/1.1/">
      <rdf:Description dc:title="Sun icon" dc:creator="VeKTor samples"/>
    </rdf:RDF>
  </metadata>
  <g stroke="#F5A623" stroke-width="4" stroke-linecap="round">
    <line x1="100" y1="20" x2="100" y2="32"/>
    <line x1="100" y1="78" x2="100" y2="90"/>
    <line x1="58" y1="55" x2="70" y2="55"/>
    <line x1="130" y1="55" x2="142" y2="55"/>
    <line x1="70" y1="25" x2="79" y2="34"/>
    <line x1="121" y1="76" x2="130" y2="85"/>
    <line x1="130" y1="25" x2="121" y2="34"/>
    <line x1="79" y1="76" x2="70" y2="85"/>
  </g>
  <circle cx="100" cy="55" r="18" fill="#F5A623"/>
</svg>
    """.trimIndent()
