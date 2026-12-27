package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ColorInterpolation
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Visibility

// Rendering-behaviour coercers (split from AttributeCoercion.kt):
// display, visibility, overflow, rendering hints, blending, isolation.

/**
 * Parse a `display` keyword to [Display].
 *
 * - `"none"` (case-insensitive) → [Display.None].
 * - Any other non-blank keyword → [Display.Inline] (permissive: unknown
 *   box-generating keywords render rather than disappear).
 * - Blank input → `null`; the caller leaves the attribute unset.
 */
internal fun parseSvgDisplay(raw: String): Display? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "none" -> Display.None
        else -> Display.Inline
    }
}

/**
 * Parse a `visibility` keyword to [Visibility].
 *
 * - `"visible"` → [Visibility.Visible].
 * - `"hidden"` or `"collapse"` → [Visibility.Hidden] (`collapse` behaves
 *   identically to `hidden` for non-row/column elements per the SVG spec).
 * - Blank input → `null`; the caller leaves the attribute unset so it
 *   inherits from the cascade.
 * - Any other unrecognised keyword → `null`; the caller warns and leaves
 *   the attribute unset.
 *
 * **Stricter than [parseSvgDisplay]:** unknown keywords return `null` here
 * (unset/inherit), whereas [parseSvgDisplay] maps unknown keywords to
 * [Display.Inline] (permissive). Silently promoting an unrecognised
 * visibility keyword to [Visibility.Visible] would incorrectly paint
 * elements the author intended to suppress.
 */
internal fun parseSvgVisibility(raw: String): Visibility? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "visible" -> Visibility.Visible
        "hidden", "collapse" -> Visibility.Hidden
        else -> null
    }
}

/**
 * Parse an `overflow` keyword to [Overflow].
 *
 * Keyword mapping (case-insensitive, SVG/CSS):
 * - `visible` → [Overflow.VISIBLE]
 * - `hidden` → [Overflow.HIDDEN]
 * - `scroll` → [Overflow.SCROLL]
 * - `auto` → [Overflow.AUTO]
 * - blank, `inherit`, or any unrecognised keyword → `null`; the caller leaves
 *   the attribute unset so the resolved boundary defaults it to [Overflow.HIDDEN]
 *   (the viewport clip).
 */
internal fun parseSvgOverflow(raw: String): Overflow? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "visible" -> Overflow.VISIBLE
        "hidden" -> Overflow.HIDDEN
        "scroll" -> Overflow.SCROLL
        "auto" -> Overflow.AUTO
        else -> null
    }
}

/** The property that says in which colour space a gradient mixes its colours. */
internal const val COLOR_INTERPOLATION_PROPERTY: String = "color-interpolation"
private const val SRGB_KEYWORD: String = "srgb"
private const val LINEAR_RGB_KEYWORD: String = "linearrgb"

/**
 * Parse a `color-interpolation` keyword to [ColorInterpolation]. `auto` leaves the choice
 * to the program, which is sRGB here. `null` when the keyword is unknown.
 */
internal fun parseSvgColorInterpolation(raw: String): ColorInterpolation? =
    when (raw.trim().lowercase()) {
        AUTO_KEYWORD, SRGB_KEYWORD -> ColorInterpolation.SRGB
        LINEAR_RGB_KEYWORD -> ColorInterpolation.LINEAR_RGB
        else -> null
    }

/**
 * Parse an `image-rendering` keyword to [ImageRendering].
 *
 * Keyword mapping per SVG2 / CSS Image Rendering (case-insensitive):
 * - `auto`, `optimizeQuality`, `smooth`, `high-quality` → [ImageRendering.Smooth]
 * - `optimizeSpeed`, `crisp-edges`, `pixelated` → [ImageRendering.Pixelated]
 * - blank or unrecognised → `null`; the caller leaves the attribute unset so
 *   it inherits from the cascade.
 */
internal fun parseSvgImageRendering(raw: String): ImageRendering? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "auto", "optimizequality", "smooth", "high-quality" -> ImageRendering.Smooth
        "optimizespeed", "crisp-edges", "pixelated" -> ImageRendering.Pixelated
        else -> null
    }
}

/**
 * Parse a `shape-rendering` keyword to [ShapeRendering].
 *
 * Keyword mapping per SVG2 / CSS Shape Rendering (case-insensitive):
 * - `auto`, `geometricPrecision` → [ShapeRendering.GeometricPrecision]
 * - `optimizeSpeed`, `crispEdges` → [ShapeRendering.CrispEdges]
 * - blank or unrecognised → `null`; the caller leaves the attribute unset so
 *   it inherits from the cascade.
 */
internal fun parseSvgShapeRendering(raw: String): ShapeRendering? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "auto", "geometricprecision" -> ShapeRendering.GeometricPrecision
        "optimizespeed", "crispedges" -> ShapeRendering.CrispEdges
        else -> null
    }
}

/**
 * Parse a `mix-blend-mode` keyword to [BlendMode].
 *
 * `mix-blend-mode` is **CSS-only** — it reaches this coercer solely via the
 * `style=""`/CSS surface (the presentation-attribute loop skips it; see the
 * `cssOnly` handler registration in `StyleAttributeReader`).
 *
 * Intended grammar: one of the 16 CSS keywords, case-insensitive —
 * `normal | multiply | screen | overlay | darken | lighten | color-dodge |
 * color-burn | hard-light | soft-light | difference | exclusion | hue |
 * saturation | color | luminosity` (the four hyphenated keywords lower to
 * [BlendMode.ColorDodge]/[BlendMode.ColorBurn]/[BlendMode.HardLight]/
 * [BlendMode.SoftLight]). Blank, `inherit`, or any unrecognised keyword → `null`
 * (caller handles `inherit` before, and warns and ignores the value otherwise).
 *
 * @return the parsed [BlendMode], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgMixBlendMode(raw: String): BlendMode? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "normal" -> BlendMode.Normal
        "multiply" -> BlendMode.Multiply
        "screen" -> BlendMode.Screen
        "overlay" -> BlendMode.Overlay
        "darken" -> BlendMode.Darken
        "lighten" -> BlendMode.Lighten
        "color-dodge" -> BlendMode.ColorDodge
        "color-burn" -> BlendMode.ColorBurn
        "hard-light" -> BlendMode.HardLight
        "soft-light" -> BlendMode.SoftLight
        "difference" -> BlendMode.Difference
        "exclusion" -> BlendMode.Exclusion
        "hue" -> BlendMode.Hue
        "saturation" -> BlendMode.Saturation
        "color" -> BlendMode.Color
        "luminosity" -> BlendMode.Luminosity
        else -> null
    }
}

/**
 * Parse an `isolation` keyword to [Isolation].
 *
 * `isolation` is **CSS-only** — it reaches this coercer solely via the
 * `style=""`/CSS surface (the presentation-attribute loop skips it; see the
 * `cssOnly` handler registration in `StyleAttributeReader`).
 *
 * Intended grammar: `auto | isolate`, case-insensitive — `auto` →
 * [Isolation.AUTO], `isolate` → [Isolation.ISOLATE]. Blank, `inherit`, or any
 * unrecognised keyword → `null` (caller handles `inherit` before, and warns and
 * ignores the value otherwise).
 *
 * @return the parsed [Isolation], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgIsolation(raw: String): Isolation? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) {
        return null
    }
    return when (trimmed) {
        "auto" -> Isolation.AUTO
        "isolate" -> Isolation.ISOLATE
        else -> null
    }
}
