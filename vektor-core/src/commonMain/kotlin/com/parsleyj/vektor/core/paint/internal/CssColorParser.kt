/*
 * Internal CSS Level 3 color-literal parser backing Color.parse; not part of the public API.
 */
package com.parsleyj.vektor.core.paint.internal

import com.parsleyj.vektor.core.paint.Color

internal fun parseHex(s: String): Color.Resolved? {
    val hex = s.substring(1)
    return when (hex.length) {
        3 -> {
            val r = hexNibble(hex[0]) ?: return null
            val g = hexNibble(hex[1]) ?: return null
            val b = hexNibble(hex[2]) ?: return null
            Color.Resolved((r * 17) / 255f, (g * 17) / 255f, (b * 17) / 255f, 1f)
        }

        4 -> {
            val r = hexNibble(hex[0]) ?: return null
            val g = hexNibble(hex[1]) ?: return null
            val b = hexNibble(hex[2]) ?: return null
            val a = hexNibble(hex[3]) ?: return null
            Color.Resolved((r * 17) / 255f, (g * 17) / 255f, (b * 17) / 255f, (a * 17) / 255f)
        }

        6 -> {
            val r = hexByte(hex[0], hex[1]) ?: return null
            val g = hexByte(hex[2], hex[3]) ?: return null
            val b = hexByte(hex[4], hex[5]) ?: return null
            Color.Resolved(r / 255f, g / 255f, b / 255f, 1f)
        }

        8 -> {
            val r = hexByte(hex[0], hex[1]) ?: return null
            val g = hexByte(hex[2], hex[3]) ?: return null
            val b = hexByte(hex[4], hex[5]) ?: return null
            val a = hexByte(hex[6], hex[7]) ?: return null
            Color.Resolved(r / 255f, g / 255f, b / 255f, a / 255f)
        }

        else -> {
            null
        }
    }
}

/** One hex digit (`0-9a-fA-F`) to its 0..15 value, or null. */
internal fun hexNibble(c: Char): Int? = c.digitToIntOrNull(16)

/** A two-hex-digit byte ([hi] high nibble, [lo] low) to its 0..255 value, or null. */
internal fun hexByte(
    hi: Char,
    lo: Char,
): Int? {
    val h = hexNibble(hi) ?: return null
    val l = hexNibble(lo) ?: return null
    return (h shl 4) or l
}

internal fun parseRgb(
    s: String,
    alpha: Boolean,
): Color.Resolved? {
    val args = parseFunctionArgs(s, commaOnly = true) ?: return null
    val expected =
        if (alpha) {
            4
        } else {
            3
        }
    if (args.size != expected) {
        return null
    }
    val r = parseColorChannel(args[0]) ?: return null
    val g = parseColorChannel(args[1]) ?: return null
    val b = parseColorChannel(args[2]) ?: return null
    val a =
        if (alpha) {
            parseAlpha(args[3]) ?: return null
        } else {
            1f
        }
    return Color.Resolved(r, g, b, a)
}

internal fun parseHsl(
    s: String,
    alpha: Boolean,
): Color.Resolved? {
    val args = parseFunctionArgs(s, commaOnly = false) ?: return null
    val expected =
        if (alpha) {
            4
        } else {
            3
        }
    if (args.size != expected) {
        return null
    }
    val hue = parseHue(args[0]) ?: return null
    val sat = parsePercent(args[1]) ?: return null
    val light = parsePercent(args[2]) ?: return null
    val a =
        if (alpha) {
            parseAlpha(args[3]) ?: return null
        } else {
            1f
        }
    val rgb = hslToRgb(hue, sat, light)
    return Color.Resolved(rgb.red, rgb.green, rgb.blue, a)
}

internal fun parseFunctionArgs(
    s: String,
    commaOnly: Boolean,
): List<String>? {
    val open = s.indexOf('(')
    val close = s.lastIndexOf(')')
    if (open < 0 || close < 0 || close <= open) {
        return null
    }
    val inner = s.substring(open + 1, close).trim()
    if (inner.isEmpty()) {
        return null
    }
    val args =
        if (commaOnly || inner.contains(',')) {
            inner.split(',').map { it.trim() }
        } else {
            inner.split(Regex("\\s+"))
        }
    return if (args.all { arg -> arg.isNotEmpty() }) {
        args
    } else {
        null
    }
}

internal fun parseColorChannel(arg: String): Float? =
    if (arg.endsWith("%")) {
        arg.dropLast(1).toFloatOrNull()?.let { it / 100f }
    } else {
        arg.toFloatOrNull()?.let { it / 255f }
    }

internal fun parseAlpha(arg: String): Float? =
    if (arg.endsWith("%")) {
        arg.dropLast(1).toFloatOrNull()?.let { it / 100f }
    } else {
        arg.toFloatOrNull()
    }

internal fun parsePercent(arg: String): Float? {
    if (!arg.endsWith("%")) {
        return null
    }
    return arg.dropLast(1).toFloatOrNull()?.let { it / 100f }
}

internal fun parseHue(arg: String): Float? {
    val numStr =
        when {
            arg.endsWith("deg") -> arg.dropLast(3)
            arg.endsWith("rad") -> return arg.dropLast(3).toFloatOrNull()?.let { it * 180f / kotlin.math.PI.toFloat() }
            arg.endsWith("turn") -> return arg.dropLast(4).toFloatOrNull()?.let { it * 360f }
            arg.endsWith("grad") -> return arg.dropLast(4).toFloatOrNull()?.let { it * 0.9f }
            else -> arg
        }
    return numStr.toFloatOrNull()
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
    val h = (((hueDeg % 360f) + 360f) % 360f) / 360f
    val q =
        if (light < 0.5f) {
            light * (1f + sat)
        } else {
            light + sat - light * sat
        }
    val p = 2f * light - q
    val r = hueToChannel(p, q, h + 1f / 3f)
    val g = hueToChannel(p, q, h)
    val b = hueToChannel(p, q, h - 1f / 3f)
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
        t < 1f / 6f -> p + (q - p) * 6f * t
        t < 1f / 2f -> q
        t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
        else -> p
    }
}
