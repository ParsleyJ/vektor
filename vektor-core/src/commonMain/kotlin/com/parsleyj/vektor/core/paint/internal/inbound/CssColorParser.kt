/*
 * Internal CSS Level 3 color-literal parser backing Color.parse; not part of the public API.
 */
package com.parsleyj.vektor.core.paint.internal.inbound

import com.parsleyj.vektor.core.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.core.paint.Color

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
private val ARGUMENT_WHITESPACE: Regex = Regex(ARGUMENT_WHITESPACE_PATTERN)

internal fun parseHex(s: String): Color.Resolved? {
    val hex = s.substring(1)
    return when (hex.length) {
        HEX_LENGTH_RGB -> {
            val r = hexNibble(hex[0]) ?: return null
            val g = hexNibble(hex[1]) ?: return null
            val b = hexNibble(hex[2]) ?: return null
            Color.Resolved(
                (r * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                (g * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                (b * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                1f,
            )
        }

        HEX_LENGTH_RGBA -> {
            val r = hexNibble(hex[0]) ?: return null
            val g = hexNibble(hex[1]) ?: return null
            val b = hexNibble(hex[2]) ?: return null
            val a = hexNibble(hex[SHORT_HEX_ALPHA_INDEX]) ?: return null
            Color.Resolved(
                (r * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                (g * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                (b * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
                (a * NIBBLE_TO_BYTE_SCALE) / CHANNEL_MAX,
            )
        }

        HEX_LENGTH_RRGGBB -> {
            val r = hexByte(hex[0], hex[1]) ?: return null
            val g = hexByteAt(hex, HEX_GREEN_BYTE_START) ?: return null
            val b = hexByteAt(hex, HEX_BLUE_BYTE_START) ?: return null
            Color.Resolved(r / CHANNEL_MAX, g / CHANNEL_MAX, b / CHANNEL_MAX, 1f)
        }

        HEX_LENGTH_RRGGBBAA -> {
            val r = hexByte(hex[0], hex[1]) ?: return null
            val g = hexByteAt(hex, HEX_GREEN_BYTE_START) ?: return null
            val b = hexByteAt(hex, HEX_BLUE_BYTE_START) ?: return null
            val a = hexByteAt(hex, HEX_ALPHA_BYTE_START) ?: return null
            Color.Resolved(r / CHANNEL_MAX, g / CHANNEL_MAX, b / CHANNEL_MAX, a / CHANNEL_MAX)
        }

        else -> {
            null
        }
    }
}

private fun hexByteAt(
    hex: String,
    start: Int,
): Int? = hexByte(hex[start], hex[start + 1])

/** One hex digit (`0-9a-fA-F`) to its 0..15 value, or null. */
internal fun hexNibble(c: Char): Int? = c.digitToIntOrNull(HEX_RADIX)

/** A two-hex-digit byte ([hi] high nibble, [lo] low) to its 0..255 value, or null. */
internal fun hexByte(
    hi: Char,
    lo: Char,
): Int? {
    val h = hexNibble(hi) ?: return null
    val l = hexNibble(lo) ?: return null
    return (h shl HEX_NIBBLE_BITS) or l
}

/** An `rgb()` or `rgba()`, which are the same. */
internal fun parseRgb(s: String): Color.Resolved? {
    val args = parseColorArguments(s) ?: return null
    val percentages = args.channels.count { it.endsWith(PERCENT_SUFFIX) }
    if (args.hasCommas && percentages != 0 && percentages != CHANNEL_COUNT) {
        return null
    }
    val r = parseColorChannel(args.channels[0]) ?: return null
    val g = parseColorChannel(args.channels[1]) ?: return null
    val b = parseColorChannel(args.channels[2]) ?: return null
    return Color.Resolved(r, g, b, args.alpha)
}

/** An `hsl()` or `hsla()`, which are the same. */
internal fun parseHsl(s: String): Color.Resolved? {
    val args = parseColorArguments(s) ?: return null
    val hue = parseHue(args.channels[0]) ?: return null
    val sat = parsePercent(args.channels[1]) ?: return null
    val light = parsePercent(args.channels[2]) ?: return null
    val rgb = hslToRgb(hue, sat.coerceIn(0f, 1f), light.coerceIn(0f, 1f))
    return Color.Resolved(rgb.red, rgb.green, rgb.blue, args.alpha)
}

/** The [CHANNEL_COUNT] channels of a color function as written, and its alpha. */
private class ColorArguments(
    val channels: List<String>,
    val alpha: Float,
    val hasCommas: Boolean,
)

/** The arguments of `f(a, b, c)`, `f(a, b, c, alpha)`, `f(a b c)` or `f(a b c / alpha)`; `null` for another form. */
private fun parseColorArguments(s: String): ColorArguments? {
    val open = s.indexOf('(')
    val close = s.lastIndexOf(')')
    if (open < 0 || close <= open) {
        return null
    }
    val inner = s.substring(open + 1, close)
    val hasCommas = ',' in inner
    val channels: List<String>
    val alphas: List<String>
    if (hasCommas) {
        val parts = inner.split(',').map { it.trim() }
        channels = parts.take(CHANNEL_COUNT)
        alphas = parts.drop(CHANNEL_COUNT)
    } else {
        val parts = inner.split('/').map { it.trim() }
        channels = parts.first().split(ARGUMENT_WHITESPACE)
        alphas = parts.drop(1)
    }
    if (channels.size != CHANNEL_COUNT || alphas.size > 1) {
        return null
    }
    val alpha =
        if (alphas.isEmpty()) {
            1f
        } else {
            parseAlpha(alphas.single()) ?: return null
        }
    return ColorArguments(channels, alpha, hasCommas)
}

/** [text] as a finite CSS number; `toFloatOrNull` alone also accepts `1f`, `0x1p3` and, as infinity, `1e999`. */
private fun parseNumber(text: String): Float? =
    if (text.trim().all { it in NUMBER_CHARACTERS }) {
        finiteOrNull(text.toFloatOrNull())
    } else {
        null
    }

// A Float on JS keeps double precision, so judge the 32-bit value.
private fun finiteOrNull(value: Float?): Float? =
    if (value != null && Float.fromBits(value.toRawBits()).isFinite()) {
        value
    } else {
        null
    }

internal fun parseColorChannel(arg: String): Float? =
    if (arg.endsWith(PERCENT_SUFFIX)) {
        parsePercent(arg)
    } else {
        parseNumber(arg)?.let { it / CHANNEL_MAX }
    }

internal fun parseAlpha(arg: String): Float? =
    if (arg.endsWith(PERCENT_SUFFIX)) {
        parsePercent(arg)
    } else {
        parseNumber(arg)
    }

internal fun parsePercent(arg: String): Float? {
    if (!arg.endsWith(PERCENT_SUFFIX)) {
        return null
    }
    return parseNumber(arg.dropLast(1))?.let { it / PERCENT_SCALE }
}

internal fun parseHue(arg: String): Float? {
    val numStr =
        when {
            arg.endsWith(ANGLE_UNIT_DEG) -> arg.removeSuffix(ANGLE_UNIT_DEG)

            // Before `rad`, which it ends with.
            arg.endsWith(ANGLE_UNIT_GRAD) -> return parseNumber(arg.removeSuffix(ANGLE_UNIT_GRAD))?.let { it * DEGREES_PER_GRAD }

            arg.endsWith(ANGLE_UNIT_RAD) -> return parseNumber(arg.removeSuffix(ANGLE_UNIT_RAD))?.let {
                finiteOrNull(it * DEGREES_PER_HALF_TURN / kotlin.math.PI.toFloat())
            }

            arg.endsWith(ANGLE_UNIT_TURN) -> return parseNumber(arg.removeSuffix(ANGLE_UNIT_TURN))?.let {
                finiteOrNull(it * DEGREES_PER_TURN)
            }

            else -> arg
        }
    return parseNumber(numStr)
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
    val r = hueToChannel(p, q, h + ONE_THIRD)
    val g = hueToChannel(p, q, h)
    val b = hueToChannel(p, q, h - ONE_THIRD)
    return Rgb(red = r, green = g, blue = b)
}

internal fun hueToChannel(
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
