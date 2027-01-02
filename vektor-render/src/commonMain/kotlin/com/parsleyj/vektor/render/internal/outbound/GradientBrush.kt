package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.util.lerp
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStop
import com.parsleyj.vektor.render.internal.domain.ARGB_ALPHA_SHIFT
import com.parsleyj.vektor.render.internal.domain.ARGB_GREEN_SHIFT
import com.parsleyj.vektor.render.internal.domain.ARGB_RED_SHIFT
import com.parsleyj.vektor.render.internal.domain.CHANNEL_MAX
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt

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
internal fun Color.Resolved.toArgb(): Int =
    (argbChannel(v = a) shl ARGB_ALPHA_SHIFT) or
        (argbChannel(v = r) shl ARGB_RED_SHIFT) or
        (argbChannel(v = g) shl ARGB_GREEN_SHIFT) or
        argbChannel(v = b)

/** Quantize a 0..1 colour channel to an 8-bit value. */
private fun argbChannel(v: Float): Int = (v.coerceIn(minimumValue = 0f, maximumValue = 1f) * CHANNEL_MAX + 0.5f).toInt()

/**
 * The stops for a shader that mixes PREMULTIPLIED colours, as those of the platforms do. SVG mixes colour and
 * opacity each on its own, which differs between two stops that differ in both. Stops are added there, just
 * enough to stay within an eighth of a level of 255: with `n` parts, the largest difference is Δopacity · Δchannel / 4n².
 */
internal fun ResolvedPaint.Gradient.premultipliedStops(): List<ResolvedStop> =
    stops.take(n = 1) +
        stops
            .zipWithNext { from, to ->
                val parts = partsOf(from = from.color, to = to.color)
                (1..<parts).map { mixedStop(from = from, to = to, fraction = it / parts.toFloat()) } + to
            }.flatten()

private fun partsOf(
    from: Color.Resolved,
    to: Color.Resolved,
): Int {
    val channel = maxOf(a = abs(x = to.r - from.r), b = abs(x = to.g - from.g), c = abs(x = to.b - from.b))
    return ceil(x = sqrt(x = abs(x = to.a - from.a) * channel * CHANNEL_MAX * 2f)).toInt()
}

private fun mixedStop(
    from: ResolvedStop,
    to: ResolvedStop,
    fraction: Float,
): ResolvedStop =
    ResolvedStop(
        offset = lerp(start = from.offset, stop = to.offset, fraction = fraction),
        color =
            Color.Resolved(
                r = lerp(start = from.color.r, stop = to.color.r, fraction = fraction),
                g = lerp(start = from.color.g, stop = to.color.g, fraction = fraction),
                b = lerp(start = from.color.b, stop = to.color.b, fraction = fraction),
                a = lerp(start = from.color.a, stop = to.color.a, fraction = fraction),
            ),
    )
