package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Brush
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.ResolvedPaint
import com.parsleyj.vektor.core.ResolvedStop
import kotlin.math.pow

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
internal expect fun gradientBrush(gradient: ResolvedPaint.Gradient): Brush

/** ARGB packing shared by the per-platform shader builders. */
internal fun Color.Resolved.toArgb(): Int {
    fun channel(v: Float): Int = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (channel(a) shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
}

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
    if (stops.size < 2) return stops
    val out = ArrayList<ResolvedStop>(stops.size + (stops.size - 1) * (SEGMENTS_PER_SPAN - 1))
    for (i in 0 until stops.size - 1) {
        val a = stops[i]
        val b = stops[i + 1]
        out += a
        if (a.color == b.color || b.offset - a.offset < 1e-4f) continue
        for (k in 1 until SEGMENTS_PER_SPAN) {
            val t = k / SEGMENTS_PER_SPAN.toFloat()
            out += ResolvedStop(
                offset = a.offset + (b.offset - a.offset) * t,
                color = lerpLinearLight(a.color, b.color, t),
            )
        }
    }
    out += stops.last()
    return out
}

private const val SEGMENTS_PER_SPAN = 64

private fun lerpLinearLight(a: Color.Resolved, b: Color.Resolved, t: Float): Color.Resolved {
    fun ch(x: Float, y: Float): Float {
        val xl = srgbToLinear(x)
        return linearToSrgb(xl + (srgbToLinear(y) - xl) * t)
    }
    return Color.Resolved(ch(a.r, b.r), ch(a.g, b.g), ch(a.b, b.b), a.a + (b.a - a.a) * t)
}

private fun srgbToLinear(c: Float): Float =
    if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun linearToSrgb(c: Float): Float =
    if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
