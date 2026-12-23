package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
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
            // srgbInterpolation: luminance-mask content uses the
            // plain unpremul sRGB ramp the resvg mask oracle expects.
            val stops =
                if (srgbInterpolation) {
                    gradient.srgbUnpremulStops()
                } else {
                    gradient.linearLightStops()
                }
            val skiaGradient =
                skiaGradient(
                    colors = Array(stops.size) { stops[it].color.toColor4f() },
                    positions = FloatArray(stops.size) { stops[it].offset },
                    tileMode = gradient.spread.toSkiaTileMode(),
                )
            val localMatrix = gradient.transform.toMatrix33()
            val shader =
                when (gradient) {
                    is ResolvedPaint.Linear -> {
                        org.jetbrains.skia.Shader.makeLinearGradient(
                            gradient.from.x,
                            gradient.from.y,
                            gradient.to.x,
                            gradient.to.y,
                            skiaGradient,
                            localMatrix,
                        )
                    }

                    is ResolvedPaint.Radial -> {
                        when (val focal = gradient.focal) {
                            null -> {
                                when (gradient.focalRadius) {
                                    0f -> {
                                        org.jetbrains.skia.Shader.makeRadialGradient(
                                            gradient.center.x,
                                            gradient.center.y,
                                            gradient.radius,
                                            skiaGradient,
                                            localMatrix,
                                        )
                                    }

                                    // SVG2 fr without a displaced focal point: a
                                    // concentric two-point conical.
                                    else -> {
                                        org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                            gradient.center.x,
                                            gradient.center.y,
                                            gradient.focalRadius,
                                            gradient.center.x,
                                            gradient.center.y,
                                            gradient.radius,
                                            skiaGradient,
                                            localMatrix,
                                        )
                                    }
                                }
                            }

                            else -> {
                                org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                    focal.x,
                                    focal.y,
                                    gradient.focalRadius,
                                    gradient.center.x,
                                    gradient.center.y,
                                    gradient.radius,
                                    skiaGradient,
                                    localMatrix,
                                )
                            }
                        }
                    }
                }
            return shader.asComposeShader()
        }
    }

/**
 * Skia 0.150 gradient: the ramp is interpolated in encoded sRGB, premultiplied,
 * matching the previous `GradientStyle(isPremul = true)` behaviour.
 */
private fun skiaGradient(
    colors: Array<Color4f>,
    positions: FloatArray,
    tileMode: FilterTileMode,
): Gradient =
    Gradient(
        Gradient.Colors(colors, positions, tileMode, null),
        Gradient.Interpolation(
            Gradient.Interpolation.InPremul.YES,
            Gradient.Interpolation.ColorSpace.SRGB,
            Gradient.Interpolation.HueMethod.SHORTER,
        ),
    )

private fun Color.Resolved.toColor4f(): Color4f = Color4f(r, g, b, a)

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
