package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.ImageFormat
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.SvgImage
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
            val decoder = DefaultImageDecoder.withMaxPixels(2)
            assertNotNull(decoder.decode(png(2)))
            assertNull(decoder.decode(png(3)))
        }

    @Test
    fun `limits are validated and equal limits compare equal`() {
        assertFailsWith<IllegalArgumentException> { DefaultImageDecoder.withMaxPixels(0) }
        assertFailsWith<IllegalArgumentException> { DefaultImageDecoder.withMaxPixels(DEFAULT_MAX_IMAGE_PIXELS + 1) }
        assertEquals(DefaultImageDecoder.withMaxPixels(2), DefaultImageDecoder.withMaxPixels(2))
    }

    @Test
    fun `rasterize warns on refusal and still draws svg pictures`() =
        runTest {
            val document =
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 2 1"><image width="1" height="1" href="large"/><image x="1" width="1" height="1" href="svg"/></svg>""",
                    ).doc
            val resolver =
                AssetResolver { href ->
                    if (href == "large") {
                        png(3)
                    } else {
                        """<svg width="1" height="1"><rect width="1" height="1" fill="lime"/></svg>""".encodeToByteArray()
                    }
                }
            val result =
                VektorRasterizer.rasterize(
                    document,
                    PixelSize(20, 10),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                )
            assertTrue(result.issues.any { it.message.contains("3 pixels") && it.message.contains("2 pixels") })
            assertEquals(Color.Transparent, result.bitmap.toRasterPixelMap()[5, 5])
            assertEquals(Color.Green, result.bitmap.toRasterPixelMap()[15, 5])
        }

    @Test
    fun `configured decoder preserves reduced picture warnings`() =
        runTest {
            val document =
                VektorParser
                    .parse(
                        """<svg viewBox="0 0 1 1"><image width="1" height="1" href="large"/></svg>""",
                    ).doc
            val image = png(4097, 4096)
            val result =
                VektorRasterizer.rasterize(
                    document,
                    PixelSize(1, 1),
                    assetResolver = AssetResolver { image },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(20_000_000),
                )
            assertTrue(result.issues.any { it.message.contains("drawn from a copy") })
        }

    @Test
    fun `rasterizeSvg forwards the limit and trailing issue lambda`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val result =
                VektorRasterizer.rasterizeSvg(
                    PICTURE_SVG,
                    PixelSize(4, 4),
                    assetResolver =
                        AssetResolver {
                            png(3)
                        },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                ) {
                    issues +=
                        it
                }
            assertTrue(issues.any { it.message.contains("decoder limit") })
            assertEquals(Color.Transparent, result.bitmap.toRasterPixelMap()[1, 1])
        }

    @Test
    fun `rasterizeTo forwards the limit and trailing issue lambda`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val document = VektorParser.parse(PICTURE_SVG).doc
            val result =
                VektorRasterizer.rasterizeTo(
                    document,
                    PixelSize(4, 4),
                    ImageFormat.PNG,
                    assetResolver =
                        AssetResolver {
                            png(3)
                        },
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                ) {
                    issues +=
                        it
                }
            assertTrue(issues.any { it.message.contains("decoder limit") })
            assertEquals(
                Color.Transparent,
                DefaultImageDecoder.decode(result).let(::assertNotNull).let {
                    (it.key as com.parsleyj.vektor.render.internal.outbound.BitmapKey).bitmap.toRasterPixelMap()[1, 1]
                },
            )
        }

    @Test
    fun `prepareSvg forwards the limit`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val document = VektorParser.parse(PICTURE_SVG).doc
            val prepared =
                VektorRasterizer.prepareSvg(
                    document,
                    AssetResolver {
                        png(3)
                    },
                    onIssue = issues::add,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                )
            assertTrue(issues.any { it.message.contains("decoder limit") })
            assertIs<ImageRef.Unresolved>(assertIs<SvgImage>(prepared.resolved.getElementById("target")).href)
        }

    @Test
    fun `nested svg inherits the configured limit`() =
        runTest {
            val issues = mutableListOf<SvgIssue>()
            val outer = VektorParser.parse(PICTURE_SVG.replace("picture", "outer")).doc
            val nestedResolver =
                AssetResolver { href ->
                    if (href == "outer") {
                        PICTURE_SVG.encodeToByteArray()
                    } else {
                        png(3)
                    }
                }
            val result =
                VektorRasterizer.rasterize(
                    outer,
                    PixelSize(4, 4),
                    assetResolver = nestedResolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                    onIssue = issues::add,
                )
            assertTrue(issues.any { it.message.contains("decoder limit") })
            assertEquals(Color.Transparent, result.bitmap.toRasterPixelMap()[1, 1])
        }

    @Test
    fun `different limits do not share cached drawings`() =
        runTest {
            val document = VektorParser.parse(PICTURE_SVG).doc
            val resolver = AssetResolver { png(3) }
            val first =
                VektorRasterizer.rasterize(
                    document,
                    PixelSize(4, 4),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(2),
                )
            val second =
                VektorRasterizer.rasterize(
                    document,
                    PixelSize(4, 4),
                    assetResolver = resolver,
                    imageDecoder = DefaultImageDecoder.withMaxPixels(3),
                )
            assertEquals(Color.Transparent, first.bitmap.toRasterPixelMap()[1, 1])
            assertTrue(second.bitmap.toRasterPixelMap()[1, 1].alpha > 0.5f)
        }

    @Test
    fun `other encoding calls accept trailing issue lambdas`() =
        runTest {
            val document = VektorParser.parse(PICTURE_SVG).doc
            VektorRasterizer.rasterizeToPng(document, PixelSize(1, 1)) {}
            VektorRasterizer.rasterizeSvgTo(PICTURE_SVG, PixelSize(1, 1), ImageFormat.PNG) {}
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
