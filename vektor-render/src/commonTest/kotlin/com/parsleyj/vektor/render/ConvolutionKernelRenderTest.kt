package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

private val SIZE = IntSize(40, 40)

/** Kernels that the platform refuses must not stop the drawing. */
class ConvolutionKernelRenderTest {
    /** Skia takes at most 256 numbers. */
    @Test
    fun `a kernel that is too large leaves its input as it is and gives a warning`() =
        runTest {
            val plain = pixels(document("<feOffset/>"))
            val issues = mutableListOf<SvgIssue>()

            assertNotEquals(plain, pixels(document(convolution(order = 16)), issues::add))
            assertEquals(emptyList(), issues)
            assertEquals(plain, pixels(document(convolution(order = 17)), issues::add))
            assertEquals(1, issues.count { "feConvolveMatrix" in it.message }, issues.toString())
        }

    /** The reader marks such a kernel as an error, code need not. */
    @Test
    fun `a wrong kernel made in code hides the element as one from a file does`() =
        runTest {
            val document = document(convolution(order = 3))
            val right = assertIs<FilterPrimitive.ConvolveMatrix>(assertIs<SvgFilter>(document.getElementById("f")).primitives.single())
            val nothing = pixels(document(convolution(order = 3).replace("kernelMatrix", "x")))
            val wrong =
                listOf(
                    right.copy(orderX = 4),
                    right.copy(divisor = 0f),
                    right.copy(targetX = 3),
                    right.copy(targetY = -1),
                    right.copy(orderX = 0, kernel = persistentListOf()),
                )

            for (primitive in wrong) {
                assertEquals(nothing, pixels(document.set("f", SvgFilter.Primitives, persistentListOf(primitive))), primitive.toString())
            }
        }

    private fun convolution(order: Int): String =
        """<feConvolveMatrix order="$order" kernelMatrix="${List(order * order) { 1 }.joinToString(" ")}"/>"""

    private suspend fun document(primitive: String): SvgDocument =
        VektorParser
            .parse(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40"><filter id="f">$primitive</filter>""" +
                    """<rect x="10" y="10" width="20" height="20" fill="red" filter="url(#f)"/></svg>""",
            ).doc

    private suspend fun pixels(
        document: SvgDocument,
        onIssue: (SvgIssue) -> Unit = {},
    ): List<Int> {
        awaitSkiaRuntime()
        val pixels = IntArray(SIZE.width * SIZE.height)
        VektorRasterizer.rasterize(document, PixelSize(SIZE.width, SIZE.height), onIssue = onIssue).bitmap.readPixels(pixels)
        return pixels.toList()
    }
}
