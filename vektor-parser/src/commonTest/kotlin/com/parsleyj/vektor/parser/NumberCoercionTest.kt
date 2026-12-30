package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseLengthInUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAngle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBaselineShift
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFirstNumber
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontSize
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStretch
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontWeight
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLetterSpacing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgNumberList
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgWordSpacing
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NumberCoercionTest {
    private val invalid = listOf("NaN", "Infinity", "-Infinity", "1e999", "1e39", "1f", "1d", "0x10", "0x1.8p2")
    private val identity = "10000010000010000010".map { it.digitToInt().toFloat() }.toPersistentList()

    @Test
    fun `only complete finite numbers survive unit stripping and list parsing`() {
        for (value in invalid + listOf("1e+", "1-2", ".5.5", "１２", "1２", "1_0")) {
            assertNull(parseSvgFloat(value), value)
            assertNull(parseLengthInUserUnits("${value}px"), value)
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
                            <feColorMatrix values="$value 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"/>
                            <feColorMatrix type="saturate" values="$value"/>
                            <feColorMatrix type="hueRotate" values="$value"/>
                            <feComponentTransfer>
                                <feFuncR type="linear" slope="$value" intercept="$value"/>
                                <feFuncG type="gamma" amplitude="$value" exponent="$value" offset="$value"/>
                                <feFuncB type="table" tableValues="0 $value 1"/>
                            </feComponentTransfer>
                            <feTurbulence baseFrequency="0.1 $value"/>
                        </filter></svg>""",
                    )
                assertEquals(15, result.issues.count { it.severity == Severity.Warning }, result.issues.toString())
                val primitives = assertIs<SvgFilter>(result.doc.root.children[0]).primitives
                assertEquals(0f, assertIs<FilterPrimitive.GaussianBlur>(primitives[0]).stdDeviation, value)
                val morphology = assertIs<FilterPrimitive.Morphology>(primitives[1])
                assertEquals(0f, morphology.radiusX, value)
                assertEquals(0f, morphology.radiusY, value)
                val convolve = assertIs<FilterPrimitive.ConvolveMatrix>(primitives[2])
                assertEquals(2f, convolve.divisor, value)
                assertEquals(0f, convolve.bias, value)
                assertTrue(assertIs<FilterPrimitive.ConvolveMatrix>(primitives[3]).inError, value)
                assertEquals(ColorMatrixType.Matrix(identity), assertIs<FilterPrimitive.ColorMatrix>(primitives[4]).type, value)
                assertEquals(ColorMatrixType.Saturate(1f), assertIs<FilterPrimitive.ColorMatrix>(primitives[5]).type, value)
                assertEquals(ColorMatrixType.HueRotate(0f), assertIs<FilterPrimitive.ColorMatrix>(primitives[6]).type, value)
                val transfer = assertIs<FilterPrimitive.ComponentTransfer>(primitives[7])
                assertEquals(TransferFunction.Linear(slope = 1f, intercept = 0f), transfer.r, value)
                assertEquals(TransferFunction.Gamma(amplitude = 1f, exponent = 1f, offset = 0f), transfer.g, value)
                assertEquals(TransferFunction.Table(persistentListOf(0f, 1f)), transfer.b, value)
                val turbulence = assertIs<FilterPrimitive.Turbulence>(primitives[8])
                assertEquals(0.1f, turbulence.baseFrequencyX, value)
                assertEquals(0.1f, turbulence.baseFrequencyY, value)
            }
        }

    @Test
    fun `filter number lists accept every blank between numbers`() =
        runTest {
            for (blank in listOf(" ", ",", "\t", "\n", "\r", "\r\n", " ,\n\t")) {
                val matrix = List(20) { it }.joinToString(blank)
                val result =
                    VektorParser.parse(
                        """<svg><filter id="f">
                            <feMorphology radius="2${blank}3"/>
                            <feConvolveMatrix order="2${blank}1" kernelMatrix="4${blank}5"/>
                            <feColorMatrix values="$matrix"/>
                            <feComponentTransfer><feFuncR type="table" tableValues="0${blank}0.5${blank}1"/></feComponentTransfer>
                            <feTurbulence baseFrequency="0.1${blank}0.2"/>
                            <feGaussianBlur stdDeviation="1${blank}2"/>
                        </filter></svg>""",
                    )
                assertEquals(emptyList(), result.issues.map { it.message }, blank)
                val primitives = assertIs<SvgFilter>(result.doc.root.children[0]).primitives
                val morphology = assertIs<FilterPrimitive.Morphology>(primitives[0])
                assertEquals(2f, morphology.radiusX, blank)
                assertEquals(3f, morphology.radiusY, blank)
                val convolve = assertIs<FilterPrimitive.ConvolveMatrix>(primitives[1])
                assertEquals(2, convolve.orderX, blank)
                assertEquals(1, convolve.orderY, blank)
                assertEquals(persistentListOf(4f, 5f), convolve.kernel, blank)
                val values = List(20) { it.toFloat() }.toPersistentList()
                assertEquals(ColorMatrixType.Matrix(values), assertIs<FilterPrimitive.ColorMatrix>(primitives[2]).type, blank)
                val transfer = assertIs<FilterPrimitive.ComponentTransfer>(primitives[3])
                assertEquals(TransferFunction.Table(persistentListOf(0f, 0.5f, 1f)), transfer.r, blank)
                val turbulence = assertIs<FilterPrimitive.Turbulence>(primitives[4])
                assertEquals(0.1f, turbulence.baseFrequencyX, blank)
                assertEquals(0.2f, turbulence.baseFrequencyY, blank)
                assertEquals(1f, assertIs<FilterPrimitive.GaussianBlur>(primitives[5]).stdDeviation, blank)
            }
        }

    @Test
    fun `filter primitives with correct numbers are silent`() =
        runTest {
            val region = """x="0" y="1%" width="10" height="100%""""
            val result =
                VektorParser.parse(
                    """<svg><rect id="r" width="5" height="5"/><filter id="f" $region>
                        <feGaussianBlur $region stdDeviation="1 2"/>
                        <feDropShadow $region dx="1" dy="-1" stdDeviation="2" flood-color="red" flood-opacity="50%"/>
                        <feFlood $region flood-color="red" flood-opacity="0.5"/>
                        <feColorMatrix $region type="matrix" values="1 0 0 0 0  0 1 0 0 0  0 0 1 0 0  0 0 0 1 0"/>
                        <feColorMatrix type="saturate" values="0.5"/>
                        <feColorMatrix type="hueRotate" values="90"/>
                        <feColorMatrix type="luminanceToAlpha"/>
                        <feColorMatrix/>
                        <feComponentTransfer $region>
                            <feFuncR type="table" tableValues="0 1"/>
                            <feFuncG type="discrete" tableValues="0, 0.5, 1"/>
                            <feFuncB type="linear" slope="0.5" intercept=".25"/>
                            <feFuncA type="gamma" amplitude="2" exponent="3" offset="1e-1"/>
                        </feComponentTransfer>
                        <feComponentTransfer><feFuncR type="identity"/><feFuncG type="table"/></feComponentTransfer>
                        <feOffset $region dx="1" dy="2"/>
                        <feMorphology $region operator="dilate" radius="1 2"/>
                        <feMorphology radius="1"/>
                        <feConvolveMatrix $region order="2" kernelMatrix="1 0 0 1" divisor="2" bias="0.5" targetX="1" targetY="0"/>
                        <feConvolveMatrix kernelMatrix="1 1 1 1 1 1 1 1 1"/>
                        <feBlend $region in2="SourceGraphic" mode="multiply"/>
                        <feComposite $region in2="SourceGraphic" operator="arithmetic" k1="1" k2="2" k3="3" k4="4"/>
                        <feMerge $region><feMergeNode in="SourceGraphic"/></feMerge>
                        <feDisplacementMap $region in2="SourceGraphic" scale="3" xChannelSelector="R" yChannelSelector="G"/>
                        <feTile $region/>
                        <feDiffuseLighting $region surfaceScale="1" diffuseConstant="2" lighting-color="red">
                            <feDistantLight azimuth="10" elevation="20"/>
                        </feDiffuseLighting>
                        <feDiffuseLighting><fePointLight x="1" y="2" z="3"/></feDiffuseLighting>
                        <feSpecularLighting $region surfaceScale="1" specularConstant="2" specularExponent="3" lighting-color="red">
                            <feSpotLight x="1" y="2" z="3" pointsAtX="4" pointsAtY="5" pointsAtZ="6" specularExponent="7"
                                         limitingConeAngle="8"/>
                        </feSpecularLighting>
                        <feTurbulence $region baseFrequency="0.1" numOctaves="2" seed="3" type="fractalNoise" stitchTiles="stitch"/>
                        <feImage $region href="#r" preserveAspectRatio="none"/>
                    </filter></svg>""",
                )
            assertEquals(emptyList(), result.issues.map { it.message })
            assertEquals(25, assertIs<SvgFilter>(result.doc.root.children[1]).primitives.size)
        }

    @Test
    fun `percentages that overflow in user units warn and stay unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg viewBox="0 0 200 200">
                        <rect x="3e38%" y="50%" width="5" height="5"/>
                        <svg x="3e38%" y="50%"><rect width="100%" height="5"/></svg>
                    </svg>""",
                )
            val rect = assertIs<SvgRect>(result.doc.root.children[0])
            assertEquals(0f, rect.x)
            assertEquals(100f, rect.y)
            val nested = assertIs<SvgG>(result.doc.root.children[1])
            assertEquals(Affine.translate(0f, 100f), nested.transform)
            assertEquals(List(2) { """could not parse x="3e38%"; treating as unset""" }, result.issues.map { it.message })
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
