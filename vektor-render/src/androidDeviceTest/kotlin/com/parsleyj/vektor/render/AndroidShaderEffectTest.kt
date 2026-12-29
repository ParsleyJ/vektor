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
