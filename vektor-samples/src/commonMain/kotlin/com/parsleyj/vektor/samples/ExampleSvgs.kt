package com.parsleyj.vektor.samples

/**
 * The raw SVG source for every file-backed catalog entry, embedded as Kotlin
 * string constants.
 *
 * These were previously `.svg` files under `commonMain/composeResources` loaded
 * at runtime through Compose resources. They are inlined here because the
 * experimental `com.android.kotlin.multiplatform.library` plugin does not
 * package `commonMain/composeResources` into the Android APK, so the runtime
 * lookup crashed with `MissingResourceException` on Android. Embedding the
 * source as strings makes every entry render identically on all targets and
 * keeps the "Show source" panel exact.
 *
 * Each constant mirrors one former file: e.g. `welcome.svg` → [WELCOME_SVG].
 * The content is byte-for-byte the original SVG, so both rendering and the
 * raw-source view are unchanged.
 */

internal val A11Y_SVG =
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

internal val BLEND_MODE_SVG =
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
    <circle cx="36" cy="42" r="26" fill="#D0021B" mix-blend-mode="multiply"/>
    <circle cx="62" cy="42" r="26" fill="#7ED321" mix-blend-mode="screen"/>
    <circle cx="49" cy="68" r="26" fill="#9013FE" mix-blend-mode="overlay"/>
  </g>
  <g isolation="isolate">
    <circle cx="138" cy="42" r="26" fill="#D0021B" mix-blend-mode="multiply"/>
    <circle cx="164" cy="42" r="26" fill="#7ED321" mix-blend-mode="screen"/>
    <circle cx="151" cy="68" r="26" fill="#9013FE" mix-blend-mode="overlay"/>
  </g>
</svg>
    """.trimIndent()

internal val CLIP_PATH_SVG =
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

internal val CSS_STYLE_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 110">
  <defs>
    <style>
      /* TYPE selector: every rect starts steel blue. */
      rect { fill: #4A90D9; }
      /* CLASS selector: beats the type rule, so .accent rects turn orange. */
      .accent { fill: #F5A623; stroke: #1B3A57; stroke-width: 2; }
      /* ID selector: most specific, so #hero wins even over .accent. */
      #hero { fill: #7ED321; }
    </style>
  </defs>

  <!-- type only: stays steel blue -->
  <rect x="10" y="14" width="34" height="34"/>
  <!-- type + class: class wins, so orange with a dark outline -->
  <rect class="accent" x="54" y="14" width="34" height="34"/>
  <!-- type + class + id: id wins, so green (not orange, not blue) -->
  <rect id="hero" class="accent" x="98" y="14" width="34" height="34"/>

  <!-- inheritance: the child text has no fill of its own and picks up
       the dark blue fill set on its parent <g>. -->
  <g fill="#1B3A57" font-family="sans-serif" font-size="9">
    <text x="10" y="68">inherits fill from parent g</text>
    <text x="10" y="84">type rect: blue</text>
    <text x="10" y="96">.accent: orange (class &gt; type)</text>
    <text x="98" y="96">#hero: green (id &gt; class)</text>
  </g>
</svg>
    """.trimIndent()

internal val FILTER_BLUR_SVG =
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

internal val FILTER_COLORMATRIX_SVG =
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

internal val FILTER_COMPONENT_OFFSET_SVG =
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

internal val FILTER_DROPSHADOW_SVG =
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

  <!-- Same rect lifted off the page by feDropShadow on the right. -->
  <rect x="120" y="30" width="60" height="40" rx="8" fill="#F5A623"
        filter="url(#shadow)"/>
</svg>
    """.trimIndent()

internal val FILTER_MORPH_CONVOLVE_SVG =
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

internal val FONT_BASELINE_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 130">
  <text x="10" y="40" font-family="sans-serif" font-size="22" fill="#333333">H<tspan baseline-shift="sub">2</tspan>O</text>
  <text x="10" y="80" font-family="serif" font-size="22" fill="#4A90D9">x<tspan baseline-shift="super">2</tspan> + y<tspan baseline-shift="super">2</tspan></text>
  <text x="10" y="116" font-family="sans-serif" font-size="16" fill="#7ED321">a<tspan baseline-shift="sub">n</tspan> = a<tspan baseline-shift="super">n</tspan></text>
</svg>
    """.trimIndent()

