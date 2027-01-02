package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.render.toRasterPixelMap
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
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf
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
                (0 until 24 step 2).joinToString("") { x ->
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
                    ShaderEffectEntry("identity", ShaderEffect("uniform shader content; half4 main(float2 p) { return content.eval(p); }")),
                )
            val expected = VektorRasterizer.rasterizeSvg(filtered, PixelSize(480, 480)).bitmap.toRasterPixelMap()
            val actual = VektorRasterizer.rasterizeSvg(combined, PixelSize(480, 480), effects = effects).bitmap.toRasterPixelMap()
            for (x in 0 until 480) {
                RenderTestSupport.assertChannelClose(expected[x, 240].alpha, actual[x, 240].alpha, eps = 0.03f, message = "at x=$x")
            }
        }

    @Test
    fun `identity shader preserves thin stripes at device resolution`() =
        runBlocking {
            val stripes =
                (0 until 24 step 2).joinToString("") { x ->
                    """<rect x="$x" width="1" height="24" fill="red"/>"""
                }
            val prefix = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 24 24">"""
            val plain = "$prefix$stripes</svg>"
            val filtered = """$prefix<g vk:effect="identity">$stripes</g></svg>"""
            val effects =
                shaderEffectsOf(
                    ShaderEffectEntry(
                        "identity",
                        ShaderEffect(
                            "uniform shader content; half4 main(float2 p) { return content.eval(p); }",
                        ),
                    ),
                )
            val expected = VektorRasterizer.rasterizeSvg(plain, PixelSize(480, 480)).bitmap.toRasterPixelMap()
            val actual = VektorRasterizer.rasterizeSvg(filtered, PixelSize(480, 480), effects = effects).bitmap.toRasterPixelMap()
            for (x in 0 until 480) {
                RenderTestSupport.assertChannelClose(expected[x, 240].alpha, actual[x, 240].alpha, eps = 0.03f, message = "at x=$x")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("blue", ShaderEffect(program)))
            val pixel = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects).bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.blue < 0.1f, "expected red fragment: $pixel")
        }

    @Test
    fun `registry detects animated effects nested in a projected tree`() =
        runBlocking {
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                     viewBox="0 0 32 32"><g><rect width="32" height="32" vk:effect="pulse"/></g></svg>
                """.trimIndent()
            val tree = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc).tree
            val animated = shaderEffectsOf(ShaderEffectEntry("pulse", ShaderEffect("", animated = true)))
            val static = shaderEffectsOf(ShaderEffectEntry("pulse", ShaderEffect("")))
            assertTrue(animated.hasAnimatedEffect(tree))
            assertTrue(!static.hasAnimatedEffect(tree))
            assertTrue(!shaderEffectsOf().hasAnimatedEffect(tree))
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
            val effects = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects, timeSeconds = 0.75f)
            assertTrue(result.bitmap.toRasterPixelMap()[16, 16].red in 0.73f..0.77f)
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
        val effects = shaderEffectsOf(ShaderEffectEntry("time", ShaderEffect(program) { observed = timeSeconds }))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects, timeSeconds = 0.5f)
        }
        assertEquals(0.5f, observed)
        assertTrue(bitmap.toPixelMap()[16, 16].red in 0.48f..0.52f)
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
            val effects = shaderEffectsOf(ShaderEffectEntry("hide", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.alpha > 0.9f, "expected visible red, got $pixel")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("hide", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.alpha > 0.9f, "expected visible red, got $pixel")
            assertTrue(result.issues.isEmpty(), "expected no shader issue, got ${result.issues}")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("hide", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.alpha > 0.9f, "expected visible red, got $pixel")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("hide", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.alpha > 0.9f, "expected visible red, got $pixel")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("halve", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red in 0.23f..0.27f, "expected encoded midpoint halved, got $pixel")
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
        val effects = shaderEffectsOf(ShaderEffectEntry("ratio", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(64, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 32f)) {
            prepared.draw(this, Affine.scale(4f, 1f), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 8]
        assertTrue(pixel.red > 0.95f, "expected ratio 2, got $pixel")
    }

    @Test
    fun `shader without required content reports an issue and keeps its input`() {
        val svg =
            """
            <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
                 viewBox="0 0 32 32"><rect width="32" height="32" fill="red" vk:effect="bad"/></svg>
            """.trimIndent()
        val program = "half4 main(float2 p) { return half4(0, 0, 1, 1); }"
        val effects = shaderEffectsOf(ShaderEffectEntry("bad", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        val issues = mutableListOf<SvgIssue>()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects, onIssue = issues::add)
        }
        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(pixel.red > 0.9f && pixel.blue < 0.1f, "expected red, got $pixel")
        assertEquals(1, issues.size)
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
            val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
            val document = VektorParser.parse(svg).doc
            val outputs =
                listOf(
                    VektorRasterizer.rasterizeToPng(document, PixelSize(32, 32), effects = effects),
                    VektorRasterizer.rasterizeTo(document, PixelSize(32, 32), ImageFormat.PNG, effects = effects),
                    VektorRasterizer.rasterizeSvgTo(svg, PixelSize(32, 32), ImageFormat.PNG, effects = effects),
                )
            for (output in outputs) {
                val pixel = ImageIO.read(ByteArrayInputStream(output)).getRGB(16, 16)
                assertEquals(0xff0000ff.toInt(), pixel)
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
        val effects = shaderEffectsOf(ShaderEffectEntry("box", ShaderEffect(program) { observed = bounds }))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(64, 64)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 64f)) {
            prepared.draw(this, Affine.scale(2f, 2f), textMeasurer = null, effects = effects)
        }

        assertEquals(Rect(14f, 8f, 8f, 6f), observed)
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
            val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
            val result = VektorRasterizer.rasterizeSvg(svg, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f, "expected blue, got $pixel")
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
            val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))

            val result = VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f && pixel.green < 0.1f, "expected blue, got $pixel")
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

            val result = VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(32, 32))
            assertEquals(1, result.issues.count { it.message.contains("missing") })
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
            val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))

            val result = VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(32, 32), effects = effects)
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f, "expected blue, got $pixel")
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
        val effects = shaderEffectsOf(ShaderEffectEntry("broken", ShaderEffect("not valid shader source")))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        val issues = mutableListOf<SvgIssue>()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects, onIssue = issues::add)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(pixel.red > 0.9f && pixel.blue < 0.1f, "expected red, got $pixel")
        assertEquals(1, issues.size)
        assertTrue(issues.single().message.contains("error", ignoreCase = true))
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

            val result = VektorRasterizer.rasterize(VektorParser.parse(svg).doc, PixelSize(32, 32))
            val pixel = result.bitmap.toRasterPixelMap()[16, 16]
            assertTrue(pixel.red > 0.9f && pixel.blue < 0.1f, "expected red, got $pixel")
            assertEquals(1, result.issues.size)
            assertTrue(
                result.issues
                    .single()
                    .message
                    .contains("missing"),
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
        val effects = shaderEffectsOf(ShaderEffectEntry("ratio", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(64, 64)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 64f)) {
            scale(2f, pivot = Offset.Zero) {
                prepared.draw(this, Affine.scale(2f, 2f), textMeasurer = null, effects = effects)
            }
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(pixel.red > 0.95f, "expected ratio 4, got $pixel")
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
        val effects = shaderEffectsOf(ShaderEffectEntry("box", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(64, 64)
        CanvasDrawScope().draw(Density(2f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 64f)) {
            scale(2f, pivot = Offset.Zero) {
                prepared.draw(this, Affine.scale(2f, 2f), textMeasurer = null, effects = effects)
            }
        }

        val pixels = bitmap.toPixelMap()
        val topLeft = pixels[20, 20]
        val bottomRight = pixels[43, 43]
        assertTrue(topLeft.red in 0.1f..0.2f && topLeft.green in 0.1f..0.2f, "near start: $topLeft")
        assertTrue(bottomRight.red in 0.8f..0.9f && bottomRight.green in 0.8f..0.9f, "near end: $bottomRight")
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
        val effects = shaderEffectsOf(ShaderEffectEntry("tint", ShaderEffect(program) { uniform("amount", 0.25f) }))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(pixel.red in 0.23f..0.27f && pixel.blue in 0.73f..0.77f, "expected purple, got $pixel")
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
        val effects = shaderEffectsOf(ShaderEffectEntry("backdrop", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(
            pixel.red < 0.1f && pixel.green < 0.1f && pixel.blue < 0.1f && pixel.alpha > 0.9f,
            "expected opaque black from transparent backdrop, got $pixel",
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
        val effects = shaderEffectsOf(ShaderEffectEntry("swap", ShaderEffect(program)))
        val prepared = VektorRasterizer.prepareSvgUnloaded(runBlocking { VektorParser.parse(svg).doc })
        val bitmap = ImageBitmap(32, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(32f, 32f)) {
            prepared.draw(this, Affine.identity(), textMeasurer = null, effects = effects)
        }

        val pixel = bitmap.toPixelMap()[16, 16]
        assertTrue(pixel.blue > 0.9f && pixel.red < 0.1f, "expected blue, got $pixel")
    }
}
