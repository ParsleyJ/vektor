package com.parsleyj.vektor.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.walk
import com.parsleyj.vektor.render.internal.outbound.LineMeasurer
import com.parsleyj.vektor.render.internal.outbound.baselineMetricDensity
import com.parsleyj.vektor.render.internal.outbound.layoutText
import com.parsleyj.vektor.render.internal.outbound.toComposeTextStyle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextBaselineMeasurementTest {
    @Test
    fun baselineMetricsAreMeasuredOnlyWhenNeededAndCached() =
        runTest {
            awaitSkiaRuntime()
            val resolver =
                testTextMeasurer()
                    .let(::assertNotNull)
                    .measure("resolver")
                    .layoutInput.fontFamilyResolver
            for (baseline in listOf("alphabetic", "middle", "hanging")) {
                val svg =
                    """<svg xmlns="http://www.w3.org/2000/svg"><text x="2" y="12" font-size="3" dominant-baseline="$baseline">H</text></svg>"""
                val tree = VektorRasterizer.prepareSvgUnloaded(VektorParser.parse(svg).doc).tree
                val measurer = TextMeasurer(resolver, Density(1f), LayoutDirection.Ltr, cacheSize = 1)
                var textNodes = 0
                tree.walk(Affine.identity()) { node, _ ->
                    if (node is TextLike) {
                        textNodes++
                        val run = node.runs.single()
                        val style = run.style.toComposeTextStyle()
                        val lines = LineMeasurer(measurer)
                        // Prime the separate empty-text line-gap measurement used on Skiko.
                        lines.measure(AnnotatedString("prime"), style, run.style.direction)
                        val line =
                            layoutText(node, lines)
                                .chunks
                                .single()
                                .runs
                                .single()
                                .line
                        val input = line.layout.layoutInput
                        val again =
                            measurer.measure(
                                input.text,
                                input.style,
                                softWrap = false,
                                density = Density(1f),
                                layoutDirection = input.layoutDirection,
                            )
                        if (baseline == "hanging" && baselineMetricDensity(style) != null) {
                            assertNotSame(line.layout.multiParagraph, again.multiParagraph, "hanging needs precise metrics")
                        } else {
                            assertSame(line.layout.multiParagraph, again.multiParagraph, "$baseline needs no extra layout")
                        }
                        if (baseline == "hanging") {
                            val sentinel = AnnotatedString("sentinel")
                            val before =
                                measurer.measure(
                                    sentinel,
                                    input.style,
                                    softWrap = false,
                                    density = Density(1f),
                                    layoutDirection = input.layoutDirection,
                                )
                            assertTrue(line.baselineAscent > 0f)
                            assertTrue(line.baselineDescent > 0f)
                            val after =
                                measurer.measure(
                                    sentinel,
                                    input.style,
                                    softWrap = false,
                                    density = Density(1f),
                                    layoutDirection = input.layoutDirection,
                                )
                            assertSame(before.multiParagraph, after.multiParagraph, "repeated metric reads reuse their result")
                        }
                    }
                }
                assertEquals(1, textNodes)
            }
        }
}
