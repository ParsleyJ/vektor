package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for `<linearGradient>` / `<radialGradient>` /
 * `<stop>`. Unset attributes stay `null` in the model so
 * `href` template inheritance can distinguish authored values from
 * defaults; defaults apply at projection.
 */
class GradientParseTest {
    @Test
    fun `linearGradient parses coords units spread transform and stops`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><defs>
                <linearGradient id="g" x1="10%" y1="0" x2="1.5" y2="20px"
                                gradientUnits="userSpaceOnUse" spreadMethod="reflect"
                                gradientTransform="translate(5 0)">
                    <stop offset="0" stop-color="#ff0000"/>
                    <stop offset="50%" stop-color="#0000ff" stop-opacity="0.5"/>
                </linearGradient>
            </defs></svg>""",
                )
            val defs =
                assertIs<SvgDefs>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val g = assertIs<SvgLinearGradient>(value = defs.children.single())
            assertEquals(expected = "g", actual = g.id)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = g.x1)
            assertEquals(expected = Length(value = 0f, unit = LengthUnit.USER), actual = g.y1)
            assertEquals(expected = Length(value = 1.5f, unit = LengthUnit.USER), actual = g.x2)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PX), actual = g.y2)
            assertEquals(expected = GradientUnits.USER_SPACE_ON_USE, actual = g.gradientUnits)
            assertEquals(expected = SpreadMethod.REFLECT, actual = g.spreadMethod)
            assertTrue(actual = g.gradientTransform != null, message = "gradientTransform parsed")
            assertEquals(expected = 2, actual = g.stops.size)
            assertEquals(expected = 0f, actual = g.stops[0].offset)
            assertEquals(expected = 0.5f, actual = g.stops[1].offset)
            assertEquals(expected = 0.5f, actual = g.stops[1].stopOpacity)
            assertIs<Color.Resolved>(value = g.stops[0].stopColor)
            assertTrue(actual = result.issues.isEmpty(), message = "got ${result.issues}")
        }

    @Test
    fun `unset gradient attributes stay null for href inheritance`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><linearGradient id="g"/></svg>""")
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = g.x1)
            assertNull(actual = g.y2)
            assertNull(actual = g.gradientUnits)
            assertNull(actual = g.spreadMethod)
            assertNull(actual = g.gradientTransform)
            assertNull(actual = g.href)
            assertTrue(actual = g.stops.isEmpty())
        }

    @Test
    fun `radialGradient parses center radius and focal point`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><radialGradient id="r" cx="30%" cy="40%" r="25%" fx="10%" fy="20%"/></svg>""",
                )
            val g =
                assertIs<SvgRadialGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = Length(value = 30f, unit = LengthUnit.PERCENT), actual = g.cx)
            assertEquals(expected = Length(value = 25f, unit = LengthUnit.PERCENT), actual = g.r)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = g.fx)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PERCENT), actual = g.fy)
        }

    @Test
    fun `gradient elements parse the color attribute for currentColor stops`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g" color="green"><stop offset="1" stop-color="currentColor"/></linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = Color.parse(input = "green"), actual = g.color)
            assertEquals(expected = Color.CurrentColor, actual = g.stops.single().stopColor)
        }

    @Test
    fun `radialGradient parses the SVG2 focal radius`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><radialGradient id="r" fr="0.2"/></svg>""")
            val g =
                assertIs<SvgRadialGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = Length(value = 0.2f, unit = LengthUnit.USER), actual = g.fr)
            assertNull(
                actual =
                    assertIs<SvgRadialGradient>(
                        value =
                            VektorParser
                                .parse(xml = """<svg><radialGradient id="r"/></svg>""")
                                .doc.root.children
                                .single(),
                    ).fr,
                message = "unset fr stays null",
            )
        }

    @Test
    fun `href parses with both spellings and strips the hash`() =
        runTest {
            val a = VektorParser.parse(xml = """<svg><linearGradient id="g" href="#base"/></svg>""")
            assertEquals(
                expected = "base",
                actual =
                    assertIs<SvgLinearGradient>(
                        value =
                            a.doc.root.children
                                .single(),
                    ).href,
            )
            val b = VektorParser.parse(xml = """<svg><radialGradient id="g" xlink:href="#base"/></svg>""")
            assertEquals(
                expected = "base",
                actual =
                    assertIs<SvgRadialGradient>(
                        value =
                            b.doc.root.children
                                .single(),
                    ).href,
            )
        }

    /** @covers SVG11.13.2.4.01, SVG11.13.2.4.05, SVG11.13.2.4.06 */
    @Test
    fun `stop offsets clamp to unit range and are monotonic`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="-0.5" stop-color="red"/>
                <stop offset="0.8" stop-color="green"/>
                <stop offset="0.3" stop-color="blue"/>
                <stop offset="150%" stop-color="black"/>
            </linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = listOf(0f, 0.8f, 0.8f, 1f), actual = g.stops.map { it.offset })
        }

    @Test
    fun `stop style declarations override presentation attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="stop-color: #00ff00; stop-opacity: 0.25"/>
            </linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val stop = g.stops.single()
            assertEquals(expected = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f), actual = stop.stopColor)
            assertEquals(expected = 0.25f, actual = stop.stopOpacity)
        }

    @Test
    fun `bad gradientUnits and spreadMethod warn and stay unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g" gradientUnits="bogus" spreadMethod="nope"/></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = g.gradientUnits)
            assertNull(actual = g.spreadMethod)
            assertEquals(expected = 2, actual = result.issues.count { it.severity == Severity.Warning })
        }

    // ---- Pin set A: malformed gradientTransform still unsets and warns once ----

    @Test
    fun `bad gradientTransform unsets the field and records exactly one warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g" gradientTransform="not(a transform)"/></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = g.gradientTransform, message = "a malformed gradientTransform must fall back to null")
            assertEquals(
                expected = 1,
                actual = result.issues.count { it.severity == Severity.Warning && "gradientTransform" in it.message },
                message = "exactly one gradientTransform warning expected; got ${result.issues}",
            )
        }

    // ---- Pin set B: the new canonical phrasing ------------------------------------------

    @Test
    fun `bad gradientTransform warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g" gradientTransform="not(a transform)"/></svg>""",
                )
            assertTrue(
                actual =
                    result.issues.any {
                        it.severity == Severity.Warning &&
                            it.message == """could not parse gradientTransform="not(a transform)"; treating as unset"""
                    },
                message = "expected the canonical readAttr phrasing for gradientTransform; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits to null with no warning ----

    @Test
    fun `gradientTransform inherit stays null without warning`() =
        runTest {
            val result =
                VektorParser.parse(xml = """<svg><linearGradient id="g" gradientTransform="inherit"/></svg>""")
            val g =
                assertIs<SvgLinearGradient>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = g.gradientTransform, message = "inherit must unset gradientTransform")
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    // ---- Characterization pins: lock current <stop> parsing behaviour
    //      so the parseStop closure→accumulator refactor cannot drift it. These pin
    //      the §2 contract: defaults, CSS precedence (style overrides presentation,
    //      keep-prior on malformed), funnel phrasings/severities, and per-stop counts.

    @Test
    fun `stop with no colour or opacity defaults to opaque black at full opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g"><stop offset="0.5"/></linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "unset stop-color defaults to opaque black",
            )
            assertEquals(
                expected = 1f,
                actual = stop.stopOpacity,
                message = "unset stop-opacity defaults to fully opaque",
            )
            assertEquals(expected = 0.5f, actual = stop.offset)
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "a valid bare stop must emit no issues; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-color presentation attr warns once and falls back to default black`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g"><stop offset="0" stop-color="not-a-color"/></linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "malformed stop-color falls back to default black",
            )
            assertEquals(expected = 1f, actual = stop.stopOpacity)
            assertEquals(
                expected = listOf(element = """could not parse stop-color="not-a-color"; treating as unset"""),
                actual = result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                message = "exactly one canonical readAttr warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-opacity presentation attr warns once and falls back to 1`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g"><stop offset="0" stop-opacity="huge"/></linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = 1f,
                actual = stop.stopOpacity,
                message = "malformed stop-opacity falls back to fully opaque",
            )
            assertEquals(
                expected = listOf(element = """could not parse stop-opacity="huge"; treating as unset"""),
                actual = result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                message = "exactly one canonical readAttr warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-color in style keeps the presentation value rather than clobbering it`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="stop-color: nonsense"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "a failed style coercion must keep the presentation red, not reset to default black",
            )
            assertEquals(
                expected = listOf(element = "could not parse stop-color: nonsense; ignoring the declaration"),
                actual = result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                message = "exactly one canonical declaration warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-opacity in style keeps the presentation value rather than clobbering it`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-opacity="0.5" style="stop-opacity: bananas"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = 0.5f,
                actual = stop.stopOpacity,
                message = "a failed style coercion must keep the presentation 0.5, not reset to default 1",
            )
            assertEquals(
                expected = listOf(element = "could not parse stop-opacity: bananas; ignoring the declaration"),
                actual = result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                message = "exactly one canonical declaration warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `valid style declarations override both presentation colour and opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" stop-opacity="0.1"
                      style="stop-color: #00ff00; stop-opacity: 0.25"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 1f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "style stop-color overrides presentation red",
            )
            assertEquals(
                expected = 0.25f,
                actual = stop.stopOpacity,
                message = "style stop-opacity overrides presentation 0.1",
            )
            assertTrue(
                actual = result.issues.isEmpty(),
                message = "all values are valid; no issue expected; got ${result.issues}",
            )
        }

    @Test
    fun `unknown style property on a stop is silently ignored with no warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="fill: blue; some-bogus-prop: x"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "non-stop style props must not affect the stop colour",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "parseStop's else->Unit silently drops non-stop style props (no unknown-property warning); got ${result.issues}",
            )
        }

    @Test
    fun `stop-color inherit unsets to default black without warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g"><stop offset="0" stop-color="inherit"/></linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "inherit short-circuits stop-color to unset, then default black applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `a stop that inherits takes the value of its gradient`() =
        runTest {
            val gradients =
                listOf(
                    """<linearGradient stop-color="red" stop-opacity="0.5"><stop stop-color="inherit" stop-opacity="inherit"/></linearGradient>""",
                    """<radialGradient style="stop-color: red; stop-opacity: 0.5"><stop style="stop-color: inherit; stop-opacity: inherit"/></radialGradient>""",
                    """<style>.g { stop-color: red; stop-opacity: 0.5 } stop { stop-color: inherit; stop-opacity: inherit }</style>
                    <linearGradient class="g"><stop stop-color="blue"/></linearGradient>""",
                    """<linearGradient color="blue" stop-color="currentColor" stop-opacity="0.5" style="color: red">
                    <stop color="blue" stop-color="inherit" stop-opacity="inherit"/></linearGradient>""",
                )
            for (gradient in gradients) {
                val result = VektorParser.parse(xml = "<svg>$gradient</svg>")
                val stop = singleStop(result = result)
                assertEquals(
                    expected =
                        SvgStop(
                            offset = 0f,
                            stopColor = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f),
                            stopOpacity = 0.5f,
                        ),
                    actual = stop,
                    message = gradient,
                )
                assertEquals(expected = emptyList(), actual = result.issues, message = gradient)
            }
        }

    @Test
    fun `only inherit takes the value of the gradient`() =
        runTest {
            for (stop in listOf(
                "<stop/>",
                """<stop stop-color="initial" stop-opacity="unset"/>""",
                """<stop stop-color="nonsense"/>""",
            )) {
                val result =
                    VektorParser.parse(
                        xml = """<svg><linearGradient stop-color="red" stop-opacity="0.5">$stop</linearGradient></svg>""",
                    )
                assertEquals(
                    expected = SvgStop(offset = 0f, stopColor = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
                    actual = singleStop(result = result),
                    message = stop,
                )
            }
        }

    @Test
    fun `stop-opacity inherit unsets to default 1 without warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g"><stop offset="0" stop-opacity="inherit"/></linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = 1f,
                actual = stop.stopOpacity,
                message = "inherit short-circuits stop-opacity to unset, then default 1 applies",
            )
            assertTrue(
                actual = result.issues.none { it.severity == Severity.Warning },
                message = "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `two malformed presentation surfaces on one stop warn exactly twice`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><linearGradient id="g">
                <stop offset="0" stop-color="bad" stop-opacity="worse"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result = result)
            assertEquals(
                expected = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f),
                actual = stop.stopColor,
                message = "malformed stop-color falls back to default black",
            )
            assertEquals(
                expected = 1f,
                actual = stop.stopOpacity,
                message = "malformed stop-opacity falls back to fully opaque",
            )
            assertEquals(
                expected = 2,
                actual = result.issues.count { it.severity == Severity.Warning },
                message = "one warning per malformed presentation surface; got ${result.issues}",
            )
        }

    /** A `<stop>`'s single, fully-resolved colour/opacity, for terse pin assertions. */
    private fun singleStop(result: ParseResult): SvgStop =
        assertIs<SvgGradient>(
            value =
                result.doc.root.children
                    .single(),
        ).stops.single()
}