internal val FONT_PROPERTIES_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 130">
  <text x="10" y="16" font-family="serif" font-size="14" fill="#333333">serif family</text>
  <text x="10" y="32" font-family="sans-serif" font-size="14" fill="#333333">sans-serif family</text>
  <text x="10" y="48" font-family="monospace" font-size="14" fill="#333333">monospace family</text>
  <text x="10" y="66" font-family="sans-serif" font-size="20" fill="#4A90D9">big</text>
  <text x="60" y="66" font-family="sans-serif" font-size="11" fill="#4A90D9">small</text>
  <text x="10" y="82" font-family="sans-serif" font-size="14" font-weight="bold" fill="#F5A623">bold weight</text>
  <text x="10" y="98" font-family="serif" font-size="14" font-style="italic" fill="#7ED321">italic style</text>
  <text x="10" y="114" font-family="serif" font-size="14" font-variant="small-caps" fill="#D0021B">small-caps</text>
  <text x="110" y="114" font-family="sans-serif" font-size="11" font-stretch="condensed" font-kerning="normal" fill="#9013FE">stretch + kerning</text>
</svg>
    """.trimIndent()

internal val GRADIENT_LINEAR_SVG =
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

internal val GRADIENT_RADIAL_SVG =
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

internal val IMAGE_SVG =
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

internal val MARKERS_SVG =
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

internal val MASK_ALPHA_SVG =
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

internal val MASK_LUMINANCE_SVG =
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

internal val OPACITY_SVG =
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

internal val PAINT_FILL_SVG =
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

internal val PAINT_FILLRULE_SVG =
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

internal val PAINT_PAINTORDER_SVG =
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

internal val PATTERN_TILE_SVG =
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

internal val SHAPES_BASIC_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <circle cx="30" cy="30" r="22" fill="#4A90D9"/>
  <ellipse cx="100" cy="30" rx="34" ry="20" fill="#F5A623"/>
  <line x1="14" y1="70" x2="70" y2="70" stroke="#D0021B" stroke-width="4"/>
  <polyline points="86,80 104,60 122,80 140,60" fill="none" stroke="#7ED321" stroke-width="4"/>
  <polygon points="170,58 188,72 181,92 159,92 152,72" fill="#9013FE"/>
</svg>
    """.trimIndent()

internal val SHAPES_PATH_SVG =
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

internal val SHAPES_RECT_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <rect x="12" y="20" width="48" height="60" fill="#4A90D9"/>
  <rect x="76" y="20" width="48" height="60" rx="14" ry="14" fill="#7ED321"/>
  <rect x="140" y="20" width="48" height="60" fill="none" stroke="#D0021B" stroke-width="4"/>
</svg>
    """.trimIndent()

internal val STROKE_CAPS_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <line x1="40" y1="25" x2="160" y2="25" stroke="#4A90D9" stroke-width="14" stroke-linecap="butt"/>
  <line x1="40" y1="50" x2="160" y2="50" stroke="#F5A623" stroke-width="14" stroke-linecap="round"/>
  <line x1="40" y1="75" x2="160" y2="75" stroke="#7ED321" stroke-width="14" stroke-linecap="square"/>
  <line x1="40" y1="10" x2="40" y2="90" stroke="#333333" stroke-width="1"/>
  <line x1="160" y1="10" x2="160" y2="90" stroke="#333333" stroke-width="1"/>
</svg>
    """.trimIndent()

internal val STROKE_DASH_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <line x1="20" y1="20" x2="180" y2="20" stroke="#4A90D9" stroke-width="6" stroke-dasharray="8 4"/>
  <line x1="20" y1="40" x2="180" y2="40" stroke="#F5A623" stroke-width="6" stroke-dasharray="2 6"/>
  <line x1="20" y1="60" x2="180" y2="60" stroke="#7ED321" stroke-width="6" stroke-dasharray="12 4 2 4"/>
  <line x1="20" y1="80" x2="180" y2="80" stroke="#D0021B" stroke-width="6" stroke-dasharray="8 4" stroke-dashoffset="6"/>
