package com.parsleyj.vektor.raster

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

private val SIZE = IntSize(width = 40, height = 40)

/** Kernels that the platform refuses must not stop the drawing. */
class ConvolutionKernelRenderTest {
    /** Skia takes at most 256 numbers. */
    @Test
    fun `a kernel that is too large leaves its input as it is and gives a warning`() =
        runTest {
            val plain = pixels(document = document(primitive = "<feOffset/>"))
            val issues = mutableListOf<SvgIssue>()

            assertNotEquals(
                illegal = plain,
                actual = pixels(document = document(primitive = convolution(order = 16)), onIssue = issues::add),
            )
            assertEquals(expected = emptyList(), actual = issues)
            assertEquals(
                expected = plain,
                actual = pixels(document = document(primitive = convolution(order = 17)), onIssue = issues::add),
            )
            assertEquals(
                expected = 1,
                actual = issues.count { "feConvolveMatrix" in it.message },
                message = issues.toString(),
            )
        }

    /** The reader marks such a kernel as an error, code need not. */
    @Test
    fun `a wrong kernel made in code hides the element as one from a file does`() =
        runTest {
            val document = document(primitive = convolution(order = 3))
            val right =
                assertIs<FilterPrimitive.ConvolveMatrix>(
                    value = assertIs<SvgFilter>(value = document.getElementById(svgId = "f")).primitives.single(),
                )
            val nothing =
                pixels(
                    document =
                        document(
                            primitive = convolution(order = 3).replace(oldValue = "kernelMatrix", newValue = "x"),
                        ),
                )
            val wrong =
                listOf(
                    right.copy(orderX = 4),
                    right.copy(divisor = 0f),
                    right.copy(targetX = 3),
                    right.copy(targetY = -1),
                    right.copy(orderX = 0, kernel = persistentListOf()),
                )

            for (primitive in wrong) {
                assertEquals(
                    expected = nothing,
                    actual =
                        pixels(
                            document =
                                document.set(
                                    svgId = "f",
                                    attr = SvgFilter.Primitives,
                                    value = persistentListOf(primitive),
                                ),
                        ),
                    message = primitive.toString(),
                )
            }
        }

    private fun convolution(order: Int): String =
        """<feConvolveMatrix order="$order" kernelMatrix="${List(
            size = order * order,
        ) { 1 }.joinToString(separator = " ")}"/>"""

    private suspend fun document(primitive: String): SvgDocument =
        VektorParser
            .parse(
                xml =
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40"><filter id="f">$primitive</filter>""" +
                        """<rect x="10" y="10" width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
            ).doc

    private suspend fun pixels(
        document: SvgDocument,
        onIssue: (SvgIssue) -> Unit = {},
    ): List<Int> {
        awaitSkiaRuntime()
        val pixels = IntArray(size = SIZE.width * SIZE.height)
        VektorRasterizer
            .rasterize(
                document = document,
                size = PixelSize(width = SIZE.width, height = SIZE.height),
                onIssue = onIssue,
            ).bitmap
            .readPixels(buffer = pixels)
        return pixels.toList()
    }
}
