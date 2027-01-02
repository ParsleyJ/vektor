package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.prepareSvgUnloaded

import com.parsleyj.vektor.raster.rasterizeSvgTo

import com.parsleyj.vektor.raster.rasterizeSvg

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.ShaderEffect
import com.parsleyj.vektor.scene.ShaderEffectEntry
import com.parsleyj.vektor.scene.shaderEffectsOf
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShaderEffectRenderTest {
    @Test
    fun `identity shader preserves resolution of standard filter`() =
        runBlocking {
            val stripes =
                (0 until 24 step 2).joinToString(separator = "") { x ->
                    """<rect x="$x" width="1" height="24" fill="red"/>"""
                }
            val prefix =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 24 24">
                  <defs><filter id="f" color-interpolation-filters="sRGB">
                    <feColorMatrix type="matrix" values="1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"/>
                  </filter></defs>
                """.trimIndent()
            val filtered = """$prefix<g filter="url(#f)">$stripes</g></svg>"""
            val combined = """$prefix<g filter="url(#f)" vk:effect="identity">$stripes</g></svg>"""
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "identity",
                        effect =
                            ShaderEffect(
                                program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }",
                            ),
                    ),
                )
            val expected =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = filtered,
                        size = PixelSize(width = 480, height = 480),
                    ).bitmap
                    .toRasterPixelMap()
            val actual =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = combined,
                        size = PixelSize(width = 480, height = 480),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()
            for (x in 0 until 480) {
                RenderTestSupport.assertChannelClose(
                    expected = expected[x, 240].alpha,
                    actual = actual[x, 240].alpha,
                    eps = 0.03f,
                    message = "at x=$x",
                )
            }
        }

    @Test
    fun `identity shader preserves thin stripes at device resolution`() =
        runBlocking {
            val stripes =
                (0 until 24 step 2).joinToString(separator = "") { x ->
                    """<rect x="$x" width="1" height="24" fill="red"/>"""
                }
            val prefix = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 24 24">"""
            val plain = "$prefix$stripes</svg>"
            val filtered = """$prefix<g vk:effect="identity">$stripes</g></svg>"""
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        name = "identity",
                        effect =
                            ShaderEffect(
                                program = "uniform shader content; half4 main(float2 p) { return content.eval(p); }",
                            ),
                    ),
                )
            val expected =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = plain,
                        size = PixelSize(width = 480, height = 480),
                    ).bitmap
                    .toRasterPixelMap()
            val actual =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = filtered,
                        size = PixelSize(width = 480, height = 480),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()
            for (x in 0 until 480) {
                RenderTestSupport.assertChannelClose(
                    expected = expected[x, 240].alpha,
                    actual = actual[x, 240].alpha,
                    eps = 0.03f,
                    message = "at x=$x",
                )
            }
        }

    @Test
    fun `feImage fragment does not run its shader`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <defs>
                    <rect id="fragment" width="32" height="32" fill="red" vk:effect="blue"/>
                    <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="32" height="32">
                      <feImage href="#fragment"/>
                    </filter>
                  </defs>
                  <rect width="32" height="32" filter="url(#f)"/>
                </svg>
                """.trimIndent()
            val program = "uniform shader content; half4 main(float2 p) { return half4(0, 0, 1, 1) * content.eval(p).a; }"
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "blue", effect = ShaderEffect(program = program)))
            val pixel =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                    ).bitmap
                    .toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.blue < 0.1f, message = "expected red fragment: $pixel")
        }

    @Test
    fun `registry detects animated effects nested in a projected tree`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><g><rect width="32" height="32" vk:effect="pulse"/></g></svg>
                """.trimIndent()
            val tree = VektorRasterizer.prepareSvgUnloaded(document = VektorParser.parse(xml = svg).doc).tree
            val animated =
                shaderEffectsOf(ShaderEffectEntry(name = "pulse", effect = ShaderEffect(program = "", animated = true)))
            val static = shaderEffectsOf(ShaderEffectEntry(name = "pulse", effect = ShaderEffect(program = "")))
            assertTrue(actual = animated.hasAnimatedEffect(tree = tree))
            assertTrue(actual = !static.hasAnimatedEffect(tree = tree))
            assertTrue(actual = !shaderEffectsOf().hasAnimatedEffect(tree = tree))
        }

    @Test
    fun `rasterizeSvg forwards explicit shader time`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="time"/></svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                uniform float vkTime;
                half4 main(float2 p) { return half4(vkTime, 0, 0, content.eval(p).a); }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "time", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                    timeSeconds = 0.75f,
                )
            assertTrue(actual = result.bitmap.toRasterPixelMap()[16, 16].red in 0.73f..0.77f)
        }

    @Test
    fun `explicit time reaches the shader and its uniform scope`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="time"/></svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float vkTime;
            half4 main(float2 p) { return half4(vkTime, 0, 0, content.eval(p).a); }
            """.trimIndent()
        var observed = -1f
        val effects =
            shaderEffectsOf(
                ShaderEffectEntry(
                    name = "time",
                    effect =
                        ShaderEffect(program = program) {
                            observed =
                                timeSeconds
                        },
                ),
            )
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(
                scope = this,
                fit = Affine.identity(),
                textMeasurer = null,
                effects = effects,
                timeSeconds = 0.5f,
            )
        }
        assertEquals(expected = 0.5f, actual = observed)
        assertTrue(actual = bitmap.toPixelMap()[16, 16].red in 0.48f..0.52f)
    }

    @Test
    fun `shader effects inside clips are ignored`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <clipPath id="c"><rect width="32" height="32" vk:effect="hide"/></clipPath>
                  <rect width="32" height="32" fill="red" clip-path="url(#c)"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) { return content.eval(p) * 0; }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "hide", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.alpha > 0.9f, message = "expected visible red, got $pixel")
        }

    @Test
    fun `shader effects inside patterns are ignored`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <pattern id="p" patternUnits="userSpaceOnUse" width="8" height="8">
                    <rect width="8" height="8" fill="red" vk:effect="hide"/>
                  </pattern>
                  <rect width="32" height="32" fill="url(#p)"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) { return content.eval(p) * 0; }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "hide", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.alpha > 0.9f, message = "expected visible red, got $pixel")
            assertTrue(actual = result.issues.isEmpty(), message = "expected no shader issue, got ${result.issues}")
        }

    @Test
    fun `shader effects inside markers are ignored`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <marker id="m" markerUnits="userSpaceOnUse" markerWidth="10" markerHeight="10">
                    <rect width="10" height="10" fill="red" vk:effect="hide"/>
                  </marker>
                  <path d="M 12 12 L 24 12" fill="none" marker-start="url(#m)"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) { return content.eval(p) * 0; }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "hide", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.alpha > 0.9f, message = "expected visible red, got $pixel")
        }

    @Test
    fun `shader effects inside masks are ignored`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <mask id="m"><rect width="32" height="32" fill="white" vk:effect="hide"/></mask>
                  <rect width="32" height="32" fill="red" mask="url(#m)"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) { return content.eval(p) * 0; }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "hide", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.alpha > 0.9f, message = "expected visible red, got $pixel")
        }

    @Test
    fun `shader reads encoded sRGB despite linear filter interpolation`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <rect width="32" height="32" fill="#808080" color-interpolation-filters="linearRGB" vk:effect="halve"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) {
                    half4 c = content.eval(p);
                    return half4(c.rgb * 0.5, c.a);
                }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "halve", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red in 0.23f..0.27f, message = "expected encoded midpoint halved, got $pixel")
        }

    @Test
    fun `pixel ratio uses geometric mean for nonuniform scaling`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 16 16"><rect width="16" height="16" fill="red" vk:effect="ratio"/></svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float vkPixelRatio;
            half4 main(float2 p) { return half4(vkPixelRatio / 2, 0, 0, content.eval(p).a); }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "ratio", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 64, height = 32)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 64f, height = 32f),
        ) {
            prepared.draw(scope = this, fit = Affine.scale(sx = 4f, sy = 1f), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 8]
        assertTrue(actual = pixel.red > 0.95f, message = "expected ratio 2, got $pixel")
    }

    @Test
    fun `shader without required content reports an issue and keeps its input`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="bad"/></svg>
            """.trimIndent()
        val program = "half4 main(float2 p) { return half4(0, 0, 1, 1); }"
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "bad", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        val issues = mutableListOf<SvgIssue>()
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(
                scope = this,
                fit = Affine.identity(),
                textMeasurer = null,
                effects = effects,
                onIssue = issues::add,
            )
        }
        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(actual = pixel.red > 0.9f && pixel.blue < 0.1f, message = "expected red, got $pixel")
        assertEquals(expected = 1, actual = issues.size)
    }

    @Test
    fun `encoded rasterizer outputs use the registered effects`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="swap"/></svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) {
                    half4 c = content.eval(p);
                    return half4(c.b, c.g, c.r, c.a);
                }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))
            val document = VektorParser.parse(xml = svg).doc
            val outputs =
                listOf(
                    VektorRasterizer.rasterizeToPng(
                        document = document,
                        size = PixelSize(width = 32, height = 32),
                        effects = effects,
                    ),
                    VektorRasterizer.rasterizeTo(
                        document = document,
                        size = PixelSize(width = 32, height = 32),
                        format = ImageFormat.PNG,
                        effects = effects,
                    ),
                    VektorRasterizer.rasterizeSvgTo(
                        xml = svg,
                        size = PixelSize(width = 32, height = 32),
                        format = ImageFormat.PNG,
                        effects = effects,
                    ),
                )
            for (output in outputs) {
                val pixel = ImageIO.read(ByteArrayInputStream(output)).getRGB(16, 16)
                assertEquals(expected = 0xff0000ff.toInt(), actual = pixel)
            }
        }

    @Test
    fun `uniform scope bounds include document transforms but not view fit`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32">
              <g transform="translate(10 5)"><rect x="4" y="3" width="8" height="6" fill="red" vk:effect="box"/></g>
            </svg>
            """.trimIndent()
        var observed: Rect? = null
        val program =
            """
            uniform shader content;
            half4 main(float2 p) { return content.eval(p); }
            """.trimIndent()
        val effects =
            shaderEffectsOf(
                ShaderEffectEntry(
                    name = "box",
                    effect =
                        ShaderEffect(program = program) {
                            observed =
                                bounds
                        },
                ),
            )
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 64, height = 64)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 64f, height = 64f),
        ) {
            prepared.draw(scope = this, fit = Affine.scale(sx = 2f, sy = 2f), textMeasurer = null, effects = effects)
        }

        assertEquals(expected = Rect(x = 14f, y = 8f, width = 8f, height = 6f), actual = observed)
    }

    @Test
    fun `rasterizeSvg uses the registered effects`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="swap"/></svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) {
                    half4 c = content.eval(p);
                    return half4(c.b, c.g, c.r, c.a);
                }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = svg,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.blue > 0.9f && pixel.red < 0.1f, message = "expected blue, got $pixel")
        }

    @Test
    fun `shader sees the result of the preceding filter`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <filter id="f" color-interpolation-filters="sRGB">
                    <feColorMatrix type="matrix" values="0 0 0 0 0  1 0 0 0 0  0 0 0 0 0  0 0 0 1 0"/>
                  </filter>
                  <rect width="32" height="32" fill="red" filter="url(#f)" vk:effect="swap"/>
                </svg>
                """.trimIndent()
            val program =
                """
                uniform shader content;
                half4 main(float2 p) {
                    half4 c = content.eval(p);
                    return half4(c.r, c.b, c.g, c.a);
                }
                """.trimIndent()
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))

            val result =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(
                actual = pixel.blue > 0.9f && pixel.red < 0.1f && pixel.green < 0.1f,
                message = "expected blue, got $pixel",
            )
        }

    @Test
    fun `the same unknown effect is reported once per draw`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <rect width="16" height="32" fill="red" vk:effect="missing"/>
                  <rect x="16" width="16" height="32" fill="red" vk:effect="missing"/>
                </svg>
                """.trimIndent()

            val result =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = 32, height = 32),
                )
            assertEquals(expected = 1, actual = result.issues.count { it.message.contains(other = "missing") })
        }

    @Test
    fun `rasterize uses the registered effects`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <rect width="32" height="32" fill="red" vk:effect="swap"/>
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
            val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))

            val result =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = 32, height = 32),
                    effects = effects,
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.blue > 0.9f && pixel.red < 0.1f, message = "expected blue, got $pixel")
        }

    @Test
    fun `invalid shader reports a compile issue and draws its content unchanged`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32">
              <rect width="32" height="32" fill="red" vk:effect="broken"/>
            </svg>
            """.trimIndent()
        val effects =
            shaderEffectsOf(
                ShaderEffectEntry(name = "broken", effect = ShaderEffect(program = "not valid shader source")),
            )
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        val issues = mutableListOf<SvgIssue>()
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(
                scope = this,
                fit = Affine.identity(),
                textMeasurer = null,
                effects = effects,
                onIssue = issues::add,
            )
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(actual = pixel.red > 0.9f && pixel.blue < 0.1f, message = "expected red, got $pixel")
        assertEquals(expected = 1, actual = issues.size)
        assertTrue(actual = issues.single().message.contains(other = "error", ignoreCase = true))
    }

    @Test
    fun `unknown shader reports a warning and draws its content unchanged`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32">
                  <rect width="32" height="32" fill="red" vk:effect="missing"/>
                </svg>
                """.trimIndent()

            val result =
                VektorRasterizer.rasterize(
                    document = VektorParser.parse(xml = svg).doc,
                    size = PixelSize(width = 32, height = 32),
                )
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(actual = pixel.red > 0.9f && pixel.blue < 0.1f, message = "expected red, got $pixel")
            assertEquals(expected = 1, actual = result.issues.size)
            assertTrue(
                actual =
                    result.issues
                        .single()
                        .message
                        .contains(other = "missing"),
            )
        }

    @Test
    fun `pixel ratio reflects device scaling`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 16 16">
              <rect width="16" height="16" fill="red" vk:effect="ratio"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float vkPixelRatio;
            half4 main(float2 p) {
                return half4(vkPixelRatio / 4, 0, 0, content.eval(p).a);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "ratio", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 64, height = 64)
        CanvasDrawScope().draw(
            density = Density(density = 2f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 64f, height = 64f),
        ) {
            scale(scale = 2f, pivot = Offset.Zero) {
                prepared.draw(
                    scope = this,
                    fit = Affine.scale(sx = 2f, sy = 2f),
                    textMeasurer = null,
                    effects = effects,
                )
            }
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(actual = pixel.red > 0.95f, message = "expected ratio 4, got $pixel")
    }

    @Test
    fun `box coordinates span the node under fit and device scaling`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 16 16">
              <rect x="4" y="4" width="8" height="8" fill="red" vk:effect="box"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float4 vkBox;
            half4 main(float2 p) {
                float2 uv = (p - vkBox.xy) / vkBox.zw;
                return half4(uv.x, uv.y, 0, content.eval(p).a);
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "box", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 64, height = 64)
        CanvasDrawScope().draw(
            density = Density(density = 2f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 64f, height = 64f),
        ) {
            scale(scale = 2f, pivot = Offset.Zero) {
                prepared.draw(
                    scope = this,
                    fit = Affine.scale(sx = 2f, sy = 2f),
                    textMeasurer = null,
                    effects = effects,
                )
            }
        }

        val pixels = bitmap.toPixelMap()
        val topLeft = pixels[20, 20]
        val bottomRight = pixels[43, 43]
        assertTrue(actual = topLeft.red in 0.1f..0.2f && topLeft.green in 0.1f..0.2f, message = "near start: $topLeft")
        assertTrue(
            actual = bottomRight.red in 0.8f..0.9f && bottomRight.green in 0.8f..0.9f,
            message = "near end: $bottomRight",
        )
    }

    @Test
    fun `draw time uniform reaches the registered program`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32">
              <rect width="32" height="32" fill="red" vk:effect="tint"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform float amount;
            half4 main(float2 p) {
                half4 c = content.eval(p);
                return half4(c.r * amount, 0, c.r * (1 - amount), c.a);
            }
            """.trimIndent()
        val effects =
            shaderEffectsOf(
                ShaderEffectEntry(
                    name = "tint",
                    effect =
                        ShaderEffect(program = program) {
                            uniform(name = "amount", value = 0.25f)
                        },
                ),
            )
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(scope = this, fit = Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(
            actual = pixel.red in 0.23f..0.27f && pixel.blue in 0.73f..0.77f,
            message = "expected purple, got $pixel",
        )
    }

    @Test
    fun `unbound backdrop evaluates as transparent`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32">
              <rect width="32" height="32" fill="red" vk:effect="backdrop"/>
            </svg>
            """.trimIndent()
        val program =
            """
            uniform shader content;
            uniform shader backdrop;
            half4 main(float2 p) {
                half4 b = backdrop.eval(p);
                return half4(b.rgb, 1 - b.a) * content.eval(p).a;
            }
            """.trimIndent()
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "backdrop", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(scope = this, fit = Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(
            actual = pixel.red < 0.1f && pixel.green < 0.1f && pixel.blue < 0.1f && pixel.alpha > 0.9f,
            message = "expected opaque black from transparent backdrop, got $pixel",
        )
    }

    @Test
    fun `registered shader changes the pixels of its own content`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32">
              <rect width="32" height="32" fill="red" vk:effect="swap"/>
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
        val effects = shaderEffectsOf(ShaderEffectEntry(name = "swap", effect = ShaderEffect(program = program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(document = runBlocking { VektorParser.parse(xml = svg).doc })
        val bitmap = ImageBitmap(width = 32, height = 32)
        CanvasDrawScope().draw(
            density = Density(density = 1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(image = bitmap),
            size = Size(width = 32f, height = 32f),
        ) {
            prepared.draw(scope = this, fit = Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(actual = pixel.blue > 0.9f && pixel.red < 0.1f, message = "expected blue, got $pixel")
    }
}
