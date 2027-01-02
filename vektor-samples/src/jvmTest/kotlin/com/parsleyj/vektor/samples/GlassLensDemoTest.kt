package com.parsleyj.vektor.samples

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.render.ShaderEffect
import com.parsleyj.vektor.render.ShaderEffectEntry
import com.parsleyj.vektor.render.shaderEffectsOf
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class GlassLensDemoTest {
    @Test
    fun `mosaic rounded corners match its tool shape`() =
        runBlocking {
            val mosaic =
                initialGlassTools().first { it.effect == "mosaic" }.copy(
                    center = Offset(0.5f, 0.5f),
                    shape = ToolShape.Rectangle(Offset(45f / 360f, 45f / 240f), 12f / 240f),
                )
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <defs><linearGradient id="g"><stop offset="0" stop-color="black"/><stop offset="1" stop-color="white"/></linearGradient></defs>
                  <g enable-background="new"><rect width="360" height="240" fill="url(#g)"/>$MOSAIC_RECT</g>
                </svg>
            """
            val result = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = glassToolEffects(listOf(mosaic)))
            val plain = VektorRasterizer.rasterizeSvg(document.replace(MOSAIC_RECT, ""), PixelSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[180, 120], result.bitmap.toRasterPixelMap()[180, 120])
            assertEquals(plain.bitmap.toRasterPixelMap()[223, 163], result.bitmap.toRasterPixelMap()[223, 163])
            assertEquals(null, hitTool(listOf(mosaic), Offset(223.5f / 360f, 163.5f / 240f), 1.5f))
        }

    @Test
    fun `tool registration uses the supplied program regardless of its name`() =
        runBlocking {
            val program = """
                uniform shader content;
                uniform float2 center;
                uniform float radius;
                half4 main(float2 p) { return half4(center.x, radius, 0.0, 1.0) * content.eval(p).a; }
            """
            val tool = DraggableTool("custom", ToolShape.Circle(0.25f), Offset(0.5f, 0.5f), program, animated = true)
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <rect width="360" height="240" fill="white" vk:effect="custom"/>
                </svg>
            """
            val result = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = glassToolEffects(listOf(tool)))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            val pixel = result.bitmap.toRasterPixelMap()[100, 100]
            assertTrue(pixel.red > pixel.green && pixel.green > pixel.blue)
        }

    @Test
    fun `lens halo darkens its backdrop and is draggable`() =
        runBlocking {
            val tools = initialGlassTools()
            val result = VektorRasterizer.rasterizeSvg(lensDocument, PixelSize(360, 240), effects = glassToolEffects(tools), timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(lensDocument.replace(LENS_RECT, ""), PixelSize(360, 240))
            val halo = result.bitmap.toRasterPixelMap()[237, 120]
            val background = plain.bitmap.toRasterPixelMap()[237, 120]
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertTrue(halo.red + halo.green + halo.blue < background.red + background.green + background.blue)
            assertEquals("lens", hitTool(tools, Offset(237.5f / 360f, 120.5f / 240f), 1.5f)?.effect)
        }

    @Test
    fun `ripple has the same document-space effect at double resolution`() =
        runBlocking {
            val document = GLASS_LENS_DOCUMENT.replace(FROST_RECT, "").replace(MOSAIC_RECT, "").replace(LENS_RECT, "")
            val effects = glassToolEffects(initialGlassTools())
            val normal = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = effects, timeSeconds = 0f)
            val doubled = VektorRasterizer.rasterizeSvg(document, PixelSize(720, 480), effects = effects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(document.replace(RIPPLE_RECT, ""), PixelSize(360, 240))
            assertTrue(normal.issues.isEmpty(), "issues: ${normal.issues}")
            assertTrue(doubled.issues.isEmpty(), "issues: ${doubled.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[293, 195], normal.bitmap.toRasterPixelMap()[293, 195])
            assertClose(normal.bitmap.toRasterPixelMap()[293, 195], doubled.bitmap.toRasterPixelMap()[587, 391])
        }

    @Test
    fun `ripple displacement keeps its document-space size in scaled shader coordinates`() =
        runBlocking {
            val ripple = initialGlassTools().first { it.effect == "ripple" }.copy(center = Offset(0.5f, 0.5f))
            val effects = glassToolEffects(listOf(ripple))
            val normal = VektorRasterizer.rasterizeSvg(rippleStripeDocument(1), PixelSize(360, 240), effects = effects)
            val doubled = VektorRasterizer.rasterizeSvg(rippleStripeDocument(2), PixelSize(720, 480), effects = effects)
            assertTrue(normal.issues.isEmpty(), "issues: ${normal.issues}")
            assertTrue(doubled.issues.isEmpty(), "issues: ${doubled.issues}")
            assertClose(normal.bitmap.toRasterPixelMap()[194, 120], doubled.bitmap.toRasterPixelMap()[389, 241], tolerance = 0.08f)
        }

    @Test
    fun `frost blur keeps its document-space spread in scaled shader coordinates`() =
        runBlocking {
            val frost = initialGlassTools().first { it.effect == "frost" }.copy(center = Offset(0.5f, 0.5f))
            val effects = glassToolEffects(listOf(frost))
            val normal = VektorRasterizer.rasterizeSvg(frostStripeDocument(1), PixelSize(360, 240), effects = effects)
            val doubled = VektorRasterizer.rasterizeSvg(frostStripeDocument(2), PixelSize(720, 480), effects = effects)
            assertTrue(normal.issues.isEmpty(), "issues: ${normal.issues}")
            assertTrue(doubled.issues.isEmpty(), "issues: ${doubled.issues}")
            assertClose(normal.bitmap.toRasterPixelMap()[188, 120], doubled.bitmap.toRasterPixelMap()[377, 241], tolerance = 0.05f)
        }

    @Test
    fun `frost has the same document-space blur at double resolution`() =
        runBlocking {
            val document = GLASS_LENS_DOCUMENT.replace(MOSAIC_RECT, "").replace(RIPPLE_RECT, "").replace(LENS_RECT, "")
            val effects = glassToolEffects(initialGlassTools())
            val normal = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = effects, timeSeconds = 0f)
            val doubled = VektorRasterizer.rasterizeSvg(document, PixelSize(720, 480), effects = effects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(document.replace(FROST_RECT, ""), PixelSize(360, 240))
            assertTrue(normal.issues.isEmpty(), "issues: ${normal.issues}")
            assertTrue(doubled.issues.isEmpty(), "issues: ${doubled.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[85, 55], normal.bitmap.toRasterPixelMap()[85, 55])
            assertClose(normal.bitmap.toRasterPixelMap()[85, 55], doubled.bitmap.toRasterPixelMap()[171, 111])
        }

    @Test
    fun `ripple rings animate on a flat backdrop`() =
        runBlocking {
            val ripple = initialGlassTools().first { it.effect == "ripple" }.copy(center = Offset(0.5f, 0.5f))
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <g enable-background="new"><rect width="360" height="240" fill="#808080"/>$RIPPLE_RECT</g>
                </svg>
            """
            val effects = glassToolEffects(listOf(ripple))
            val first = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = effects, timeSeconds = 0f)
            val later = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = effects, timeSeconds = 0.4f)
            assertTrue(first.issues.isEmpty(), "issues: ${first.issues}")
            assertTrue(later.issues.isEmpty(), "issues: ${later.issues}")
            assertNotEquals(first.bitmap.toRasterPixelMap()[200, 120], later.bitmap.toRasterPixelMap()[200, 120])
        }

    @Test
    fun `frost spreads a fine line at least five units`() =
        runBlocking {
            val frost = initialGlassTools().first { it.effect == "frost" }.copy(center = Offset(0.5f, 0.5f))
            val stripe = """<rect x="180" y="0" width="1" height="240" fill="white"/>"""
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <g enable-background="new"><rect width="360" height="240" fill="black"/>$stripe$FROST_RECT</g>
                </svg>
            """
            val striped = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = glassToolEffects(listOf(frost)))
            val black =
                VektorRasterizer.rasterizeSvg(
                    document.replace(stripe, ""),
                    PixelSize(360, 240),
                    effects = glassToolEffects(listOf(frost)),
                )
            assertTrue(striped.issues.isEmpty(), "issues: ${striped.issues}")
            assertTrue(striped.bitmap.toRasterPixelMap()[185, 120].red > black.bitmap.toRasterPixelMap()[185, 120].red)
        }

    @Test
    fun `lens over mosaic reads the mosaic backdrop`() =
        runBlocking {
            val center = Offset(54f / 360f, 200f / 240f)
            val tools = initialGlassTools().map { it.copy(center = center) }
            val document = GLASS_LENS_DOCUMENT.replace(FROST_RECT, "").replace(RIPPLE_RECT, "")
            val stacked = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = glassToolEffects(tools), timeSeconds = 0f)
            val mosaic =
                VektorRasterizer.rasterizeSvg(
                    document.replace(LENS_RECT, ""),
                    PixelSize(360, 240),
                    effects = glassToolEffects(tools),
                    timeSeconds = 0f,
                )
            val plain = VektorRasterizer.rasterizeSvg(document.replace(MOSAIC_RECT, "").replace(LENS_RECT, ""), PixelSize(360, 240))
            assertTrue(stacked.issues.isEmpty(), "issues: ${stacked.issues}")
            assertTrue(mosaic.issues.isEmpty(), "issues: ${mosaic.issues}")
            val pixel = stacked.bitmap.toRasterPixelMap()[54, 200]
            assertNotEquals(plain.bitmap.toRasterPixelMap()[54, 200], pixel)
            assertNotEquals(mosaic.bitmap.toRasterPixelMap()[54, 200], pixel)
        }

    @Test
    fun `four tools render at their starting positions without changing the outside`() =
        runBlocking {
            val result =
                VektorRasterizer.rasterizeSvg(
                    GLASS_LENS_DOCUMENT,
                    PixelSize(360, 240),
                    effects = glassToolEffects(initialGlassTools()),
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    GLASS_LENS_DOCUMENT
                        .replace(FROST_RECT, "")
                        .replace(MOSAIC_RECT, "")
                        .replace(RIPPLE_RECT, "")
                        .replace(LENS_RECT, ""),
                    PixelSize(360, 240),
                )
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertTrue(plain.issues.isEmpty(), "issues: ${plain.issues}")
            val actual = result.bitmap.toRasterPixelMap()
            val background = plain.bitmap.toRasterPixelMap()
            assertNotEquals(background[60, 50], actual[60, 50], "frost")
            assertNotEquals(background[54, 200], actual[54, 200], "mosaic")
            assertNotEquals(background[305, 200], actual[305, 200], "ripple")
            assertNotEquals(background[180, 160], actual[180, 160], "lens")
            assertEquals(background[10, 110], actual[10, 110])
        }

    @Test
    fun `ripple changes its backdrop`() =
        runBlocking {
            val document = GLASS_LENS_DOCUMENT.replace(FROST_RECT, "").replace(MOSAIC_RECT, "").replace(LENS_RECT, "")
            val result = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = rippleEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(document.replace(RIPPLE_RECT, ""), PixelSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[300, 200], result.bitmap.toRasterPixelMap()[300, 200])
        }

    @Test
    fun `mosaic changes its backdrop`() =
        runBlocking {
            val document = GLASS_LENS_DOCUMENT.replace(FROST_RECT, "").replace(RIPPLE_RECT, "").replace(LENS_RECT, "")
            val result = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = mosaicEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(document.replace(MOSAIC_RECT, ""), PixelSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[54, 200], result.bitmap.toRasterPixelMap()[54, 200])
        }

    @Test
    fun `frost changes its backdrop`() =
        runBlocking {
            val document = GLASS_LENS_DOCUMENT.replace(MOSAIC_RECT, "").replace(RIPPLE_RECT, "").replace(LENS_RECT, "")
            val result = VektorRasterizer.rasterizeSvg(document, PixelSize(360, 240), effects = frostEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(document.replace(FROST_RECT, ""), PixelSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertNotEquals(plain.bitmap.toRasterPixelMap()[60, 50], result.bitmap.toRasterPixelMap()[60, 50])
        }

    @Test
    fun `rim brightens the scene`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(lensDocument, PixelSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(lensDocument.replace(LENS_RECT, ""), PixelSize(360, 240))
            val rim = result.bitmap.toRasterPixelMap()[232, 120]
            val background = plain.bitmap.toRasterPixelMap()[232, 120]
            assertTrue(rim.red + rim.green + rim.blue > background.red + background.green + background.blue)
        }

    @Test
    fun `lens magnifies the scene away from its centre`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(lensDocument, PixelSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(lensDocument.replace(LENS_RECT, ""), PixelSize(360, 240))
            assertNotEquals(plain.bitmap.toRasterPixelMap()[180, 160], result.bitmap.toRasterPixelMap()[180, 160])
        }

    @Test
    fun `outside the lens preserves the scene without issues`() =
        runBlocking {
            val result = VektorRasterizer.rasterizeSvg(lensDocument, PixelSize(360, 240), effects = lensEffects, timeSeconds = 0f)
            val plain = VektorRasterizer.rasterizeSvg(lensDocument.replace(LENS_RECT, ""), PixelSize(360, 240))
            assertTrue(result.issues.isEmpty(), "issues: ${result.issues}")
            assertTrue(plain.issues.isEmpty(), "issues: ${plain.issues}")
            assertEquals(plain.bitmap.toRasterPixelMap()[10, 10], result.bitmap.toRasterPixelMap()[10, 10])
        }
}

private fun assertClose(
    expected: Color,
    actual: Color,
    tolerance: Float = 0.03f,
) {
    assertTrue(abs(expected.red - actual.red) < tolerance, "red: $expected vs $actual")
    assertTrue(abs(expected.green - actual.green) < tolerance, "green: $expected vs $actual")
    assertTrue(abs(expected.blue - actual.blue) < tolerance, "blue: $expected vs $actual")
}

private fun frostStripeDocument(scale: Int): String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
         viewBox="0 0 ${360 * scale} ${240 * scale}">
      <g enable-background="new">
        <rect width="${360 * scale}" height="${240 * scale}" fill="black"/>
        <rect x="${180 * scale}" width="${4 * scale}" height="${240 * scale}" fill="white"/>
        <rect width="${360 * scale}" height="${240 * scale}" fill="white" vk:effect="frost"/>
      </g>
    </svg>
    """

private fun rippleStripeDocument(scale: Int): String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor"
         viewBox="0 0 ${360 * scale} ${240 * scale}">
      <g enable-background="new">
        <rect width="${360 * scale}" height="${240 * scale}" fill="#202020"/>
        <rect x="${198 * scale}" width="${2 * scale}" height="${240 * scale}" fill="white"/>
        <rect width="${360 * scale}" height="${240 * scale}" fill="white" vk:effect="ripple"/>
      </g>
    </svg>
    """

private const val LENS_RECT = """<rect width="360" height="240" fill="#ffffff" vk:effect="lens"/>"""
private const val FROST_RECT = """<rect width="360" height="240" fill="#ffffff" vk:effect="frost"/>"""
private const val MOSAIC_RECT = """<rect width="360" height="240" fill="#ffffff" vk:effect="mosaic"/>"""
private const val RIPPLE_RECT = """<rect width="360" height="240" fill="#ffffff" vk:effect="ripple"/>"""
private val lensDocument = GLASS_LENS_DOCUMENT.replace(FROST_RECT, "").replace(MOSAIC_RECT, "").replace(RIPPLE_RECT, "")

private val rippleEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            "ripple",
            ShaderEffect(RIPPLE_TOOL_SHADER) {
                uniform("center", 300f / 360f, 180f / 240f)
                uniform("radius", 45f / 240f)
            },
        ),
    )

private val mosaicEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            "mosaic",
            ShaderEffect(MOSAIC_TOOL_SHADER) {
                uniform("center", 50f / 360f, 180f / 240f)
                uniform("halfSize", 45f / 360f, 45f / 240f)
            },
        ),
    )

private val frostEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            "frost",
            ShaderEffect(FROST_TOOL_SHADER) {
                uniform("center", 60f / 360f, 50f / 240f)
                uniform("halfSize", 60f / 360f, 40f / 240f)
                uniform("cornerRadius", 12f / 240f)
            },
        ),
    )

private val lensEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            "lens",
            ShaderEffect(GLASS_LENS_SHADER) {
                uniform("center", 0.5f, 0.5f)
                uniform("radius", 0.2552f)
            },
        ),
    )
