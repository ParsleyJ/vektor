package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Fonts" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Font family, size, weight, style": generic families plus weight/style/variant/stretch/kerning. */
internal val FONT_PROPERTIES_SVG: String =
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

/** "Baseline shift": `baseline-shift` super and sub for exponents and subscripts. */
internal val FONT_BASELINE_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 130">
  <text x="10" y="40" font-family="sans-serif" font-size="22" fill="#333333">H<tspan baseline-shift="sub">2</tspan>O</text>
  <text x="10" y="80" font-family="serif" font-size="22" fill="#4A90D9">x<tspan baseline-shift="super">2</tspan> + y<tspan baseline-shift="super">2</tspan></text>
  <text x="10" y="116" font-family="sans-serif" font-size="16" fill="#7ED321">a<tspan baseline-shift="sub">n</tspan> = a<tspan baseline-shift="super">n</tspan></text>
</svg>
    """.trimIndent()
