package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Structure & viewport" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Use, symbol & defs": one `<symbol>` instantiated at several sizes plus a reused defs shape. */
internal val STRUCT_USE_SYMBOL_SVG: String =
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

/** "viewBox & preserveAspectRatio": `meet` vs `slice` vs `xMinYMin` fitting a square symbol into wide boxes. */
internal val STRUCT_VIEWBOX_SVG: String =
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

/** "Transforms": translate, scale, rotate, skewX, skewY and matrix on copies of one shape. */
internal val STRUCT_TRANSFORM_SVG: String =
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

/** "Display vs visibility": `display="none"` removes, `visibility="hidden"` leaves a gap. */
internal val STRUCT_DISPLAY_VISIBILITY_SVG: String =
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

/** "Slot z-order": the circle follows the slot-target rect in document order. */
internal val SLOT_Z_ORDER_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <rect x="0" y="0" width="200" height="120" fill="#EDEDF2"/>
  <rect id="slot-target" x="20" y="30" width="110" height="50" fill="#3373D9"/>
  <circle cx="130" cy="55" r="38" fill="#E6404D" fill-opacity="0.55"/>
  <text x="100" y="110" font-family="sans-serif" font-size="8" text-anchor="middle" fill="#333333">circle comes after the rect in the document</text>
</svg>
    """.trimIndent()
