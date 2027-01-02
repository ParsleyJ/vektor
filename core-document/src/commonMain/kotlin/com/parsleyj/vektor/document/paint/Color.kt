package com.parsleyj.vektor.document.paint

import com.parsleyj.vektor.document.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.document.internal.domain.HEX_COLOR_PREFIX
import com.parsleyj.vektor.document.internal.domain.RGBA_FUNCTION_PREFIX
import com.parsleyj.vektor.document.internal.domain.RGB_FUNCTION_PREFIX
import com.parsleyj.vektor.document.paint.internal.inbound.CssNamedColors
import com.parsleyj.vektor.document.paint.internal.inbound.parseHex
import com.parsleyj.vektor.document.paint.internal.inbound.parseHsl
import com.parsleyj.vektor.document.paint.internal.inbound.parseRgb

private const val HSL_FUNCTION_PREFIX: String = "hsl("
private const val HSLA_FUNCTION_PREFIX: String = "hsla("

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
         * Parse a CSS color string.
         *
         * Accepts: `#rgb`, `#rgba`, `#rrggbb`, `#rrggbbaa`; `rgb(...)`
         * with number (`0..255`) or percent (`0%..100%`) channels and
         * `hsl(...)`, both as `a, b, c`, `a, b, c, alpha`, `a b c` or
         * `a b c / alpha`; `rgba(...)` and `hsla(...)`, which mean the
         * same as those two; CSS named colors (including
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
            if (trimmed.equals(other = CURRENT_COLOR_KEYWORD, ignoreCase = true)) {
                return CurrentColor
            }
            if (trimmed.startsWith(prefix = HEX_COLOR_PREFIX)) {
                return parseHex(s = trimmed)
            }
            val lower = trimmed.lowercase()
            if (lower.startsWith(prefix = RGB_FUNCTION_PREFIX) || lower.startsWith(prefix = RGBA_FUNCTION_PREFIX)) {
                return parseRgb(s = lower)
            }
            if (lower.startsWith(prefix = HSL_FUNCTION_PREFIX) || lower.startsWith(prefix = HSLA_FUNCTION_PREFIX)) {
                return parseHsl(s = lower)
            }
            return CssNamedColors.all[lower]
        }
    }
}
