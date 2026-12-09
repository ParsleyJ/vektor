package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "CSS & conditional" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "CSS style cascade": type, class and id selectors plus fill inheritance. */
internal val CSS_STYLE_SVG: String =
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

/** "Conditional switch": first passing `<switch>` child wins; `systemLanguage` picks the "en" branch. */
internal val SWITCH_SVG: String =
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
