package com.parsleyj.vektor.render

import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import android.graphics.Color as AndroidColor

class AndroidShaderEffectTest {
    @Test
    fun `backdrop reader reproduces pixels under translated and scaled group`() = runTest {
        if (Build.VERSION.SDK_INT < 33) {
            return@runTest
        }
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 200 200">
              <g enable-background="new" transform="translate(20 30) scale(2)">
                <rect width="60" height="60" fill="red" fill-opacity="0.5"/>
                <rect width="60" height="60" fill="blue" vk:effect="backdrop"/>
              </g>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform shader backdrop;
            half4 main(float2 p) { return backdrop.eval(p); }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("backdrop", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        val picture =
            hardwarePicture { canvas ->
                CanvasDrawScope().draw(
                    Density(1f),
                    LayoutDirection.Ltr,
                    Canvas(canvas),
                    Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                ) {
                    prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
                }
            }
        val pixel = picture.getPixel(70, 80)
        assertTrue(AndroidColor.red(pixel) > 230 && AndroidColor.alpha(pixel) in 185..200)
    }

    @Test
    fun `readers using the same program sample their own backdrop`() = runTest {
        if (Build.VERSION.SDK_INT < 33) {
            return@runTest
        }
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 200 200">
              <g enable-background="new">
                <rect width="100" height="200" fill="red"/>
                <rect x="100" width="100" height="200" fill="lime"/>
                <rect width="100" height="200" fill="blue" vk:effect="backdrop"/>
                <rect x="100" width="100" height="200" fill="blue" vk:effect="backdrop"/>
              </g>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform shader backdrop;
            half4 main(float2 p) {
                half4 c = backdrop.eval(p);
                return half4(c.rgb * 0.5, c.a);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("backdrop", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        val picture =
            hardwarePicture { canvas ->
                CanvasDrawScope().draw(
                    Density(1f),
                    LayoutDirection.Ltr,
                    Canvas(canvas),
                    Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                ) {
                    prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
                }
            }
        val left = picture.getPixel(50, 100)
        val right = picture.getPixel(150, 100)
        assertTrue(AndroidColor.red(left) in 115..140 && AndroidColor.green(left) < 25)
        assertTrue(AndroidColor.green(right) in 115..140 && AndroidColor.red(right) < 25)
    }

    @Test
    fun `reader without a root receives transparent backdrop`() = runTest {
        if (Build.VERSION.SDK_INT < 33) {
            return@runTest
        }
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 200 200">
              <rect width="200" height="200" fill="red" vk:effect="backdrop"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform shader backdrop;
            half4 main(float2 p) {
                half a = backdrop.eval(p).a;
                return half4(a, 0, 1 - a, 1);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("backdrop", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        val picture =
            hardwarePicture { canvas ->
                CanvasDrawScope().draw(
                    Density(1f),
                    LayoutDirection.Ltr,
                    Canvas(canvas),
                    Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                ) {
                    prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
                }
            }
        val pixel = picture.getPixel(100, 100)
        assertTrue(AndroidColor.blue(pixel) > 230 && AndroidColor.red(pixel) < 25)
    }

    @Test
    fun `registered shader draws on a hardware canvas`() = runTest {
        if (Build.VERSION.SDK_INT < 33) {
            return@runTest
        }
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 200 200">
              <rect width="200" height="200" fill="red" vk:effect="swap"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                return half4(c.b, c.g, c.r, c.a);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        val picture =
            hardwarePicture { canvas ->
                CanvasDrawScope().draw(
                    Density(1f),
                    LayoutDirection.Ltr,
                    Canvas(canvas),
                    Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                ) {
                    prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
                }
            }

        val pixel = picture.getPixel(HARDWARE_PICTURE_SIDE / 2, HARDWARE_PICTURE_SIDE / 2)
        assertTrue(AndroidColor.blue(pixel) > 230 && AndroidColor.red(pixel) < 25)
    }
}
