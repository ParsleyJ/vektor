package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.render.toRasterPixelMap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** SVG pictures inside SVG pictures: only the depth ends a loop, whatever the files hold. */
class NestedPictureDepthTest {
    @Test
    fun `a file that contains itself is drawn four deep`() =
        runTest {
            val files = mapOf("self.svg" to picture(OUTER_FILL, "self.svg"))

            assertEquals(listOf(OUTER, OUTER, OUTER, OUTER, NOTHING), fills(files, "self.svg"))
        }

    @Test
    fun `two files that contain each other are drawn four deep`() =
        runTest {
            val files = mapOf("a.svg" to picture(OUTER_FILL, "b.svg"), "b.svg" to picture("#0000ff", "a.svg"))

            assertEquals(listOf(OUTER, Color.Blue, OUTER, Color.Blue, NOTHING), fills(files, "a.svg"))
        }

    @Test
    fun `a file with the same hash as the one around it is drawn`() =
        runTest {
            val outer = picture(OUTER_FILL, "in.svg")
            val inner = picture(INNER_FILL, "in.svg")
            assertEquals(outer.encodeToByteArray().contentHashCode(), inner.encodeToByteArray().contentHashCode())

            assertEquals(listOf(OUTER, INNER, INNER, INNER, NOTHING), fills(mapOf("out.svg" to outer, "in.svg" to inner), "out.svg"))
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
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><image href="$href" width="64" height="64"/></svg>""",
            ).doc
    val pixels = VektorRasterizer.rasterize(doc, PixelSize(SIZE, SIZE), assetResolver = resolver).bitmap.toRasterPixelMap()
    return List(DEPTHS) { depth ->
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
private val OUTER: Color = Color(0xFFAAAAAA)
private val INNER: Color = Color(0xFFBBBBBB)
private val NOTHING: Color = Color.Transparent

private const val SIZE: Int = 256
private const val DEPTHS: Int = 5
private const val QUARTER: Int = 4
