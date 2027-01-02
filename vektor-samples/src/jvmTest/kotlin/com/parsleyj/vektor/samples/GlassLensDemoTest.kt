package com.parsleyj.vektor.samples

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.raster.rasterizeSvg
import com.parsleyj.vektor.scene.ShaderEffect
import com.parsleyj.vektor.scene.ShaderEffectEntry
import com.parsleyj.vektor.scene.shaderEffectsOf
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
                    center = Offset(x = 0.5f, y = 0.5f),
                    shape =
                        ToolShape.Rectangle(
                            halfSize = Offset(x = 45f / 360f, y = 45f / 240f),
                            cornerRadius =
                                12f / 240f,
                        ),
                )
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <defs><linearGradient id="g"><stop offset="0" stop-color="black"/><stop offset="1" stop-color="white"/></linearGradient></defs>
                  <g enable-background="new"><rect width="360" height="240" fill="url(#g)"/>$MOSAIC_RECT</g>
                </svg>
            """
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = listOf(element = mosaic)),
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = MOSAIC_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[180, 120],
                actual = result.bitmap.toRasterPixelMap()[180, 120],
            )
            assertEquals(
                expected = plain.bitmap.toRasterPixelMap()[223, 163],
                actual = result.bitmap.toRasterPixelMap()[223, 163],
            )
            assertEquals(
                expected = null,
                actual =
                    hitTool(
                        tools = listOf(element = mosaic),
                        point =
                            Offset(
                                x =
                                    223.5f / 360f,
                                y = 163.5f / 240f,
                            ),
                        aspectRatio = 1.5f,
                    ),
            )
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
            val tool =
                DraggableTool(
                    effect = "custom",
                    shape = ToolShape.Circle(radius = 0.25f),
                    center = Offset(x = 0.5f, y = 0.5f),
                    program = program,
                    animated = true,
                )
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <rect width="360" height="240" fill="white" vk:effect="custom"/>
                </svg>
            """
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = listOf(element = tool)),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            val pixel = result.bitmap.toRasterPixelMap()[100, 100]
            assertTrue(actual = pixel.red > pixel.green && pixel.green > pixel.blue)
        }

    @Test
    fun `lens halo darkens its backdrop and is draggable`() =
        runBlocking {
            val tools = initialGlassTools()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = tools),
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument.replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            val halo = result.bitmap.toRasterPixelMap()[237, 120]
            val background = plain.bitmap.toRasterPixelMap()[237, 120]
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertTrue(actual = halo.red + halo.green + halo.blue < background.red + background.green + background.blue)
            assertEquals(
                expected = "lens",
                actual =
                    hitTool(
                        tools = tools,
                        point =
                            Offset(
                                x = 237.5f / 360f,
                                y =
                                    120.5f / 240f,
                            ),
                        aspectRatio = 1.5f,
                    )?.effect,
            )
        }

    @Test
    fun `ripple has the same document-space effect at double resolution`() =
        runBlocking {
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = FROST_RECT,
                        newValue = "",
                    ).replace(oldValue = MOSAIC_RECT, newValue = "")
                    .replace(oldValue = LENS_RECT, newValue = "")
            val effects = glassToolEffects(tools = initialGlassTools())
            val normal =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                    timeSeconds = 0f,
                )
            val doubled =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 720, height = 480),
                    effects = effects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = RIPPLE_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = normal.issues.isEmpty(), message = "issues: ${normal.issues}")
            assertTrue(actual = doubled.issues.isEmpty(), message = "issues: ${doubled.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[293, 195],
                actual = normal.bitmap.toRasterPixelMap()[293, 195],
            )
            assertClose(
                expected = normal.bitmap.toRasterPixelMap()[293, 195],
                actual = doubled.bitmap.toRasterPixelMap()[587, 391],
            )
        }

    @Test
    fun `ripple displacement keeps its document-space size in scaled shader coordinates`() =
        runBlocking {
            val ripple = initialGlassTools().first { it.effect == "ripple" }.copy(center = Offset(x = 0.5f, y = 0.5f))
            val effects = glassToolEffects(tools = listOf(element = ripple))
            val normal =
                VektorRasterizer.rasterizeSvg(
                    xml = rippleStripeDocument(scale = 1),
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                )
            val doubled =
                VektorRasterizer.rasterizeSvg(
                    xml = rippleStripeDocument(scale = 2),
                    size = PixelSize(width = 720, height = 480),
                    effects = effects,
                )
            assertTrue(actual = normal.issues.isEmpty(), message = "issues: ${normal.issues}")
            assertTrue(actual = doubled.issues.isEmpty(), message = "issues: ${doubled.issues}")
            assertClose(
                expected = normal.bitmap.toRasterPixelMap()[194, 120],
                actual = doubled.bitmap.toRasterPixelMap()[389, 241],
                tolerance = 0.08f,
            )
        }

    @Test
    fun `frost blur keeps its document-space spread in scaled shader coordinates`() =
        runBlocking {
            val frost = initialGlassTools().first { it.effect == "frost" }.copy(center = Offset(x = 0.5f, y = 0.5f))
            val effects = glassToolEffects(tools = listOf(element = frost))
            val normal =
                VektorRasterizer.rasterizeSvg(
                    xml = frostStripeDocument(scale = 1),
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                )
            val doubled =
                VektorRasterizer.rasterizeSvg(
                    xml = frostStripeDocument(scale = 2),
                    size = PixelSize(width = 720, height = 480),
                    effects = effects,
                )
            assertTrue(actual = normal.issues.isEmpty(), message = "issues: ${normal.issues}")
            assertTrue(actual = doubled.issues.isEmpty(), message = "issues: ${doubled.issues}")
            assertClose(
                expected = normal.bitmap.toRasterPixelMap()[188, 120],
                actual = doubled.bitmap.toRasterPixelMap()[377, 241],
                tolerance = 0.05f,
            )
        }

    @Test
    fun `frost has the same document-space blur at double resolution`() =
        runBlocking {
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = MOSAIC_RECT,
                        newValue = "",
                    ).replace(oldValue = RIPPLE_RECT, newValue = "")
                    .replace(oldValue = LENS_RECT, newValue = "")
            val effects = glassToolEffects(tools = initialGlassTools())
            val normal =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                    timeSeconds = 0f,
                )
            val doubled =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 720, height = 480),
                    effects = effects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = FROST_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = normal.issues.isEmpty(), message = "issues: ${normal.issues}")
            assertTrue(actual = doubled.issues.isEmpty(), message = "issues: ${doubled.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[85, 55],
                actual = normal.bitmap.toRasterPixelMap()[85, 55],
            )
            assertClose(
                expected = normal.bitmap.toRasterPixelMap()[85, 55],
                actual = doubled.bitmap.toRasterPixelMap()[171, 111],
            )
        }

    @Test
    fun `ripple rings animate on a flat backdrop`() =
        runBlocking {
            val ripple = initialGlassTools().first { it.effect == "ripple" }.copy(center = Offset(x = 0.5f, y = 0.5f))
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <g enable-background="new"><rect width="360" height="240" fill="#808080"/>$RIPPLE_RECT</g>
                </svg>
            """
            val effects = glassToolEffects(tools = listOf(element = ripple))
            val first =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                    timeSeconds = 0f,
                )
            val later =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = effects,
                    timeSeconds = 0.4f,
                )
            assertTrue(actual = first.issues.isEmpty(), message = "issues: ${first.issues}")
            assertTrue(actual = later.issues.isEmpty(), message = "issues: ${later.issues}")
            assertNotEquals(
                illegal = first.bitmap.toRasterPixelMap()[200, 120],
                actual = later.bitmap.toRasterPixelMap()[200, 120],
            )
        }

    @Test
    fun `frost spreads a fine line at least five units`() =
        runBlocking {
            val frost = initialGlassTools().first { it.effect == "frost" }.copy(center = Offset(x = 0.5f, y = 0.5f))
            val stripe = """<rect x="180" y="0" width="1" height="240" fill="white"/>"""
            val document = """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:vk="https://github.com/ParsleyJ/vektor" viewBox="0 0 360 240">
                  <g enable-background="new"><rect width="360" height="240" fill="black"/>$stripe$FROST_RECT</g>
                </svg>
            """
            val striped =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = listOf(element = frost)),
                )
            val black =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = stripe, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = listOf(element = frost)),
                )
            assertTrue(actual = striped.issues.isEmpty(), message = "issues: ${striped.issues}")
            assertTrue(
                actual =
                    striped.bitmap.toRasterPixelMap()[185, 120].red > black.bitmap.toRasterPixelMap()[185, 120].red,
            )
        }

    @Test
    fun `lens over mosaic reads the mosaic backdrop`() =
        runBlocking {
            val center = Offset(x = 54f / 360f, y = 200f / 240f)
            val tools = initialGlassTools().map { it.copy(center = center) }
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = FROST_RECT,
                        newValue = "",
                    ).replace(oldValue = RIPPLE_RECT, newValue = "")
            val stacked =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = tools),
                    timeSeconds = 0f,
                )
            val mosaic =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = tools),
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml =
                        document
                            .replace(
                                oldValue = MOSAIC_RECT,
                                newValue = "",
                            ).replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = stacked.issues.isEmpty(), message = "issues: ${stacked.issues}")
            assertTrue(actual = mosaic.issues.isEmpty(), message = "issues: ${mosaic.issues}")
            val pixel = stacked.bitmap.toRasterPixelMap()[54, 200]
            assertNotEquals(illegal = plain.bitmap.toRasterPixelMap()[54, 200], actual = pixel)
            assertNotEquals(illegal = mosaic.bitmap.toRasterPixelMap()[54, 200], actual = pixel)
        }

    @Test
    fun `four tools render at their starting positions without changing the outside`() =
        runBlocking {
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = GLASS_LENS_DOCUMENT,
                    size = PixelSize(width = 360, height = 240),
                    effects = glassToolEffects(tools = initialGlassTools()),
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml =
                        GLASS_LENS_DOCUMENT
                            .replace(oldValue = FROST_RECT, newValue = "")
                            .replace(oldValue = MOSAIC_RECT, newValue = "")
                            .replace(oldValue = RIPPLE_RECT, newValue = "")
                            .replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertTrue(actual = plain.issues.isEmpty(), message = "issues: ${plain.issues}")
            val actual = result.bitmap.toRasterPixelMap()
            val background = plain.bitmap.toRasterPixelMap()
            assertNotEquals(illegal = background[60, 50], actual = actual[60, 50], message = "frost")
            assertNotEquals(illegal = background[54, 200], actual = actual[54, 200], message = "mosaic")
            assertNotEquals(illegal = background[305, 200], actual = actual[305, 200], message = "ripple")
            assertNotEquals(illegal = background[180, 160], actual = actual[180, 160], message = "lens")
            assertEquals(expected = background[10, 110], actual = actual[10, 110])
        }

    @Test
    fun `ripple changes its backdrop`() =
        runBlocking {
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = FROST_RECT,
                        newValue = "",
                    ).replace(oldValue = MOSAIC_RECT, newValue = "")
                    .replace(oldValue = LENS_RECT, newValue = "")
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = rippleEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = RIPPLE_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[300, 200],
                actual = result.bitmap.toRasterPixelMap()[300, 200],
            )
        }

    @Test
    fun `mosaic changes its backdrop`() =
        runBlocking {
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = FROST_RECT,
                        newValue = "",
                    ).replace(oldValue = RIPPLE_RECT, newValue = "")
                    .replace(oldValue = LENS_RECT, newValue = "")
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = mosaicEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = MOSAIC_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[54, 200],
                actual = result.bitmap.toRasterPixelMap()[54, 200],
            )
        }

    @Test
    fun `frost changes its backdrop`() =
        runBlocking {
            val document =
                GLASS_LENS_DOCUMENT
                    .replace(
                        oldValue = MOSAIC_RECT,
                        newValue = "",
                    ).replace(oldValue = RIPPLE_RECT, newValue = "")
                    .replace(oldValue = LENS_RECT, newValue = "")
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = document,
                    size = PixelSize(width = 360, height = 240),
                    effects = frostEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = document.replace(oldValue = FROST_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[60, 50],
                actual = result.bitmap.toRasterPixelMap()[60, 50],
            )
        }

    @Test
    fun `rim brightens the scene`() =
        runBlocking {
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument,
                    size = PixelSize(width = 360, height = 240),
                    effects = lensEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument.replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            val rim = result.bitmap.toRasterPixelMap()[232, 120]
            val background = plain.bitmap.toRasterPixelMap()[232, 120]
            assertTrue(actual = rim.red + rim.green + rim.blue > background.red + background.green + background.blue)
        }

    @Test
    fun `lens magnifies the scene away from its centre`() =
        runBlocking {
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument,
                    size = PixelSize(width = 360, height = 240),
                    effects = lensEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument.replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertNotEquals(
                illegal = plain.bitmap.toRasterPixelMap()[180, 160],
                actual = result.bitmap.toRasterPixelMap()[180, 160],
            )
        }

    @Test
    fun `outside the lens preserves the scene without issues`() =
        runBlocking {
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument,
                    size = PixelSize(width = 360, height = 240),
                    effects = lensEffects,
                    timeSeconds = 0f,
                )
            val plain =
                VektorRasterizer.rasterizeSvg(
                    xml = lensDocument.replace(oldValue = LENS_RECT, newValue = ""),
                    size = PixelSize(width = 360, height = 240),
                )
            assertTrue(actual = result.issues.isEmpty(), message = "issues: ${result.issues}")
            assertTrue(actual = plain.issues.isEmpty(), message = "issues: ${plain.issues}")
            assertEquals(
                expected = plain.bitmap.toRasterPixelMap()[10, 10],
                actual = result.bitmap.toRasterPixelMap()[10, 10],
            )
        }
}

private fun assertClose(
    expected: Color,
    actual: Color,
    tolerance: Float = 0.03f,
) {
    assertTrue(actual = abs(x = expected.red - actual.red) < tolerance, message = "red: $expected vs $actual")
    assertTrue(actual = abs(x = expected.green - actual.green) < tolerance, message = "green: $expected vs $actual")
    assertTrue(actual = abs(x = expected.blue - actual.blue) < tolerance, message = "blue: $expected vs $actual")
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
private val lensDocument =
    GLASS_LENS_DOCUMENT
        .replace(
            oldValue = FROST_RECT,
            newValue = "",
        ).replace(oldValue = MOSAIC_RECT, newValue = "")
        .replace(oldValue = RIPPLE_RECT, newValue = "")

private val rippleEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            name = "ripple",
            effect =
                ShaderEffect(program = RIPPLE_TOOL_SHADER) {
                    uniform(name = "center", x = 300f / 360f, y = 180f / 240f)
                    uniform(name = "radius", value = 45f / 240f)
                },
        ),
    )

private val mosaicEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            name = "mosaic",
            effect =
                ShaderEffect(program = MOSAIC_TOOL_SHADER) {
                    uniform(name = "center", x = 50f / 360f, y = 180f / 240f)
                    uniform(name = "halfSize", x = 45f / 360f, y = 45f / 240f)
                },
        ),
    )

private val frostEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            name = "frost",
            effect =
                ShaderEffect(program = FROST_TOOL_SHADER) {
                    uniform(name = "center", x = 60f / 360f, y = 50f / 240f)
                    uniform(name = "halfSize", x = 60f / 360f, y = 40f / 240f)
                    uniform(name = "cornerRadius", value = 12f / 240f)
                },
        ),
    )

private val lensEffects =
    shaderEffectsOf(
        ShaderEffectEntry(
            name = "lens",
            effect =
                ShaderEffect(program = GLASS_LENS_SHADER) {
                    uniform(name = "center", x = 0.5f, y = 0.5f)
                    uniform(name = "radius", value = 0.2552f)
                },
        ),
    )
