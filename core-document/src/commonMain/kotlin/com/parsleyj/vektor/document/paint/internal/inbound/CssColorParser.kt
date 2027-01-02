/*
 * Internal CSS Level 3 color-literal parser backing Color.parse; not part of the public API.
 */
package com.parsleyj.vektor.document.paint.internal.inbound

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.document.paint.Color

private const val HEX_RADIX: Int = 16
private const val HEX_NIBBLE_BITS: Int = 4
private const val NIBBLE_TO_BYTE_SCALE: Int = 17
private const val HEX_LENGTH_RGB: Int = 3
private const val HEX_LENGTH_RGBA: Int = 4
private const val HEX_LENGTH_RRGGBB: Int = 6
private const val HEX_LENGTH_RRGGBBAA: Int = 8
private const val SHORT_HEX_ALPHA_INDEX: Int = 3
private const val HEX_GREEN_BYTE_START: Int = 2
private const val HEX_BLUE_BYTE_START: Int = 4
private const val HEX_ALPHA_BYTE_START: Int = 6
private const val CHANNEL_MAX: Float = 255f
private const val CHANNEL_COUNT: Int = 3
private const val DEGREES_PER_TURN: Float = 360f
private const val DEGREES_PER_HALF_TURN: Float = 180f
private const val DEGREES_PER_GRAD: Float = 0.9f
private const val ONE_THIRD: Float = 1f / 3f
private const val TWO_THIRDS: Float = 2f / 3f
private const val ONE_SIXTH: Float = 1f / 6f
private const val HUE_SECTORS: Float = 6f
private const val ANGLE_UNIT_DEG: String = "deg"
private const val ANGLE_UNIT_RAD: String = "rad"
private const val ANGLE_UNIT_TURN: String = "turn"
private const val ANGLE_UNIT_GRAD: String = "grad"
private const val PERCENT_SUFFIX: String = "%"
private const val NUMBER_CHARACTERS: String = "0123456789+-.eE"
private const val ARGUMENT_WHITESPACE_PATTERN: String = "\\s+"
private val ARGUMENT_WHITESPACE: Regex = Regex(pattern = ARGUMENT_WHITESPACE_PATTERN)