</svg>
    """.trimIndent()

internal val STROKE_JOINS_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 100">
  <polyline points="20,75 40,25 60,75" fill="none" stroke="#4A90D9" stroke-width="12" stroke-linejoin="miter"/>
  <polyline points="80,75 100,25 120,75" fill="none" stroke="#F5A623" stroke-width="12" stroke-linejoin="round"/>
  <polyline points="140,75 160,25 180,75" fill="none" stroke="#7ED321" stroke-width="12" stroke-linejoin="bevel"/>
  <polyline points="30,95 36,80 42,95" fill="none" stroke="#D0021B" stroke-width="10" stroke-linejoin="miter" stroke-miterlimit="1.5"/>
</svg>
    """.trimIndent()

internal val STRUCT_DISPLAY_VISIBILITY_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <!-- Top row: the middle square has display="none". It is removed entirely,
       so nothing is drawn and no space is reserved where it sat. -->
  <text x="10" y="22" font-family="sans-serif" font-size="9" fill="#1B3A57">display="none"</text>
  <rect x="10" y="30" width="30" height="30" fill="#4A90D9"/>
  <rect x="50" y="30" width="30" height="30" fill="#4A90D9" display="none"/>
  <rect x="90" y="30" width="30" height="30" fill="#4A90D9"/>
  <rect x="130" y="30" width="30" height="30" fill="#4A90D9"/>

  <!-- Bottom row: the middle square has visibility="hidden". It is not painted,
       but it still occupies its slot, so a visible gap remains between 1 and 3. -->
  <text x="10" y="84" font-family="sans-serif" font-size="9" fill="#1B3A57">visibility="hidden"</text>
  <rect x="10" y="90" width="30" height="30" fill="#F5A623"/>
  <rect x="50" y="90" width="30" height="30" fill="#F5A623" visibility="hidden"/>
  <rect x="90" y="90" width="30" height="30" fill="#F5A623"/>
  <rect x="130" y="90" width="30" height="30" fill="#F5A623"/>
</svg>
    """.trimIndent()

internal val STRUCT_TRANSFORM_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <defs>
    <!-- The same small arrow-ish quad, reused under each transform. -->
    <polygon id="tile" points="0,0 18,0 18,12 0,12" fill="#4A90D9"/>
  </defs>

  <!-- Faint reference copies (untransformed) sit under each labelled cell. -->

  <!-- translate: shifted right and down. -->
  <g transform="translate(8 18)">
    <use href="#tile"/>
  </g>
  <text x="8" y="44" font-family="sans-serif" font-size="8" fill="#1B3A57">translate</text>

  <!-- scale: enlarged from the origin. -->
  <g transform="translate(70 14) scale(1.6)">
    <use href="#tile"/>
  </g>
  <text x="70" y="44" font-family="sans-serif" font-size="8" fill="#1B3A57">scale 1.6</text>

  <!-- rotate about an explicit centre (transform-origin is modelled but not
       yet honoured in rendering, so we pass cx/cy directly). -->
  <g transform="translate(140 14) rotate(30 9 6)">
    <use href="#tile" fill="#F5A623"/>
  </g>
  <text x="140" y="44" font-family="sans-serif" font-size="8" fill="#1B3A57">rotate 30</text>

  <!-- skewX: slants horizontally. -->
  <g transform="translate(8 64) skewX(25)">
    <use href="#tile" fill="#7ED321"/>
  </g>
  <text x="8" y="100" font-family="sans-serif" font-size="8" fill="#1B3A57">skewX 25</text>

  <!-- skewY: slants vertically. -->
  <g transform="translate(70 60) skewY(20)">
    <use href="#tile" fill="#7ED321"/>
  </g>
  <text x="70" y="100" font-family="sans-serif" font-size="8" fill="#1B3A57">skewY 20</text>

  <!-- matrix: a combined scale+shear+translate in one go. -->
  <g transform="translate(140 60) matrix(1 0.3 0.3 1 0 0)">
    <use href="#tile" fill="#9013FE"/>
  </g>
  <text x="140" y="100" font-family="sans-serif" font-size="8" fill="#1B3A57">matrix</text>
</svg>
    """.trimIndent()

