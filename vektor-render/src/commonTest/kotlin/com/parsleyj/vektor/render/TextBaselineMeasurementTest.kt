package com.parsleyj.vektor.render

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.walk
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
                    .let(block = ::assertNotNull)
                    .measure(text = "resolver")
                    .layoutInput.fontFamilyResolver
            for (baseline in listOf("alphabetic", "middle", "hanging")) {
                val svg =
                    """<svg xmlns="http://www.w3.org/2000/svg"><text x="2" y="12" font-size="3" dominant-baseline="$baseline">H</text></svg>"""
                val tree = VektorRasterizer.prepareSvgUnloaded(document = VektorParser.parse(xml = svg).doc).tree
                val measurer =
                    TextMeasurer(
                        defaultFontFamilyResolver = resolver,
                        defaultDensity = Density(density = 1f),
                        defaultLayoutDirection = LayoutDirection.Ltr,
                        cacheSize = 1,
                    )
                var textNodes = 0
                tree.walk(parentCtm = Affine.identity()) { node, _ ->
                    if (node is TextLike) {
                        textNodes++
                        val run = node.runs.single()
                        val style = run.style.toComposeTextStyle()
                        val lines = LineMeasurer(measurer = measurer)
                        // Prime the separate empty-text line-gap measurement used on Skiko.
                        lines.measure(
                            text = AnnotatedString(text = "prime"),
                            style = style,
                            direction = run.style.direction,
                        )
                        val line =
                            layoutText(node = node, measurer = lines)
                                .chunks
                                .single()
                                .runs
                                .single()
                                .line
                        val input = line.layout.layoutInput
                        val again =
                            measurer.measure(
                                text = input.text,
                                style = input.style,
                                softWrap = false,
                                density = Density(density = 1f),
                                layoutDirection = input.layoutDirection,
                            )
                        if (baseline == "hanging" && baselineMetricDensity(style = style) != null) {
                            assertNotSame(
                                illegal = line.layout.multiParagraph,
                                actual = again.multiParagraph,
                                message = "hanging needs precise metrics",
                            )
                        } else {
                            assertSame(
                                expected = line.layout.multiParagraph,
                                actual = again.multiParagraph,
                                message = "$baseline needs no extra layout",
                            )
                        }
                        if (baseline == "hanging") {
                            val sentinel = AnnotatedString(text = "sentinel")
                            val before =
                                measurer.measure(
                                    text = sentinel,
                                    style = input.style,
                                    softWrap = false,
                                    density = Density(density = 1f),
                                    layoutDirection = input.layoutDirection,
                                )
                            assertTrue(actual = line.baselineAscent > 0f)
                            assertTrue(actual = line.baselineDescent > 0f)
                            val after =
                                measurer.measure(
                                    text = sentinel,
                                    style = input.style,
                                    softWrap = false,
                                    density = Density(density = 1f),
                                    layoutDirection = input.layoutDirection,
                                )
                            assertSame(
                                expected = before.multiParagraph,
                                actual = after.multiParagraph,
                                message = "repeated metric reads reuse their result",
                            )
                        }
                    }
                }
                assertEquals(expected = 1, actual = textNodes)
            }
        }
}
