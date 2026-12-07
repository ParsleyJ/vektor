package com.parsleyj.vektor.core.writer.internal

import com.parsleyj.vektor.core.paint.Color
import kotlin.math.roundToInt

private const val BYTE_MAX = 255f

/** `#rrggbb[aa]` when every channel is an exact byte, else `rgba(...)` (ADR-0027 §3). */
internal fun color(c: Color): String =
    when (c) {
        is Color.CurrentColor -> {
            "currentColor"
        }

        is Color.Resolved -> {
            hexColor(c) ?: "rgba(${num(c.r * BYTE_MAX)}, ${num(c.g * BYTE_MAX)}, ${num(c.b * BYTE_MAX)}, ${num(c.a)})"
        }
    }

private fun hexColor(c: Color.Resolved): String? {
    val bytes = listOf(c.r, c.g, c.b, c.a).map { exactByte(it) ?: return null }
    val hex =
        if (c.a == 1f) {
            bytes.take(3)
        } else {
            bytes
        }
    return hex.joinToString("", prefix = "#") { it.toString(16).padStart(2, '0') }
}

private fun exactByte(channel: Float): Int? {
    if (!channel.isFinite()) {
        return null
    }
    val n = (channel * BYTE_MAX).roundToInt()
    return if (n in 0..BYTE_MAX.toInt() && n / BYTE_MAX == channel) {
        n
    } else {
        null
    }
}
