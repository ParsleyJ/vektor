package com.parsleyj.vektor.render.internal.outbound

import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.RadialGradient
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.ResolvedPaint

/**
 * Android-backed gradients via `android.graphics` shaders with
 * `setLocalMatrix` for the gradientTransform / bbox mapping.
 *
 * **Known divergence:** the public Android API has no two-point
 * conical shader, so a focal radial ([ResolvedPaint.Radial.focal])
 * APPROXIMATES to the plain center radial. Skiko targets render focal
 * radials exactly.
 */
internal actual fun gradientBrush(
    gradient: ResolvedPaint.Gradient,
    srgbInterpolation: Boolean,
): Brush =
    object : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val stops =
                if (srgbInterpolation) {
                    gradient.srgbUnpremulStops()
                } else {
                    gradient.linearLightStops()
                }
            val colors = IntArray(stops.size) { stops[it].color.toArgb() }
            val positions = FloatArray(stops.size) { stops[it].offset }
            val tile = gradient.spread.toAndroidTileMode()
            val shader =
                when (gradient) {
                    is ResolvedPaint.Linear -> {
                        LinearGradient(
                            gradient.from.x,
                            gradient.from.y,
                            gradient.to.x,
                            gradient.to.y,
                            colors,
                            positions,
                            tile,
                        )
                    }

                    is ResolvedPaint.Radial -> {
                        RadialGradient(
                            gradient.center.x,
                            gradient.center.y,
                            gradient.radius,
                            colors,
                            positions,
                            tile,
                        )
                    }
                }
            shader.setLocalMatrix(gradient.transform.toAndroidMatrix())
            return shader
        }
    }

private fun SpreadMethod.toAndroidTileMode(): android.graphics.Shader.TileMode =
    when (this) {
        SpreadMethod.PAD -> android.graphics.Shader.TileMode.CLAMP
        SpreadMethod.REFLECT -> android.graphics.Shader.TileMode.MIRROR
        SpreadMethod.REPEAT -> android.graphics.Shader.TileMode.REPEAT
    }

/** Row-major 3×3 from the affine `[a c e; b d f; 0 0 1]`. */
private fun Affine.toAndroidMatrix(): Matrix =
    Matrix().apply {
        setValues(floatArrayOf(a, c, e, b, d, f, 0f, 0f, 1f))
    }
