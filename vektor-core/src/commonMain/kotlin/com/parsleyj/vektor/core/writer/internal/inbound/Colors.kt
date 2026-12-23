package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.core.internal.domain.HEX_COLOR_PREFIX
import com.parsleyj.vektor.core.internal.domain.RGBA_FUNCTION_PREFIX
import com.parsleyj.vektor.core.paint.Color
import kotlin.math.roundToInt

private const val BYTE_MAX = 255f
private const val HEX_RADIX: Int = 16
private const val RGB_CHANNEL_COUNT: Int = 3

/** `#rrggbb[aa]` when every channel is an exact byte, else `rgba(...)` (ADR-0027 §3). */
internal fun color(c: Color): String =
    when (c) {
        is Color.CurrentColor -> {
            CURRENT_COLOR_KEYWORD
        }

        is Color.Resolved -> {
            hexColor(c) ?: "$RGBA_FUNCTION_PREFIX${num(c.r * BYTE_MAX)}, ${num(c.g * BYTE_MAX)}, ${num(c.b * BYTE_MAX)}, ${num(c.a)})"
        }
    }

private fun hexColor(c: Color.Resolved): String? {
    val bytes = listOf(c.r, c.g, c.b, c.a).map { exactByte(it) ?: return null }
    val hex =
        if (c.a == 1f) {
            bytes.take(RGB_CHANNEL_COUNT)
        } else {
            bytes
        }
    return hex.joinToString("", prefix = HEX_COLOR_PREFIX) { it.toString(HEX_RADIX).padStart(2, '0') }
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
