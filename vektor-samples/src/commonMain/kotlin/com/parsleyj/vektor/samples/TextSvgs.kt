package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Text" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Text & tspan": `text-anchor` start/middle/end and a `<tspan>` with its own dx/dy/fill. */
internal val TEXT_BASIC_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <line x1="100" y1="6" x2="100" y2="78" stroke="#B0B0B0" stroke-width="1"/>
  <text x="100" y="24" font-family="sans-serif" font-size="14" text-anchor="start" fill="#4A90D9">start</text>
  <text x="100" y="46" font-family="sans-serif" font-size="14" text-anchor="middle" fill="#F5A623">middle</text>
  <text x="100" y="68" font-family="sans-serif" font-size="14" text-anchor="end" fill="#7ED321">end</text>
  <text x="20" y="104" font-family="sans-serif" font-size="14" fill="#333333">run<tspan dx="6" dy="-6" fill="#D0021B">tspan</tspan></text>
</svg>
    """.trimIndent()

/** "Text on a path": a `<textPath>` flowing along a defs `<path>`. */
internal val TEXT_TEXTPATH_SVG: String =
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

/** "Decoration & spacing": `text-decoration` plus `letter-spacing` and `word-spacing`. */
internal val TEXT_DECORATION_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <text x="14" y="22" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="underline">underline</text>
  <text x="14" y="44" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="overline">overline</text>
  <text x="14" y="66" font-family="sans-serif" font-size="14" fill="#333333" text-decoration="line-through">line-through</text>
  <text x="14" y="88" font-family="sans-serif" font-size="14" fill="#4A90D9" letter-spacing="4">letter spacing</text>
  <text x="14" y="110" font-family="sans-serif" font-size="14" fill="#F5A623" word-spacing="12">wide word spacing</text>
</svg>
    """.trimIndent()

/** "Direction & bidi": `direction: rtl` and `unicode-bidi` against an ltr reference. */
internal val TEXT_DIRECTION_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <text x="14" y="34" font-family="sans-serif" font-size="14" fill="#333333" direction="ltr">ltr: 1 2 3 abc</text>
  <text x="14" y="68" font-family="sans-serif" font-size="14" fill="#4A90D9" direction="rtl" unicode-bidi="bidi-override">rtl: 1 2 3 abc</text>
  <text x="14" y="102" font-family="sans-serif" font-size="14" fill="#F5A623" direction="rtl" unicode-bidi="embed">rtl embed: 1 2 3 abc</text>
</svg>
    """.trimIndent()
