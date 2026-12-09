package com.parsleyj.vektor.samples

/*
 * Raw SVG source for the "Getting started" catalog entries ([SvgExample.svg]
 * payloads wired up in [Catalog]).
 *
 * Embedded as Kotlin string constants rather than `composeResources` files
 * because the experimental `com.android.kotlin.multiplatform.library` plugin
 * does not package `commonMain/composeResources` into the Android APK (the
 * runtime lookup crashed with `MissingResourceException`). Inline strings
 * render identically on every target and keep the "Show source" panel exact.
 */

/** "Welcome": rounded rect, circle and a text label — the source → parse → render pipeline end to end. */
internal val WELCOME_SVG: String =
    """
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 120">
  <rect x="4" y="4" width="192" height="112" rx="14" fill="#4A90D9"/>
  <circle cx="48" cy="60" r="28" fill="#F5A623"/>
  <text x="110" y="68" font-family="sans-serif" font-size="26" font-weight="bold" fill="#FFFFFF">VeKTor</text>
</svg>
    """.trimIndent()
