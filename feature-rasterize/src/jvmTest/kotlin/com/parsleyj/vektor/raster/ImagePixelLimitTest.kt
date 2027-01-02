package com.parsleyj.vektor.raster

import com.parsleyj.vektor.infra.draw.assembly.DEFAULT_MAX_IMAGE_PIXELS

import com.parsleyj.vektor.infra.draw.assembly.DefaultImageDecoder

import com.parsleyj.vektor.infra.draw.assembly.BitmapKey

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.ImageFormat
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgImage
import kotlinx.coroutines.test.runTest
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImagePixelLimitTest {
    @Test
    fun `configured decoder accepts the limit and refuses one pixel more`() =
        runTest {
            val decoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2)
            assertNotNull(actual = decoder.decode(bytes = png(width = 2)))
            assertNull(actual = decoder.decode(bytes = png(width = 3)))
        }

    @Test
    fun `limits are validated and equal limits compare equal`() {
        assertFailsWith<IllegalArgumentException> { DefaultImageDecoder.withMaxPixels(maxPixels = 0) }
        assertFailsWith<IllegalArgumentException> {
            DefaultImageDecoder.withMaxPixels(
                maxPixels =
                    DEFAULT_MAX_IMAGE_PIXELS + 1,
            )
        }
        assertEquals(
            expected = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
            actual = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
        )
    }

    @Test
    fun `rasterize warns on refusal and still draws svg pictures`() =
        runTest {
            val document =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 2 1"><image width="1" height="1" href="large"/><image x="1" width="1" height="1" href="svg"/></svg>""",
                    ).doc
            val resolver =
                AssetResolver { href ->
                    if (href == "large") {
                        png(width = 3)
                    } else {
                        """<svg width="1" height="1"><rect width="1" height="1" fill="lime"/></svg>"""
                            .encodeToByteArray()
                    }
                }
            val result =
                VektorRasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 20, height = 10),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                )
            assertTrue(
                actual =
                    result.issues.any {
                        it.message.contains(other = "3 pixels") &&
                            it.message.contains(other = "2 pixels")
                    },
            )
            assertEquals(expected = Color.Transparent, actual = result.bitmap.toRasterPixelMap()[5, 5])
            assertEquals(expected = Color.Green, actual = result.bitmap.toRasterPixelMap()[15, 5])
        }

    @Test
    fun `configured decoder preserves reduced picture warnings`() =
        runTest {
            val document =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 1 1"><image width="1" height="1" href="large"/></svg>""",
                    ).doc
            val image = png(width = 4097, height = 4096)
            val result =
                VektorRasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 1, height = 1),
                    assetResolver = AssetResolver { image },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 20_000_000),
                )
            assertTrue(actual = result.issues.any { it.message.contains(other = "drawn from a copy") })
        }

    @Test
    fun `rasterizeSvg forwards the limit and trailing issue lambda`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = PICTURE_SVG,
                    size = PixelSize(width = 4, height = 4),
                    assetResolver =
                        AssetResolver {
                            png(width = 3)
                        },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                ) {
                    issues +=
                        it
                }
            assertTrue(actual = issues.any { it.message.contains(other = "decoder limit") })
            assertEquals(expected = Color.Transparent, actual = result.bitmap.toRasterPixelMap()[1, 1])
        }

    @Test
    fun `rasterizeTo forwards the limit and trailing issue lambda`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val document = VektorParser.parse(xml = PICTURE_SVG).doc
            val result =
                VektorRasterizer.rasterizeTo(
                    document = document,
                    size = PixelSize(width = 4, height = 4),
                    format = ImageFormat.PNG,
                    assetResolver =
                        AssetResolver {
                            png(width = 3)
                        },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                ) {
                    issues +=
                        it
                }
            assertTrue(actual = issues.any { it.message.contains(other = "decoder limit") })
            assertEquals(
                expected = Color.Transparent,
                actual =
                    DefaultImageDecoder.decode(bytes = result).let(block = ::assertNotNull).let {
                        (it.key as com.parsleyj.vektor.infra.draw.assembly.BitmapKey).bitmap.toRasterPixelMap()[1, 1]
                    },
            )
        }

    @Test
    fun `prepareSvg forwards the limit`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val document = VektorParser.parse(xml = PICTURE_SVG).doc
            val prepared =
                VektorRasterizer.prepareSvg(
                    document = document,
                    resolver =
                        AssetResolver {
                            png(width = 3)
                        },
                    onIssue = issues::add,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                )
            assertTrue(actual = issues.any { it.message.contains(other = "decoder limit") })
            assertIs<ImageRef.Unresolved>(
                value = assertIs<SvgImage>(value = prepared.resolved.getElementById(svgId = "target")).href,
            )
        }

    @Test
    fun `nested svg inherits the configured limit`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val outer = VektorParser.parse(xml = PICTURE_SVG.replace(oldValue = "picture", newValue = "outer")).doc
            val nestedResolver =
                AssetResolver { href ->
                    if (href == "outer") {
                        PICTURE_SVG.encodeToByteArray()
                    } else {
                        png(width = 3)
                    }
                }
            val result =
                VektorRasterizer.rasterize(
                    document = outer,
                    size = PixelSize(width = 4, height = 4),
                    assetResolver = nestedResolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                    onIssue = issues::add,
                )
            assertTrue(actual = issues.any { it.message.contains(other = "decoder limit") })
            assertEquals(expected = Color.Transparent, actual = result.bitmap.toRasterPixelMap()[1, 1])
        }

    @Test
    fun `different limits do not share cached drawings`() =
        runTest {
            val document = VektorParser.parse(xml = PICTURE_SVG).doc
            val resolver = AssetResolver { png(width = 3) }
            val first =
                VektorRasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 4, height = 4),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 2),
                )
            val second =
                VektorRasterizer.rasterize(
                    document = document,
                    size = PixelSize(width = 4, height = 4),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(maxPixels = 3),
                )
            assertEquals(expected = Color.Transparent, actual = first.bitmap.toRasterPixelMap()[1, 1])
            assertTrue(actual = second.bitmap.toRasterPixelMap()[1, 1].alpha > 0.5f)
        }

    @Test
    fun `other encoding calls accept trailing issue lambdas`() =
        runTest {
            val document = VektorParser.parse(xml = PICTURE_SVG).doc
            VektorRasterizer.rasterizeToPng(document = document, size = PixelSize(width = 1, height = 1)) {}
            VektorRasterizer.rasterizeSvgTo(
                xml = PICTURE_SVG,
                size = PixelSize(width = 1, height = 1),
                format = ImageFormat.PNG,
            ) {}
        }
}

private const val PICTURE_SVG = """<svg viewBox="0 0 1 1"><image id="target" width="1" height="1" href="picture"/></svg>"""

private fun png(
    width: Int,
    height: Int = 1,
): ByteArray {
    val output = ByteArrayOutputStream()
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    for (x in 0 until width) {
        for (y in 0 until height) {
            image.setRGB(x, y, java.awt.Color.RED.rgb)
        }
    }
    ImageIO.write(image, "png", output)
    return output.toByteArray()
}
