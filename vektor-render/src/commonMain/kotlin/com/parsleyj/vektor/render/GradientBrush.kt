package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Brush
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStop
import kotlin.math.pow

/** Bit shifts that place each 8-bit ARGB channel in a packed pixel. */
internal const val ARGB_ALPHA_SHIFT: Int = 24
internal const val ARGB_RED_SHIFT: Int = 16
internal const val ARGB_GREEN_SHIFT: Int = 8

/** Mask that keeps the low 8 bits of a channel after its shift. */
internal const val CHANNEL_MASK: Int = 0xFF

/** Largest 8-bit channel value, used to normalise channels to `[0, 1]`. */
internal const val CHANNEL_MAX: Float = 255f

/** sRGB transfer-function coefficients (IEC 61966-2-1), shared by the linear-light lerps. */
internal const val SRGB_LINEAR_THRESHOLD: Float = 0.04045f
internal const val SRGB_ENCODE_THRESHOLD: Float = 0.0031308f
internal const val SRGB_LINEAR_SLOPE: Float = 12.92f
internal const val SRGB_OFFSET: Float = 0.055f
internal const val SRGB_SCALE: Float = 1.055f
internal const val SRGB_GAMMA: Float = 2.4f

/** Degrees in a half turn, used to convert a rotation in radians to degrees. */
internal const val HALF_TURN_DEGREES: Float = 180f

/** Minimum stop-offset gap below which two adjacent gradient stops are
 *  considered identical and no interpolated spans are inserted between them. */
private const val STOP_OFFSET_MERGE_EPSILON = 1e-4f

/**
 * Materialize a resolved gradient as a Compose [Brush].
 *
 * expect/actual because the common Compose Brush API exposes neither
 * shader local matrices (needed for `gradientTransform` and the
 * objectBoundingBox mapping) nor two-point conical shaders (needed for
 * exact focal radials):
 *
 * - **Skiko targets** (desktop/JVM, iOS, web): exact — Skia shaders
 *   with `localMatrix`, focal radials via `makeTwoPointConicalGradient`.
 * - **Android**: `android.graphics` shaders with `setLocalMatrix`;
 *   focal points APPROXIMATE to the plain center radial (the public
 *   Android API has no two-point conical shader). Documented
 *   divergence; the JVM oracle grades the exact path.
 */
internal expect fun gradientBrush(
    gradient: ResolvedPaint.Gradient,
    srgbInterpolation: Boolean = false,
): Brush

/** ARGB packing shared by the per-platform shader builders. */
internal fun Color.Resolved.toArgb(): Int =
    (argbChannel(a) shl ARGB_ALPHA_SHIFT) or
        (argbChannel(r) shl ARGB_RED_SHIFT) or
        (argbChannel(g) shl ARGB_GREEN_SHIFT) or
        argbChannel(b)

/** Quantize a 0..1 colour channel to an 8-bit value. */
private fun argbChannel(v: Float): Int = (v.coerceIn(0f, 1f) * CHANNEL_MAX + 0.5f).toInt()

/**
 * Resample the stop ramp so a shader that lerps in *encoded* sRGB
 * traces the *linear-light* ramp the resvg oracle pins.
 *
 * Neither platform shader API exposes the interpolation colorspace
 * (Skia's `cs` parameter only declares the stop encoding; the stops
 * convert to the destination's sRGB before the lerp), so the bridge is
 * oversampling: between each authored stop pair insert intermediate
 * stops sampled from the linear-light curve and re-encoded to sRGB.
 * The encode curve's slope blows up near black, so the span count is
 * sized for the dark tail: 64 segments keeps the piecewise-encoded
 * lerp within a byte per channel of the exact curve (16 was off by
 * 0.06 near zero). Alpha is not gamma-encoded and lerps plainly.
 */
internal fun ResolvedPaint.Gradient.linearLightStops(): List<ResolvedStop> {
    if (stops.size < 2) {
        return stops
    }
    val out = ArrayList<ResolvedStop>(stops.size + (stops.size - 1) * (SEGMENTS_PER_SPAN - 1))
    for (i in 0 until stops.size - 1) {
        val a = stops[i]
        val b = stops[i + 1]
        out += a
        if (a.color == b.color || b.offset - a.offset < STOP_OFFSET_MERGE_EPSILON) {
            continue
        }
        for (k in 1 until SEGMENTS_PER_SPAN) {
            val t = k / SEGMENTS_PER_SPAN.toFloat()
            out +=
                ResolvedStop(
                    offset = a.offset + (b.offset - a.offset) * t,
                    color = lerpLinearLight(a.color, b.color, t),
                )
        }
    }
    out += stops.last()
    return out
}

/**
 * Oversampled UNPREMULTIPLIED plain-sRGB interpolation (issue #229):
 * dense stops sampled from the unpremul sRGB lerp so Skia's native
 * PREMULTIPLIED lerp between adjacent dense stops tracks the resvg
 * oracle's mask-buffer curve. Used ONLY for luminance-mask content —
 * on-screen paint keeps [linearLightStops].
 */
internal fun ResolvedPaint.Gradient.srgbUnpremulStops(): List<ResolvedStop> {
    if (stops.size < 2) {
        return stops
    }
    val out = ArrayList<ResolvedStop>(stops.size + (stops.size - 1) * (SEGMENTS_PER_SPAN - 1))
    for (i in 0 until stops.size - 1) {
        val a = stops[i]
        val b = stops[i + 1]
        out += a
        if (a.color == b.color || b.offset - a.offset < STOP_OFFSET_MERGE_EPSILON) {
            continue
        }
        for (k in 1 until SEGMENTS_PER_SPAN) {
            val t = k / SEGMENTS_PER_SPAN.toFloat()
            out +=
                ResolvedStop(
                    offset = a.offset + (b.offset - a.offset) * t,
                    color =
                        Color.Resolved(
                            a.color.r + (b.color.r - a.color.r) * t,
                            a.color.g + (b.color.g - a.color.g) * t,
                            a.color.b + (b.color.b - a.color.b) * t,
                            a.color.a + (b.color.a - a.color.a) * t,
                        ),
                )
        }
    }
    out += stops.last()
    return out
}

private const val SEGMENTS_PER_SPAN = 64

private fun lerpLinearLight(
    a: Color.Resolved,
    b: Color.Resolved,
    t: Float,
): Color.Resolved =
    Color.Resolved(
        lerpChannelLinear(a.r, b.r, t),
        lerpChannelLinear(a.g, b.g, t),
        lerpChannelLinear(a.b, b.b, t),
        a.a + (b.a - a.a) * t,
    )

/** Interpolate one sRGB-encoded channel ([x]→[y]) in linear light at fraction [t]. */
private fun lerpChannelLinear(
    x: Float,
    y: Float,
    t: Float,
): Float {
    val xl = srgbToLinear(x)
    return linearToSrgb(xl + (srgbToLinear(y) - xl) * t)
}

private fun srgbToLinear(c: Float): Float =
    if (c <= SRGB_LINEAR_THRESHOLD) {
        c / SRGB_LINEAR_SLOPE
    } else {
        ((c + SRGB_OFFSET) / SRGB_SCALE).pow(SRGB_GAMMA)
    }

private fun linearToSrgb(c: Float): Float =
    if (c <= SRGB_ENCODE_THRESHOLD) {
        c * SRGB_LINEAR_SLOPE
    } else {
        SRGB_SCALE * c.pow(1f / SRGB_GAMMA) - SRGB_OFFSET
    }
