package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.paint.internal.CssNamedColors
import com.parsleyj.vektor.core.paint.internal.parseHex
import com.parsleyj.vektor.core.paint.internal.parseHsl
import com.parsleyj.vektor.core.paint.internal.parseRgb

/**
 * A paint color, either an explicit RGBA quadruple or a deferred
 * reference to the surrounding element's `color` property.
 *
 * The deferred form ([CurrentColor]) is preserved through the model
 * so it can be resolved at the point where the inherited `color` is
 * actually known, rather than being baked to a wrong value at parse
 * time.
 */
public sealed interface Color {
    /**
     * A fully resolved color with components normalized to `[0, 1]`.
     *
     * Channels are stored as floats so colors can pass through
     * compositing math without quantising to 8-bit.
     *
     * @property r red channel in `[0, 1]`.
     * @property g green channel in `[0, 1]`.
     * @property b blue channel in `[0, 1]`.
     * @property a alpha channel in `[0, 1]`.
     */
    public data class Resolved(
        val r: Float,
        val g: Float,
        val b: Float,
        val a: Float,
    ) : Color

    /**
     * Sentinel for CSS `currentColor` — resolution is deferred to the
     * caller who knows the surrounding element's inherited `color`.
     */
    public data object CurrentColor : Color

    /** Color parsing entry point ([parse]). */
    public companion object {
        /**
         * Parse a CSS Level 3 color string.
         *
         * Accepts: `#rgb`, `#rgba`, `#rrggbb`, `#rrggbbaa`; `rgb(...)`
         * and `rgba(...)` with either integer (`0..255`) or percent
         * (`0%..100%`) channels; `hsl(...)` and `hsla(...)` in both
         * comma and space-separated forms; CSS named colors (including
         * `rebeccapurple` and `transparent`); and the `currentColor`
         * keyword (returns [CurrentColor]). Surrounding whitespace is
         * tolerated; keyword matching is case-insensitive.
         *
         * Returns `null` for any input that does not parse cleanly,
         * rather than throwing.
         */
        public fun parse(input: String): Color? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) {
                return null
            }
            if (trimmed.equals("currentColor", ignoreCase = true)) {
                return CurrentColor
            }
            if (trimmed.startsWith("#")) {
                return parseHex(trimmed)
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith("rgba(")) {
                return parseRgb(lower, alpha = true)
            }
            if (lower.startsWith("rgb(")) {
                return parseRgb(lower, alpha = false)
            }
            if (lower.startsWith("hsla(")) {
                return parseHsl(lower, alpha = true)
            }
            if (lower.startsWith("hsl(")) {
                return parseHsl(lower, alpha = false)
            }
            return CssNamedColors.all[lower]
        }
    }
}
