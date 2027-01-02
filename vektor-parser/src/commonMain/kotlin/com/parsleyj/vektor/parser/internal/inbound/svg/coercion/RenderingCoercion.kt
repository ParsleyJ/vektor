package com.parsleyj.vektor.parser.internal.inbound.svg.coercion

import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.style.BlendMode
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.ImageRendering
import com.parsleyj.vektor.document.style.Isolation
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.ShapeRendering
import com.parsleyj.vektor.document.style.Visibility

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

internal const val ACCUMULATE_KEYWORD: String = "accumulate"
private const val NEW_BACKDROP_KEYWORD: String = "new"
private const val REGION_COMPONENT_COUNT: Int = 4
private const val REGION_X_INDEX: Int = 1
private const val REGION_Y_INDEX: Int = 2
private const val REGION_WIDTH_INDEX: Int = 3
private const val REGION_HEIGHT_INDEX: Int = 4

/**
 * Parse the `new` forms of `enable-background` to [EnableBackground.New].
 *
 * Grammar (SVG 1.1 §14.4, keyword case-insensitive): `new` | `new <x> <y>
 * <width> <height>` — all four region components or none, with width and
 * height > 0 and every component a finite number. The `accumulate` keyword
 * is NOT read here: the style handler owns it as its clearing keyword,
 * unsetting the property without a warning (unset resolves to
 * [EnableBackground.Accumulate] at the resolved boundary, which is what
 * `accumulate` means). Blank input, `inherit`, or anything that does not
 * match the `new` grammar → `null`; the caller reports the value
 * unreadable and leaves the property unset.
 *
 * The region components are plain user-space numbers, read with the SVG
 * `<number>` grammar ([parseSvgFloat]) — a Kotlin-style suffix (`1f`), a
 * hex float or `NaN` is not a number and falls back with a warning.
 */
internal fun parseSvgEnableBackground(raw: String): EnableBackground? {
    val tokens = raw.trim().split(' ', '\t', '\n', '\r', '\u000C').filter { token -> token.isNotEmpty() }
    if (tokens.isEmpty()) {
        return null
    }
    if (tokens.first().lowercase() != NEW_BACKDROP_KEYWORD) {
        return null
    }
    return parseNewBackdrop(tokens = tokens)
}

/** The `new` form of [parseSvgEnableBackground]: bare, or with its four region components. */
private fun parseNewBackdrop(tokens: List<String>): EnableBackground? {
    if (tokens.size == 1) {
        return EnableBackground.New(region = null)
    }
    if (tokens.size != REGION_COMPONENT_COUNT + 1) {
        return null
    }
    val x = parseSvgFloat(raw = tokens[REGION_X_INDEX])
    val y = parseSvgFloat(raw = tokens[REGION_Y_INDEX])
    val width = parseSvgFloat(raw = tokens[REGION_WIDTH_INDEX])
    val height = parseSvgFloat(raw = tokens[REGION_HEIGHT_INDEX])
    if (x == null || y == null || width == null || height == null) {
        return null
    }
    if (x.isFinite() && y.isFinite() && width.isFinite() && height.isFinite() && width > 0f && height > 0f) {
        return EnableBackground.New(region = Rect(x = x, y = y, width = width, height = height))
    }
    return null
}
