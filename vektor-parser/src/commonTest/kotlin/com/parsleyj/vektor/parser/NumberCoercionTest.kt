package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.path.PathCommand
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
            assertNull(actual = parseSvgFloat(raw = value), message = value)
            assertNull(actual = parseLengthInUserUnits(raw = "${value}px"), message = value)
            assertNull(actual = parseSvgLength(raw = "${value}em"), message = value)
            assertNull(actual = parseSvgAngle(raw = "${value}deg"), message = value)
            assertNull(actual = parseSvgOpacity(raw = "$value%"), message = value)
            assertNull(actual = parseSvgFontWeight(raw = value), message = value)
            assertNull(actual = parseSvgFontStretch(raw = "$value%"), message = value)
            assertNull(actual = parseSvgBaselineShift(raw = "$value%"), message = value)
            assertNull(actual = parseSvgFirstNumber(raw = "$value 3"), message = value)
            assertEquals(
                expected = listOf(element = 2f),
                actual = parseSvgNumberList(raw = "2,$value 3"),
                message = value,
            )
        }
        assertNull(actual = parseSvgAngle(raw = "1e38turn"))
    }

    @Test
    fun `lengths that overflow in user units are unreadable`() {
        for (value in listOf("1e37in", "-1e37in", "1e38cm", "1e38mm", "3e38pt", "1e38pc", "1e38em", "1e38ex")) {
            assertNull(actual = parseSvgLength(raw = value), message = value)
            assertNull(actual = parseSvgFontSize(raw = value), message = value)
            assertNull(actual = parseSvgLetterSpacing(raw = value), message = value)
            assertNull(actual = parseSvgWordSpacing(raw = value), message = value)
            assertNull(actual = parseSvgBaselineShift(raw = value), message = value)
        }
        for (value in listOf("1e36in", "1e38pt", "1e37em", "3e38%", "3e38px", "3e38")) {
            assertNotNull(actual = parseSvgLength(raw = value), message = value)
            assertNotNull(actual = parseSvgFontSize(raw = value), message = value)
        }
    }

    @Test
    fun `overflowing text lengths warn and stay unset`() =
        runTest {
            val control = VektorParser.parse(xml = textLengths(value = "abc"))
            val expected = control.issues.map { it.message }
            assertEquals(expected = 4, actual = expected.distinct().size, message = expected.toString())
            val result = VektorParser.parse(xml = textLengths(value = "1e38in"))
            val style = assertIs<SvgText>(value = result.doc.root.children[0]).style
            assertNull(actual = style.fontSize)
            assertNull(actual = style.letterSpacing)
            assertNull(actual = style.wordSpacing)
            assertNull(actual = style.baselineShift)
            assertEquals(
                expected =
                    expected.map {
                        it.replace(oldValue = "abc", newValue = "1e38in")
                    },
                actual = result.issues.map { it.message },
            )
        }

    @Test
    fun `signed decimals exponents and underflow remain valid`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg>
                        <rect x="+5" y=".5" width="5." height="1E3" style="stroke-width:1e-60"/>
                        <polyline points="+5 .5 5. 1E3 1e-60 0" transform="translate(1e-60)"/>
                        <path d="M+5 .5 L5. 1E3 L1e-60 0"/>
                    </svg>""",
                )
            assertTrue(actual = result.issues.isEmpty(), message = result.issues.toString())
            val children = result.doc.root.children
            val rect = assertIs<SvgRect>(value = children[0])
            assertEquals(expected = 5f, actual = rect.x)
            assertEquals(expected = 0.5f, actual = rect.y)
            assertEquals(expected = 5f, actual = rect.width)
            assertEquals(expected = 1000f, actual = rect.height)
            assertEquals(expected = 0f, actual = rect.style.strokeWidth)
            val line = assertIs<SvgPolyline>(value = children[1])
            assertEquals(
                expected = listOf(Point(x = 5f, y = 0.5f), Point(x = 5f, y = 1000f), Point(x = 0f, y = 0f)),
                actual = line.points,
            )
            assertEquals(expected = Affine.identity(), actual = line.transform)
            assertEquals(
                expected = PathCommand.LineTo(x = 0f, y = 0f),
                actual = assertIs<SvgPath>(value = children[2]).d.commands.last(),
            )
        }

    /** @covers SVG11.F.2.01 */
    @Test
    fun `invalid numbers warn and recover like unreadable attributes`() =
        runTest {
            val control = VektorParser.parse(xml = attributes(value = "abc"))
            val expected = control.issues.filter { it.severity == Severity.Warning }.map { it.message }
            assertEquals(expected = 8, actual = expected.distinct().size, message = expected.toString())
            for (value in invalid) {
                val result = VektorParser.parse(xml = attributes(value = value))
                val root = result.doc.root
                assertNull(actual = root.viewBox, message = value)
                val rect = assertIs<SvgRect>(value = root.children[0])
                assertEquals(expected = 0f, actual = rect.x, message = value)
                assertNull(actual = rect.style.strokeWidth, message = value)
                assertNull(actual = rect.style.strokeDashArray, message = value)
                assertEquals(expected = Affine.identity(), actual = rect.transform, message = value)
                val filter = assertIs<SvgFilter>(value = root.children[1])
                assertEquals(
                    expected = 0f,
                    actual = assertIs<FilterPrimitive.Offset>(value = filter.primitives.single()).dx,
                    message = value,
                )
                assertEquals(
                    expected = listOf(element = Point(x = 1f, y = 2f)),
                    actual = assertIs<SvgPolyline>(value = root.children[2]).points,
                    message = value,
                )
                assertEquals(
                    expected = listOf<PathCommand>(element = PathCommand.MoveTo(x = 1f, y = 2f)),
                    actual = assertIs<SvgPath>(value = root.children[3]).d.commands,
                    message = value,
                )
                val warnings = result.issues.filter { it.severity == Severity.Warning }.map { it.message }
                assertEquals(
                    expected =
                        expected.map {
                            it.replace(oldValue = "abc", newValue = value)
                        },
                    actual = warnings,
                    message = value,
                )
            }
        }

    @Test
    fun `invalid filter numbers use the existing defaults and kernel error policy`() =
        runTest {
            for (value in invalid) {
                val result =
                    VektorParser.parse(
                        xml = """<svg><filter id="f">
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
                assertEquals(
                    expected = 15,
                    actual =
                        result.issues.count {
                            it.severity == Severity.Warning
                        },
                    message = result.issues.toString(),
                )
                val primitives = assertIs<SvgFilter>(value = result.doc.root.children[0]).primitives
                assertEquals(
                    expected = 0f,
                    actual = assertIs<FilterPrimitive.GaussianBlur>(value = primitives[0]).stdDeviation,
                    message = value,
                )
                val morphology = assertIs<FilterPrimitive.Morphology>(value = primitives[1])
                assertEquals(expected = 0f, actual = morphology.radiusX, message = value)
                assertEquals(expected = 0f, actual = morphology.radiusY, message = value)
                val convolve = assertIs<FilterPrimitive.ConvolveMatrix>(value = primitives[2])
                assertEquals(expected = 2f, actual = convolve.divisor, message = value)
                assertEquals(expected = 0f, actual = convolve.bias, message = value)
                assertTrue(
                    actual = assertIs<FilterPrimitive.ConvolveMatrix>(value = primitives[3]).inError,
                    message = value,
                )
                assertEquals(
                    expected = ColorMatrixType.Matrix(values = identity),
                    actual = assertIs<FilterPrimitive.ColorMatrix>(value = primitives[4]).type,
                    message = value,
                )
                assertEquals(
                    expected = ColorMatrixType.Saturate(s = 1f),
                    actual = assertIs<FilterPrimitive.ColorMatrix>(value = primitives[5]).type,
                    message = value,
                )
                assertEquals(
                    expected = ColorMatrixType.HueRotate(degrees = 0f),
                    actual = assertIs<FilterPrimitive.ColorMatrix>(value = primitives[6]).type,
                    message = value,
                )
                val transfer = assertIs<FilterPrimitive.ComponentTransfer>(value = primitives[7])
                assertEquals(
                    expected = TransferFunction.Linear(slope = 1f, intercept = 0f),
                    actual = transfer.r,
                    message = value,
                )
                assertEquals(
                    expected = TransferFunction.Gamma(amplitude = 1f, exponent = 1f, offset = 0f),
                    actual = transfer.g,
                    message = value,
                )
                assertEquals(
                    expected = TransferFunction.Table(values = persistentListOf(0f, 1f)),
                    actual = transfer.b,
                    message = value,
                )
                val turbulence = assertIs<FilterPrimitive.Turbulence>(value = primitives[8])
                assertEquals(expected = 0.1f, actual = turbulence.baseFrequencyX, message = value)
                assertEquals(expected = 0.1f, actual = turbulence.baseFrequencyY, message = value)
            }
        }

    @Test
    fun `filter number lists accept every blank between numbers`() =
        runTest {
            for (blank in listOf(" ", ",", "\t", "\n", "\r", "\r\n", " ,\n\t")) {
                val matrix = List(size = 20) { it }.joinToString(separator = blank)
                val result =
                    VektorParser.parse(
                        xml = """<svg><filter id="f">
                            <feMorphology radius="2${blank}3"/>
                            <feConvolveMatrix order="2${blank}1" kernelMatrix="4${blank}5"/>
                            <feColorMatrix values="$matrix"/>
                            <feComponentTransfer><feFuncR type="table" tableValues="0${blank}0.5${blank}1"/></feComponentTransfer>
                            <feTurbulence baseFrequency="0.1${blank}0.2"/>
                            <feGaussianBlur stdDeviation="1${blank}2"/>
                        </filter></svg>""",
                    )
                assertEquals(expected = emptyList(), actual = result.issues.map { it.message }, message = blank)
                val primitives = assertIs<SvgFilter>(value = result.doc.root.children[0]).primitives
                val morphology = assertIs<FilterPrimitive.Morphology>(value = primitives[0])
                assertEquals(expected = 2f, actual = morphology.radiusX, message = blank)
                assertEquals(expected = 3f, actual = morphology.radiusY, message = blank)
                val convolve = assertIs<FilterPrimitive.ConvolveMatrix>(value = primitives[1])
                assertEquals(expected = 2, actual = convolve.orderX, message = blank)
                assertEquals(expected = 1, actual = convolve.orderY, message = blank)
                assertEquals(expected = persistentListOf(4f, 5f), actual = convolve.kernel, message = blank)
                val values = List(size = 20) { it.toFloat() }.toPersistentList()
                assertEquals(
                    expected = ColorMatrixType.Matrix(values = values),
                    actual = assertIs<FilterPrimitive.ColorMatrix>(value = primitives[2]).type,
                    message = blank,
                )
                val transfer = assertIs<FilterPrimitive.ComponentTransfer>(value = primitives[3])
                assertEquals(
                    expected = TransferFunction.Table(values = persistentListOf(0f, 0.5f, 1f)),
                    actual = transfer.r,
                    message = blank,
                )
                val turbulence = assertIs<FilterPrimitive.Turbulence>(value = primitives[4])
                assertEquals(expected = 0.1f, actual = turbulence.baseFrequencyX, message = blank)
                assertEquals(expected = 0.2f, actual = turbulence.baseFrequencyY, message = blank)
                assertEquals(
                    expected = 1f,
                    actual = assertIs<FilterPrimitive.GaussianBlur>(value = primitives[5]).stdDeviation,
                    message = blank,
                )
            }
        }

    @Test
    fun `filter primitives with correct numbers are silent`() =
        runTest {
            val region = """x="0" y="1%" width="10" height="100%""""
            val result =
                VektorParser.parse(
                    xml = """<svg><rect id="r" width="5" height="5"/><filter id="f" $region>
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
            assertEquals(expected = emptyList(), actual = result.issues.map { it.message })
            assertEquals(
                expected = 25,
                actual = assertIs<SvgFilter>(value = result.doc.root.children[1]).primitives.size,
            )
        }

    @Test
    fun `percentages that overflow in user units warn and stay unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 200 200">
                        <rect x="3e38%" y="50%" width="5" height="5"/>
                        <svg x="3e38%" y="50%"><rect width="100%" height="5"/></svg>
                    </svg>""",
                )
            val rect = assertIs<SvgRect>(value = result.doc.root.children[0])
            assertEquals(expected = 0f, actual = rect.x)
            assertEquals(expected = 100f, actual = rect.y)
            val nested = assertIs<SvgG>(value = result.doc.root.children[1])
            assertEquals(expected = Affine.translate(tx = 0f, ty = 100f), actual = nested.transform)
            assertEquals(
                expected =
                    List(size = 2) {
                        """could not parse x="3e38%"; treating as unset"""
                    },
                actual = result.issues.map { it.message },
            )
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
