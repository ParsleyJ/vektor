package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAngle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBaselineShift
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFirstNumber
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontSize
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStretch
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontWeight
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLetterSpacing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgNumber
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgNumberList
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgWordSpacing
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NumberCoercionTest {
    private val invalid = listOf("NaN", "Infinity", "-Infinity", "1e999", "1e39", "1f", "1d", "0x10", "0x1.8p2")

    @Test
    fun `only complete finite numbers survive unit stripping and list parsing`() {
        for (value in invalid + listOf("1e+", "1-2", ".5.5", "１２", "1２", "1_0")) {
            assertNull(parseSvgFloat(value), value)
            assertNull(parseSvgNumber("${value}px"), value)
            assertNull(parseSvgLength("${value}em"), value)
            assertNull(parseSvgAngle("${value}deg"), value)
            assertNull(parseSvgOpacity("$value%"), value)
            assertNull(parseSvgFontWeight(value), value)
            assertNull(parseSvgFontStretch("$value%"), value)
            assertNull(parseSvgBaselineShift("$value%"), value)
            assertNull(parseSvgFirstNumber("$value 3"), value)
            assertEquals(listOf(2f), parseSvgNumberList("2,$value 3"), value)
        }
        assertNull(parseSvgAngle("1e38turn"))
    }

    @Test
    fun `lengths that overflow in user units are unreadable`() {
        for (value in listOf("1e37in", "-1e37in", "1e38cm", "1e38mm", "3e38pt", "1e38pc", "1e38em", "1e38ex")) {
            assertNull(parseSvgLength(value), value)
            assertNull(parseSvgFontSize(value), value)
            assertNull(parseSvgLetterSpacing(value), value)
            assertNull(parseSvgWordSpacing(value), value)
            assertNull(parseSvgBaselineShift(value), value)
        }
        for (value in listOf("1e36in", "1e38pt", "1e37em", "3e38%", "3e38px", "3e38")) {
            assertNotNull(parseSvgLength(value), value)
            assertNotNull(parseSvgFontSize(value), value)
        }
    }

    @Test
    fun `overflowing text lengths warn and stay unset`() =
        runTest {
            val control = VektorParser.parse(textLengths("abc"))
            val expected = control.issues.map { it.message }
            assertEquals(4, expected.distinct().size, expected.toString())
            val result = VektorParser.parse(textLengths("1e38in"))
            val style = assertIs<SvgText>(result.doc.root.children[0]).style
            assertNull(style.fontSize)
            assertNull(style.letterSpacing)
            assertNull(style.wordSpacing)
            assertNull(style.baselineShift)
            assertEquals(expected.map { it.replace("abc", "1e38in") }, result.issues.map { it.message })
        }

    @Test
    fun `signed decimals exponents and underflow remain valid`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg>
                        <rect x="+5" y=".5" width="5." height="1E3" style="stroke-width:1e-60"/>
                        <polyline points="+5 .5 5. 1E3 1e-60 0" transform="translate(1e-60)"/>
                        <path d="M+5 .5 L5. 1E3 L1e-60 0"/>
                    </svg>""",
                )
            assertTrue(result.issues.isEmpty(), result.issues.toString())
            val children = result.doc.root.children
            val rect = assertIs<SvgRect>(children[0])
            assertEquals(5f, rect.x)
            assertEquals(0.5f, rect.y)
            assertEquals(5f, rect.width)
            assertEquals(1000f, rect.height)
            assertEquals(0f, rect.style.strokeWidth)
            val line = assertIs<SvgPolyline>(children[1])
            assertEquals(listOf(Point(5f, 0.5f), Point(5f, 1000f), Point(0f, 0f)), line.points)
            assertEquals(Affine.identity(), line.transform)
            assertEquals(PathCommand.LineTo(0f, 0f), assertIs<SvgPath>(children[2]).d.commands.last())
        }

    /** @covers SVG11.F.2.01 */
    @Test
    fun `invalid numbers warn and recover like unreadable attributes`() =
        runTest {
            val control = VektorParser.parse(attributes("abc"))
            val expected = control.issues.filter { it.severity == Severity.Warning }.map { it.message }
            assertEquals(8, expected.distinct().size, expected.toString())
            for (value in invalid) {
                val result = VektorParser.parse(attributes(value))
                val root = result.doc.root
                assertNull(root.viewBox, value)
                val rect = assertIs<SvgRect>(root.children[0])
                assertEquals(0f, rect.x, value)
                assertNull(rect.style.strokeWidth, value)
                assertNull(rect.style.strokeDashArray, value)
                assertEquals(Affine.identity(), rect.transform, value)
                val filter = assertIs<SvgFilter>(root.children[1])
                assertEquals(0f, assertIs<FilterPrimitive.Offset>(filter.primitives.single()).dx, value)
                assertEquals(listOf(Point(1f, 2f)), assertIs<SvgPolyline>(root.children[2]).points, value)
                assertEquals(listOf<PathCommand>(PathCommand.MoveTo(1f, 2f)), assertIs<SvgPath>(root.children[3]).d.commands, value)
                val warnings = result.issues.filter { it.severity == Severity.Warning }.map { it.message }
                assertEquals(expected.map { it.replace("abc", value) }, warnings, value)
            }
        }

    @Test
    fun `invalid filter numbers use the existing defaults and kernel error policy`() =
        runTest {
            for (value in invalid) {
                val result =
                    VektorParser.parse(
                        """<svg><filter id="f">
                            <feGaussianBlur stdDeviation="$value 2"/>
                            <feMorphology radius="2 $value"/>
                            <feConvolveMatrix order="1" kernelMatrix="2" divisor="$value" bias="$value"/>
                            <feConvolveMatrix order="1" kernelMatrix="$value"/>
                        </filter></svg>""",
                    )
                val primitives = assertIs<SvgFilter>(result.doc.root.children[0]).primitives
                assertEquals(0f, assertIs<FilterPrimitive.GaussianBlur>(primitives[0]).stdDeviation, value)
                val morphology = assertIs<FilterPrimitive.Morphology>(primitives[1])
                assertEquals(0f, morphology.radiusX, value)
                assertEquals(0f, morphology.radiusY, value)
                val convolve = assertIs<FilterPrimitive.ConvolveMatrix>(primitives[2])
                assertEquals(2f, convolve.divisor, value)
                assertEquals(0f, convolve.bias, value)
                assertTrue(assertIs<FilterPrimitive.ConvolveMatrix>(primitives[3]).inError, value)
            }
        }

    private fun textLengths(value: String): String =
        """<svg><text font-size="$value" baseline-shift="$value"
            style="letter-spacing:$value;word-spacing:$value">A</text></svg>"""

    private fun attributes(value: String): String =
        """<svg viewBox="0 0 $value 10">
            <rect x="$value" width="5" height="5" style="stroke-width:$value"
                  stroke-dasharray="2 $value" transform="translate($value)"/>
            <filter id="f"><feOffset dx="$value"/></filter>
            <polyline points="1 2 3 $value 5 6"/>
            <path d="M1 2 L$value 3"/>
        </svg>"""
}
