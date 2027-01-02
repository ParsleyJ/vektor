package com.parsleyj.vektor.raster.headless

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.raster.toRasterPixelMap
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** SVG pictures inside SVG pictures: only the depth ends a loop, whatever the files hold. */
class NestedPictureDepthTest {
    @Test
    fun `a file that contains itself is drawn four deep`() =
        runTest {
            val files = mapOf(pair = "self.svg" to picture(fill = OUTER_FILL, href = "self.svg"))

            assertEquals(
                expected = listOf(OUTER, OUTER, OUTER, OUTER, NOTHING),
                actual = fills(files = files, href = "self.svg"),
            )
        }

    @Test
    fun `two files that contain each other are drawn four deep`() =
        runTest {
            val files =
                mapOf(
                    "a.svg" to picture(fill = OUTER_FILL, href = "b.svg"),
                    "b.svg" to picture(fill = "#0000ff", href = "a.svg"),
                )

            assertEquals(
                expected = listOf(OUTER, Color.Blue, OUTER, Color.Blue, NOTHING),
                actual = fills(files = files, href = "a.svg"),
            )
        }

    @Test
    fun `a file with the same hash as the one around it is drawn`() =
        runTest {
            val outer = picture(fill = OUTER_FILL, href = "in.svg")
            val inner = picture(fill = INNER_FILL, href = "in.svg")
            assertEquals(
                expected = outer.encodeToByteArray().contentHashCode(),
                actual = inner.encodeToByteArray().contentHashCode(),
            )

            assertEquals(
                expected = listOf(OUTER, INNER, INNER, INNER, NOTHING),
                actual =
                    fills(
                        files =
                            mapOf("out.svg" to outer, "in.svg" to inner),
                        href = "out.svg",
                    ),
            )
        }
}

/** The colour in the middle of the left half of each depth, from the outermost picture [href] inwards. */
private suspend fun fills(
    files: Map<String, String>,
    href: String,
): List<Color> {
    val resolver = AssetResolver { name -> files[name]?.encodeToByteArray() }
    val doc =
        VektorParser
            .parse(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><image href="$href" width="64" height="64"/></svg>""",
            ).doc
    val pixels =
        VektorRasterizer
            .rasterize(
                document = doc,
                size = PixelSize(width = SIZE, height = SIZE),
                assetResolver = resolver,
            ).bitmap
            .toRasterPixelMap()
    return List(size = DEPTHS) { depth ->
        val width = SIZE shr depth
        pixels[SIZE - width + width / QUARTER, SIZE / 2]
    }
}

/** A picture with [fill] in its left half and the picture [href] in its right half. */
private fun picture(
    fill: String,
    href: String,
): String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><rect width="32" height="64" fill="$fill"/>""" +
        """<image href="$href" x="32" width="32" height="64" preserveAspectRatio="none"/></svg>"""

/** `Aa` and `BB` have the same hash, so two texts that differ only there have the same hash too. */
private const val OUTER_FILL: String = "#AaAaAa"
private const val INNER_FILL: String = "#BBBBBB"
private val OUTER: Color = Color(color = 0xFFAAAAAA)
private val INNER: Color = Color(color = 0xFFBBBBBB)
private val NOTHING: Color = Color.Transparent

private const val SIZE: Int = 256
private const val DEPTHS: Int = 5
private const val QUARTER: Int = 4
