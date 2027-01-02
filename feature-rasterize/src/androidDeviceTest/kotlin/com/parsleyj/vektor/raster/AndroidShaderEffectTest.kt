package com.parsleyj.vektor.raster

import android.os.Build
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import android.graphics.Color as AndroidColor

class AndroidShaderEffectTest {
    @Test
    fun `unused built in uniforms draw without crashing`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val program =
                """
                uniform shader content;
                uniform float4 vkBox;
                uniform float vkPixelRatio;
                half4 main(float2 p) { return content.eval(p); }
                """.trimIndent()
            val issues = mutableListOf<com.parsleyj.vektor.document.SvgIssue>()
            val picture = drawRedWithShader(program, issues)
            assertTrue(AndroidColor.red(picture.getPixel(100, 100)) > 230)
            assertTrue(issues.none { it.message.contains("shader") })
        }

    @Test
    fun `missing content warns and draws without effect`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val program = "half4 main(float2 p) { return half4(0, 0, 1, 1); }"
            val issues = mutableListOf<com.parsleyj.vektor.document.SvgIssue>()
            val picture = drawRedWithShader(program, issues)
            val pixel = picture.getPixel(100, 100)
            assertTrue(AndroidColor.red(pixel) > 230 && AndroidColor.blue(pixel) < 25)
            assertTrue(issues.any { it.message.contains("shader effect cannot bind content:") })
        }

    @Test
    fun `masked shader reports masked limitation`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 200 200">
                  <defs><mask id="m"><rect width="200" height="200" fill="white"/></mask></defs>
                  <rect width="200" height="200" fill="red" mask="url(#m)" vk:effect="test"/>
                </svg>
                """.trimIndent()
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects = shaderEffectsOf(ShaderEffectEntry("test", ShaderEffect(program)))
            val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
            val issues = mutableListOf<com.parsleyj.vektor.document.SvgIssue>()
            hardwarePicture { canvas ->
                CanvasDrawScope().draw(
                    Density(1f),
                    LayoutDirection.Ltr,
                    Canvas(canvas),
                    Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                ) {
                    prepared.draw(
                        this,
                        Affine.identity(),
                        textMeasurer = null,
                        effects = effects,
                        onIssue = issues::add,
                    )
                }
            }
            assertTrue(issues.any { it.message.contains("masked") })
        }

    @Test
    fun `backdrop reader inside shader layer reads outer pixels`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 200 200">
                  <g enable-background="new">
                    <rect width="100" height="200" fill="red"/>
                    <rect x="100" width="100" height="200" fill="lime"/>
                    <g transform="translate(30 20)" vk:effect="identity">
                      <rect x="40" y="20" width="80" height="100" vk:effect="backdrop"/>
                    </g>
                  </g>
                </svg>
                """.trimIndent()
            val identity = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val copy =
                """
                uniform shader content; uniform shader backdrop;
                half4 main(float2 p) { half4 c = backdrop.eval(p); return half4(c.rgb * 0.5, c.a); }
                """.trimIndent()
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry("identity", ShaderEffect(identity)),
                    ShaderEffectEntry("backdrop", ShaderEffect(copy)),
                )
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
            assertTrue(AndroidColor.red(picture.getPixel(80, 80)) in 115..140)
            assertTrue(AndroidColor.green(picture.getPixel(120, 80)) in 115..140)
        }

    @Test
    fun `unknown shader uniform warns instead of crashing`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 200 200">
                  <rect width="200" height="200" fill="red" vk:effect="test"/>
                </svg>
                """.trimIndent()
            val program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }"
            val effects = shaderEffectsOf(ShaderEffectEntry("test", ShaderEffect(program) { uniform("missing", 1f) }))
            val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
            val issues = mutableListOf<com.parsleyj.vektor.document.SvgIssue>()
            val picture =
                hardwarePicture { canvas ->
                    CanvasDrawScope().draw(
                        Density(1f),
                        LayoutDirection.Ltr,
                        Canvas(canvas),
                        Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
                    ) {
                        prepared.draw(
                            this,
                            Affine.identity(),
                            textMeasurer = null,
                            effects = effects,
                            onIssue = issues::add,
                        )
                    }
                }
            assertTrue(AndroidColor.red(picture.getPixel(100, 100)) > 230)
            assertTrue(issues.any { it.message.contains("shader uniform 'missing' is not declared by the program") })
        }

    @Test
    fun `backdrop reader reproduces pixels under translated and scaled group`() =
        runTest {
            if (Build.VERSION.SDK_INT < 33) {
                return@runTest
            }
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 200 200">
                  <g enable-background="new" transform="translate(20 30) scale(2)">
                    <rect width="30" height="60" fill="red" fill-opacity="0.5"/>
                    <rect x="30" width="30" height="60" fill="lime" fill-opacity="0.5"/>
                    <rect x="10" y="10" width="40" height="40" fill="blue" vk:effect="backdrop"/>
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
            val left = picture.getPixel(60, 80)
            val right = picture.getPixel(100, 80)
            assertTrue(AndroidColor.red(left) > 230 && AndroidColor.alpha(left) in 185..200)
            assertTrue(AndroidColor.green(right) > 230 && AndroidColor.alpha(right) in 185..200)
        }

    @Test
    fun `readers using the same program sample their own backdrop`() =
        runTest {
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
    fun `reader without a root receives transparent backdrop`() =
        runTest {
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
    fun `registered shader draws on a hardware canvas`() =
        runTest {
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

    private suspend fun drawRedWithShader(
        program: String,
        issues: MutableList<com.parsleyj.vektor.document.SvgIssue>,
    ): android.graphics.Bitmap {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 200 200">
              <rect width="200" height="200" fill="red" vk:effect="test"/>
            </svg>
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry("test", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc)
        return hardwarePicture { canvas ->
            CanvasDrawScope().draw(
                Density(1f),
                LayoutDirection.Ltr,
                Canvas(canvas),
                Size(HARDWARE_PICTURE_SIDE.toFloat(), HARDWARE_PICTURE_SIDE.toFloat()),
            ) {
                prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects, onIssue = issues::add)
            }
        }
    }
}
