package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.ResolvedPaint
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.GradientStyle
import org.jetbrains.skia.Matrix33

/**
 * Skia-backed gradients: exact `localMatrix` support and exact focal
 * radials via the two-point conical shader (focal circle of radius 0
 * inside the end circle — the SVG focal model). Skia shaders convert
 * to Compose's wrapper via the official `asComposeShader`.
 *
 * Stops go through [linearLightStops]: Skia interpolates in the
 * destination's encoded sRGB while the resvg oracle interpolates in
 * linear light (a raw encoded-space lerp scores SSIM ≈ 85-91 across
 * the whole paint-servers tranche), so the ramp is oversampled before
 * Skia sees it.
 */
internal actual fun gradientBrush(
    gradient: ResolvedPaint.Gradient,
    srgbInterpolation: Boolean,
): Brush =
    object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            // srgbInterpolation (issue #229): luminance-mask content uses the
            // plain unpremul sRGB ramp the resvg mask oracle expects.
            val stops = if (srgbInterpolation) gradient.srgbUnpremulStops() else gradient.linearLightStops()
            val colors = IntArray(stops.size) { stops[it].color.toArgb() }
            val positions = FloatArray(stops.size) { stops[it].offset }
            val style =
                GradientStyle(
                    tileMode = gradient.spread.toSkiaTileMode(),
                    isPremul = true,
                    localMatrix = gradient.transform.toMatrix33(),
                )
            val shader =
                when (gradient) {
                    is ResolvedPaint.Linear -> {
                        org.jetbrains.skia.Shader.makeLinearGradient(
                            x0 = gradient.from.x,
                            y0 = gradient.from.y,
                            x1 = gradient.to.x,
                            y1 = gradient.to.y,
                            colors = colors,
                            positions = positions,
                            style = style,
                        )
                    }

                    is ResolvedPaint.Radial -> {
                        when (val focal = gradient.focal) {
                            null -> {
                                when (gradient.focalRadius) {
                                    0f -> {
                                        org.jetbrains.skia.Shader.makeRadialGradient(
                                            x = gradient.center.x,
                                            y = gradient.center.y,
                                            r = gradient.radius,
                                            colors = colors,
                                            positions = positions,
                                            style = style,
                                        )
                                    }

                                    // SVG2 fr without a displaced focal point: a
                                    // concentric two-point conical.
                                    else -> {
                                        org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                            x0 = gradient.center.x,
                                            y0 = gradient.center.y,
                                            r0 = gradient.focalRadius,
                                            x1 = gradient.center.x,
                                            y1 = gradient.center.y,
                                            r1 = gradient.radius,
                                            colors = colors,
                                            positions = positions,
                                            style = style,
                                        )
                                    }
                                }
                            }

                            else -> {
                                org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                    x0 = focal.x,
                                    y0 = focal.y,
                                    r0 = gradient.focalRadius,
                                    x1 = gradient.center.x,
                                    y1 = gradient.center.y,
                                    r1 = gradient.radius,
                                    colors = colors,
                                    positions = positions,
                                    style = style,
                                )
                            }
                        }
                    }
                }
            return shader.asComposeShader()
        }
    }

private fun SpreadMethod.toSkiaTileMode(): FilterTileMode =
    when (this) {
        SpreadMethod.PAD -> FilterTileMode.CLAMP
        SpreadMethod.REFLECT -> FilterTileMode.MIRROR
        SpreadMethod.REPEAT -> FilterTileMode.REPEAT
    }

/**
 * Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`.
 *
 * **Gotcha:** [Affine] stores columns `(a b)`, `(c d)`, `(e f)`;
 * Matrix33's vararg is row-major — the interleave below is deliberate.
 */
private fun Affine.toMatrix33(): Matrix33 = Matrix33(a, c, e, b, d, f, 0f, 0f, 1f)