internal val STRUCT_USE_SYMBOL_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <defs>
    <!-- A star symbol, defined once, instantiated several times via <use>. -->
    <symbol id="star" viewBox="0 0 20 20">
      <polygon points="10,1 13,7 19,8 15,13 16,19 10,16 4,19 5,13 1,8 7,7"
               fill="#F5A623"/>
    </symbol>
    <!-- A plain defs shape (no viewBox) reused by reference. -->
    <circle id="dot" cx="0" cy="0" r="5" fill="#4A90D9"/>
  </defs>

  <!-- One symbol, three sizes/positions through <use x y width height>. -->
  <use href="#star" x="10" y="10" width="20" height="20"/>
  <use href="#star" x="44" y="6" width="36" height="36"/>
  <use href="#star" x="96" y="14" width="14" height="14"/>

  <!-- The plain <defs> circle reused via <use x y>, same fill each time. -->
  <use href="#dot" x="30" y="80"/>
  <use href="#dot" x="60" y="95"/>
  <use href="#dot" x="90" y="80"/>

  <text x="130" y="40" font-family="sans-serif" font-size="9" fill="#1B3A57">symbol +</text>
  <text x="130" y="52" font-family="sans-serif" font-size="9" fill="#1B3A57">use x3</text>
  <text x="130" y="90" font-family="sans-serif" font-size="9" fill="#1B3A57">defs shape</text>
  <text x="130" y="102" font-family="sans-serif" font-size="9" fill="#1B3A57">reused</text>
</svg>
    """.trimIndent()

internal val STRUCT_VIEWBOX_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <defs>
    <!-- A recognizable 100x100 picture: blue disc with an orange ring. -->
    <symbol id="face" viewBox="0 0 100 100">
      <rect x="0" y="0" width="100" height="100" fill="#DCE7F2"/>
      <circle cx="50" cy="50" r="40" fill="#4A90D9"/>
      <circle cx="50" cy="50" r="40" fill="none" stroke="#F5A623" stroke-width="8"/>
    </symbol>
  </defs>

  <!-- Each <use> drops the same square symbol into a wide, non-square box.
       The preserveAspectRatio on the <use> decides how it fits. -->

  <!-- meet: whole content fits, letterboxed inside the wide box. -->
  <use href="#face" x="10" y="14" width="50" height="80" preserveAspectRatio="xMidYMid meet"/>
  <rect x="10" y="14" width="50" height="80" fill="none" stroke="#1B3A57" stroke-width="1"/>
  <text x="10" y="108" font-family="sans-serif" font-size="8" fill="#1B3A57">xMidYMid meet</text>

  <!-- slice: fills the box and crops the overflow. -->
  <use href="#face" x="75" y="14" width="50" height="80" preserveAspectRatio="xMidYMid slice"/>
  <rect x="75" y="14" width="50" height="80" fill="none" stroke="#1B3A57" stroke-width="1"/>
  <text x="75" y="108" font-family="sans-serif" font-size="8" fill="#1B3A57">xMidYMid slice</text>

  <!-- meet again, but aligned top-left instead of centered. -->
  <use href="#face" x="140" y="14" width="50" height="80" preserveAspectRatio="xMinYMin meet"/>
  <rect x="140" y="14" width="50" height="80" fill="none" stroke="#1B3A57" stroke-width="1"/>
  <text x="140" y="108" font-family="sans-serif" font-size="8" fill="#1B3A57">xMinYMin meet</text>
</svg>
    """.trimIndent()

