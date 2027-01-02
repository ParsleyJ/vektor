package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient

/**
 * Skia-backed gradients: exact `localMatrix` support and exact focal
 * radials via the two-point conical shader (focal circle of radius 0
 * inside the end circle — the SVG focal model). Skia shaders convert
 * to Compose's wrapper via the official `asComposeShader`.
 */
internal actual fun gradientBrush(gradient: ResolvedPaint.Gradient): Brush =
    object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val stops = gradient.premultipliedStops()
            val skiaGradient =
                skiaGradient(
                    colors = Array(size = stops.size) { stops[it].color.toColor4f() },
                    positions = FloatArray(size = stops.size) { stops[it].offset },
                    tileMode = gradient.spread.toSkiaTileMode(),
                )
            val localMatrix = gradient.transform.toMatrix33()
            val shader =
                when (gradient) {
                    is ResolvedPaint.Linear -> {
                        org.jetbrains.skia.Shader.makeLinearGradient(
                            x0 = gradient.from.x,
                            y0 = gradient.from.y,
                            x1 = gradient.to.x,
                            y1 = gradient.to.y,
                            gradient = skiaGradient,
                            localMatrix = localMatrix,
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
                                            radius = gradient.radius,
                                            gradient = skiaGradient,
                                            localMatrix = localMatrix,
                                        )
                                    }

                                    // SVG2 fr without a displaced focal point: a
                                    // concentric two-point conical.
                                    else -> {
                                        org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                            x0 = gradient.center.x,
                                            y0 = gradient.center.y,
                                            startRadius = gradient.focalRadius,
                                            x1 = gradient.center.x,
                                            y1 = gradient.center.y,
                                            endRadius = gradient.radius,
                                            gradient = skiaGradient,
                                            localMatrix = localMatrix,
                                        )
                                    }
                                }
                            }

                            else -> {
                                org.jetbrains.skia.Shader.makeTwoPointConicalGradient(
                                    x0 = focal.x,
                                    y0 = focal.y,
                                    startRadius = gradient.focalRadius,
                                    x1 = gradient.center.x,
                                    y1 = gradient.center.y,
                                    endRadius = gradient.radius,
                                    gradient = skiaGradient,
                                    localMatrix = localMatrix,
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
        colors = Gradient.Colors(colors = colors, positions = positions, tileMode = tileMode, colorSpace = null),
        interpolation =
            Gradient.Interpolation(
                inPremul = Gradient.Interpolation.InPremul.YES,
                colorSpace = Gradient.Interpolation.ColorSpace.SRGB,
                hueMethod = Gradient.Interpolation.HueMethod.SHORTER,
            ),
    )

private fun Color.Resolved.toColor4f(): Color4f = Color4f(r = r, g = g, b = b, a = a)

private fun SpreadMethod.toSkiaTileMode(): FilterTileMode =
    when (this) {
        SpreadMethod.PAD -> FilterTileMode.CLAMP
        SpreadMethod.REFLECT -> FilterTileMode.MIRROR
        SpreadMethod.REPEAT -> FilterTileMode.REPEAT
    }
