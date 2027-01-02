package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.internal.domain.CURRENT_COLOR_KEYWORD
import com.parsleyj.vektor.document.internal.domain.HEX_COLOR_PREFIX
import com.parsleyj.vektor.document.internal.domain.RGBA_FUNCTION_PREFIX
import com.parsleyj.vektor.document.internal.domain.RGB_FUNCTION_PREFIX
import com.parsleyj.vektor.document.paint.Color
import kotlin.math.roundToInt

private const val BYTE_MAX = 255f
private const val HEX_RADIX: Int = 16
private const val RGB_CHANNEL_COUNT: Int = 3

/** `#rrggbb[aa]` when every channel is an exact byte, else `rgb(...)` or `rgba(...)` (ADR-0027 §3 and amendment). */
internal fun color(c: Color): String =
    when (c) {
        is Color.CurrentColor -> {
            CURRENT_COLOR_KEYWORD
        }

        is Color.Resolved -> {
            hexColor(c = c) ?: functionColor(c = c)
        }
    }

/** [c] when its alpha is below 1, so that an opacity property can hold it (ADR-0027, amendment); else null. */
internal fun translucent(c: Color): Color.Resolved? =
    when (c) {
        is Color.CurrentColor -> {
            null
        }

        is Color.Resolved -> {
            if (c.a >= 0f && c.a < 1f) {
                c
            } else {
                null
            }
        }
    }

/** [c] without its alpha. */
internal fun opaque(c: Color): Color = translucent(c = c)?.copy(a = 1f) ?: c

private fun functionColor(c: Color.Resolved): String {
    val rgb = "${num(v = c.r * BYTE_MAX)}, ${num(v = c.g * BYTE_MAX)}, ${num(v = c.b * BYTE_MAX)}"
    return if (c.a == 1f) {
        "$RGB_FUNCTION_PREFIX$rgb)"
    } else {
        "$RGBA_FUNCTION_PREFIX$rgb, ${num(v = c.a)})"
    }
}

private fun hexColor(c: Color.Resolved): String? {
    val bytes = listOf(c.r, c.g, c.b, c.a).map { exactByte(channel = it) ?: return null }
    val hex =
        if (c.a == 1f) {
            bytes.take(n = RGB_CHANNEL_COUNT)
        } else {
            bytes
        }
    return hex.joinToString(separator = "", prefix = HEX_COLOR_PREFIX) {
        it.toString(radix = HEX_RADIX).padStart(length = 2, padChar = '0')
    }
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