internal val SWITCH_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 110">
  <!-- A <switch> renders the FIRST child whose conditions all pass. The first
       child here asks for an extension VeKTor does not support, so it is
       skipped; the second child has no test and renders as the fallback. -->
  <text x="10" y="16" font-family="sans-serif" font-size="9" fill="#1B3A57">switch: first test fails, fallback wins</text>
  <switch>
    <!-- skipped: requiredExtensions is unsupported, so this branch fails -->
    <g requiredExtensions="http://example.org/not-supported">
      <rect x="10" y="26" width="80" height="34" fill="#D0021B"/>
      <text x="14" y="47" font-family="sans-serif" font-size="9" fill="#FFFFFF">unsupported branch</text>
    </g>
    <!-- fallback: no test, so this branch renders (green check) -->
    <g>
      <rect x="10" y="26" width="80" height="34" fill="#7ED321"/>
      <path d="M20 43 L26 50 L40 33" fill="none" stroke="#1B3A57" stroke-width="3"
        stroke-linecap="round" stroke-linejoin="round"/>
      <text x="46" y="47" font-family="sans-serif" font-size="9" fill="#1B3A57">fallback</text>
    </g>
  </switch>

  <!-- A second <switch> selects by systemLanguage. The parser default is "en",
       so the "en" branch passes first and the "fr" branch is skipped. -->
  <text x="10" y="78" font-family="sans-serif" font-size="9" fill="#1B3A57">switch: systemLanguage picks "en"</text>
  <switch>
    <text systemLanguage="fr" x="10" y="98" font-family="sans-serif" font-size="11" fill="#D0021B">Bonjour</text>
    <text systemLanguage="en" x="10" y="98" font-family="sans-serif" font-size="11" fill="#7ED321">Hello</text>
    <text x="10" y="98" font-family="sans-serif" font-size="11" fill="#1B3A57">fallback</text>
  </switch>
</svg>
    """.trimIndent()

internal val TEXT_BASIC_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <line x1="100" y1="6" x2="100" y2="78" stroke="#B0B0B0" stroke-width="1"/>
  <text x="100" y="24" font-family="sans-serif" font-size="14" text-anchor="start" fill="#4A90D9">start</text>
  <text x="100" y="46" font-family="sans-serif" font-size="14" text-anchor="middle" fill="#F5A623">middle</text>
  <text x="100" y="68" font-family="sans-serif" font-size="14" text-anchor="end" fill="#7ED321">end</text>
  <text x="20" y="104" font-family="sans-serif" font-size="14" fill="#333333">run<tspan dx="6" dy="-6" fill="#D0021B">tspan</tspan></text>
</svg>
    """.trimIndent()

internal val TEXT_DECORATION_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <text x="14" y="22" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="underline">underline</text>
  <text x="14" y="44" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="overline">overline</text>
  <text x="14" y="66" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="line-through">line-through</text>
  <text x="14" y="88" font-family="sans-serif" font-size="14" fill="#4A90D9" letter-spacing="4">letter spacing</text>
  <text x="14" y="110" font-family="sans-serif" font-size="14" fill="#F5A623" word-spacing="12">wide word spacing</text>
</svg>
    """.trimIndent()

internal val TEXT_DIRECTION_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <text x="14" y="34" font-family="sans-serif" font-size="14" fill="#333333" direction="ltr">ltr: 1 2 3 abc</text>
  <text x="14" y="68" font-family="sans-serif" font-size="14" fill="#4A90D9" direction="rtl" unicode-bidi="bidi-override">rtl: 1 2 3 abc</text>
  <text x="14" y="102" font-family="sans-serif" font-size="14" fill="#F5A623" direction="rtl" unicode-bidi="embed">rtl embed: 1 2 3 abc</text>
</svg>
    """.trimIndent()

internal val TEXT_TEXTPATH_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <defs>
    <path id="curve" d="M 16 80 Q 60 20, 100 60 T 184 50"/>
  </defs>
  <use href="#curve" fill="none" stroke="#B0B0B0" stroke-width="1"/>
  <text font-family="sans-serif" font-size="14" fill="#4A90D9">
    <textPath href="#curve">flowing along the curve</textPath>
  </text>
</svg>
    """.trimIndent()

internal val TINY_PAINT_SVG =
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

internal val WELCOME_SVG =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <rect x="4" y="4" width="192" height="112" rx="14" fill="#4A90D9"/>
  <circle cx="48" cy="60" r="28" fill="#F5A623"/>
  <text x="110" y="68" font-family="sans-serif" font-size="26" font-weight="bold" fill="#FFFFFF">VeKTor</text>
</svg>
    """.trimIndent()
