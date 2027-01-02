package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.raster.headless.RenderTestSupport.rasterizeToPixels
import com.parsleyj.vektor.testsupport.node
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals

private const val SAME = "0 pixels differ"

/**
 * Pixel evidence for `feTurbulence`: octave counts above the cap are drawn like
 * the cap and do not fail. That the cap itself shows all the noise there is to
 * see is a measurement, not a test: the counts never reach the renderer.
 */
internal class FeTurbulenceRenderTest {
    @Test
    fun `huge octave counts draw like the cap and do not fail`() {
        val capped = turbulence(octaves = 20).colors()
        assertNotEquals(
            illegal = SAME,
            actual = difference(capped = capped, octaves = 2),
            message = "the filter draws nothing",
        )
        val counts = listOf(64, 256, 1_000_000)
        assertEquals(
            expected =
                counts.associateWith {
                    SAME
                },
            actual = counts.associateWith { difference(capped = capped, octaves = it) },
        )
    }

    @Test
    fun `the parsed document keeps the octave count of the author`() {
        val filter = assertIs<SvgFilter>(value = turbulence(octaves = 1_000_000).node(svgId = "f"))
        assertEquals(
            expected = 1_000_000,
            actual = assertIs<FilterPrimitive.Turbulence>(value = filter.primitives.single()).numOctaves,
        )
    }
}

private fun turbulence(octaves: Int): SvgDocument =
    runBlocking {
        VektorParser
            .parse(
                xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">
                    <filter id="f"><feTurbulence baseFrequency=".05" numOctaves="$octaves"/></filter>
                    <rect width="60" height="60" filter="url(#f)"/>
                </svg>""",
            ).doc
    }

private fun SvgDocument.colors(): IntArray = rasterizeToPixels(doc = this).buffer

private fun difference(
    capped: IntArray,
    octaves: Int,
): String =
    runCatching {
        val colors = turbulence(octaves = octaves).colors()
        "${capped.indices.count { capped[it] != colors[it] }} pixels differ"
    }.getOrElse { it::class.simpleName.orEmpty() }