@InternalVektorApi
public fun parseHex(s: String): Color.Resolved? {
    val hex = s.substring(startIndex = 1)
    return when (hex.length) {
        HEX_LENGTH_RGB -> {
            val r = hexNibble(c = hex[0]) ?: return null
            val g = hexNibble(c = hex[1]) ?: return null
            val b = hexNibble(c = hex[2]) ?: return null
            Color.Resolved(
                r = (r * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                g = (g * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                b = (b * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                a = 1f,
            )
        }

        HEX_LENGTH_RGBA -> {
            val r = hexNibble(c = hex[0]) ?: return null
            val g = hexNibble(c = hex[1]) ?: return null
            val b = hexNibble(c = hex[2]) ?: return null
            val a = hexNibble(c = hex[SHORT_HEX_ALPHA_INDEX]) ?: return null
            Color.Resolved(
                r = (r * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                g = (g * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                b = (b * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                a = (a * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
            )
        }

        HEX_LENGTH_RRGGBB -> {
            val r = hexByte(hi = hex[0], lo = hex[1]) ?: return null
            val g = hexByteAt(hex = hex, start = HEX_GREEN_BYTE_START) ?: return null
            val b = hexByteAt(hex = hex, start = HEX_BLUE_BYTE_START) ?: return null
            Color.Resolved(r = r / CHANNEL_MAX, g = g / CHANNEL_MAX, b = b / CHANNEL_MAX, a = 1f)
        }

        HEX_LENGTH_RRGGBBAA -> {
            val r = hexByte(hi = hex[0], lo = hex[1]) ?: return null
            val g = hexByteAt(hex = hex, start = HEX_GREEN_BYTE_START) ?: return null
            val b = hexByteAt(hex = hex, start = HEX_BLUE_BYTE_START) ?: return null
            val a = hexByteAt(hex = hex, start = HEX_ALPHA_BYTE_START) ?: return null
            Color.Resolved(r = r / CHANNEL_MAX, g = g / CHANNEL_MAX, b = b / CHANNEL_MAX, a = a / CHANNEL_MAX)
        }

        else -> {
            null
        }
    }
}

private fun hexByteAt(
    hex: String,
    start: Int,
): Int? = hexByte(hi = hex[start], lo = hex[start + 1])

/** One hex digit (`0-9a-fA-F`) to its 0..15 value, or null. */
@InternalVektorApi
public fun hexNibble(c: Char): Int? = c.digitToIntOrNull(radix = HEX_RADIX)

/** A two-hex-digit byte ([hi] high nibble, [lo] low) to its 0..255 value, or null. */
@InternalVektorApi
public fun hexByte(
    hi: Char,
    lo: Char,
): Int? {
    val h = hexNibble(c = hi) ?: return null
    val l = hexNibble(c = lo) ?: return null
    return (h shl HEX_NIBBLE_BITS) or l
}

/** An `rgb()` or `rgba()`, which are the same. */
@InternalVektorApi
public fun parseRgb(s: String): Color.Resolved? {
    val args = parseColorArguments(s = s) ?: return null
    val percentages = args.channels.count { it.endsWith(suffix = PERCENT_SUFFIX) }
    if (args.hasCommas && percentages != 0 && percentages != CHANNEL_COUNT) {
        return null
    }
    val r = parseColorChannel(arg = args.channels[0]) ?: return null
    val g = parseColorChannel(arg = args.channels[1]) ?: return null
    val b = parseColorChannel(arg = args.channels[2]) ?: return null
    return Color.Resolved(r = r, g = g, b = b, a = args.alpha)
}

/** An `hsl()` or `hsla()`, which are the same. */
@InternalVektorApi
public fun parseHsl(s: String): Color.Resolved? {
    val args = parseColorArguments(s = s) ?: return null
    val hue = parseHue(arg = args.channels[0]) ?: return null
    val sat = parsePercent(arg = args.channels[1]) ?: return null
    val light = parsePercent(arg = args.channels[2]) ?: return null
    val rgb =
        hslToRgb(
            hueDeg = hue,
            sat = sat.coerceIn(minimumValue = 0f, maximumValue = 1f),
            light = light.coerceIn(minimumValue = 0f, maximumValue = 1f),
        )
    return Color.Resolved(r = rgb.red, g = rgb.green, b = rgb.blue, a = args.alpha)
}

/** The [CHANNEL_COUNT] channels of a color function as written, and its alpha. */
private class ColorArguments(
    val channels: List<String>,
    val alpha: Float,
    val hasCommas: Boolean,
)

/** The arguments of `f(a, b, c)`, `f(a, b, c, alpha)`, `f(a b c)` or `f(a b c / alpha)`; `null` for another form. */
private fun parseColorArguments(s: String): ColorArguments? {
    val open = s.indexOf(char = '(')
    val close = s.lastIndexOf(char = ')')
    if (open < 0 || close <= open) {
        return null
    }
    val inner = s.substring(startIndex = open + 1, endIndex = close)
    val hasCommas = ',' in inner
    val channels: List<String>
    val alphas: List<String>
    if (hasCommas) {
        val parts = inner.split(',').map { it.trim() }
        channels = parts.take(n = CHANNEL_COUNT)
        alphas = parts.drop(n = CHANNEL_COUNT)
    } else {
        val parts = inner.split('/').map { it.trim() }
        channels = parts.first().split(regex = ARGUMENT_WHITESPACE)
        alphas = parts.drop(n = 1)
    }
    if (channels.size != CHANNEL_COUNT || alphas.size > 1) {
        return null
    }
    val alpha =
        if (alphas.isEmpty()) {
            1f
        } else {
            parseAlpha(arg = alphas.single()) ?: return null
        }
    return ColorArguments(channels = channels, alpha = alpha, hasCommas = hasCommas)
}

/** [text] as a finite CSS number; `toFloatOrNull` alone also accepts `1f`, `0x1p3` and, as infinity, `1e999`. */
private fun parseNumber(text: String): Float? =
    if (text.trim().all { it in NUMBER_CHARACTERS }) {
        finiteOrNull(value = text.toFloatOrNull())
    } else {
        null
    }

// A Float on JS keeps double precision, so judge the 32-bit value.
private fun finiteOrNull(value: Float?): Float? =
    if (value != null && Float.fromBits(bits = value.toRawBits()).isFinite()) {
        value
    } else {
        null
    }

@InternalVektorApi
public fun parseColorChannel(arg: String): Float? =
    if (arg.endsWith(suffix = PERCENT_SUFFIX)) {
        parsePercent(arg = arg)
    } else {
        parseNumber(text = arg)?.let { it / CHANNEL_MAX }
    }

@InternalVektorApi
public fun parseAlpha(arg: String): Float? =
    if (arg.endsWith(suffix = PERCENT_SUFFIX)) {
        parsePercent(arg = arg)
    } else {
        parseNumber(text = arg)
    }

@InternalVektorApi
public fun parsePercent(arg: String): Float? {
    if (!arg.endsWith(suffix = PERCENT_SUFFIX)) {
        return null
    }
    return parseNumber(text = arg.dropLast(n = 1))?.let { it / PERCENT_SCALE }
}

@InternalVektorApi
public fun parseHue(arg: String): Float? {
    val numStr =
        when {
            arg.endsWith(suffix = ANGLE_UNIT_DEG) -> arg.removeSuffix(suffix = ANGLE_UNIT_DEG)

            // Before `rad`, which it ends with.
            arg.endsWith(
                suffix = ANGLE_UNIT_GRAD,
            ) -> return parseNumber(text = arg.removeSuffix(suffix = ANGLE_UNIT_GRAD))?.let {
                it *
                    DEGREES_PER_GRAD
            }

            arg.endsWith(
                suffix = ANGLE_UNIT_RAD,
            ) -> return parseNumber(text = arg.removeSuffix(suffix = ANGLE_UNIT_RAD))?.let {
                finiteOrNull(value = it * DEGREES_PER_HALF_TURN / kotlin.math.PI.toFloat())
            }

            arg.endsWith(
                suffix = ANGLE_UNIT_TURN,
            ) -> return parseNumber(text = arg.removeSuffix(suffix = ANGLE_UNIT_TURN))?.let {
                finiteOrNull(value = it * DEGREES_PER_TURN)
            }

            else -> arg
        }
    return parseNumber(text = numStr)
}

private data class Rgb(
    val red: Float,
    val green: Float,
    val blue: Float,
)

private fun hslToRgb(
    hueDeg: Float,
    sat: Float,
    light: Float,
): Rgb {
    val h = (((hueDeg % DEGREES_PER_TURN) + DEGREES_PER_TURN) % DEGREES_PER_TURN) / DEGREES_PER_TURN
    val q =
        if (light < 0.5f) {
            light * (1f + sat)
        } else {
            light + sat - light * sat
        }
    val p = 2f * light - q
    val r = hueToChannel(p = p, q = q, tIn = h + ONE_THIRD)
    val g = hueToChannel(p = p, q = q, tIn = h)
    val b = hueToChannel(p = p, q = q, tIn = h - ONE_THIRD)
    return Rgb(red = r, green = g, blue = b)
}

@InternalVektorApi
public fun hueToChannel(
    p: Float,
    q: Float,
    tIn: Float,
): Float {
    var t = tIn
    if (t < 0f) {
        t += 1f
    }
    if (t > 1f) {
        t -= 1f
    }
    return when {
        t < ONE_SIXTH -> p + (q - p) * HUE_SECTORS * t
        t < 1f / 2f -> q
        t < TWO_THIRDS -> p + (q - p) * (TWO_THIRDS - t) * HUE_SECTORS
        else -> p
    }
}
