package com.parsleyj.vektor.render

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.model.SvgDocument
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.measureTime

private const val LINES: Int = 40
private const val WORDS: Int = 6
private const val RUNS: Int = 5
private const val MOST_TIMES: Int = 10

/** The words of a text with a gradient cost about the same whether their styles alternate or not. */
class GradientTextCostTest {
    @Test
    fun alternatingStylesDoNotTakeALayerOfTheWholeTextEach() =
        runTest {
            val same = fastest(document(secondWeight = "normal"))
            val alternating = fastest(document(secondWeight = "bold"))
            assertTrue(alternating < same * MOST_TIMES, "one style takes $same, alternating styles take $alternating")
        }

    private suspend fun document(secondWeight: String): SvgDocument {
        val words =
            (0 until LINES * WORDS).joinToString("") { index ->
                val weight = listOf("normal", secondWeight)[index % 2]
                """<tspan x="${10 + index % WORDS * 160}" y="${20 + index / WORDS * 24}" font-weight="$weight">word</tspan>"""
            }
        return VektorParser
            .parse(
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1000 1000">
                    <linearGradient id="g"><stop stop-color="red"/><stop offset="1" stop-color="blue"/></linearGradient>
                    <text font-size="14" fill="url(#g)">$words</text></svg>""",
            ).doc
    }

    private suspend fun fastest(doc: SvgDocument): Duration =
        List(RUNS) {
            measureTime { VektorRasterizer.rasterize(doc, PixelSize(1000, 1000)) }
        }.min()
}
