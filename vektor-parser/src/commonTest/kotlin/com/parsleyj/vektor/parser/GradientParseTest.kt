package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgStop
import com.parsleyj.vektor.core.paint.Color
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
                    """<svg><defs>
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
                    result.doc.root.children
                        .single(),
                )
            val g = assertIs<SvgLinearGradient>(defs.children.single())
            assertEquals("g", g.id)
            assertEquals(Length(10f, LengthUnit.PERCENT), g.x1)
            assertEquals(Length(0f, LengthUnit.USER), g.y1)
            assertEquals(Length(1.5f, LengthUnit.USER), g.x2)
            assertEquals(Length(20f, LengthUnit.PX), g.y2)
            assertEquals(GradientUnits.USER_SPACE_ON_USE, g.gradientUnits)
            assertEquals(SpreadMethod.REFLECT, g.spreadMethod)
            assertTrue(g.gradientTransform != null, "gradientTransform parsed")
            assertEquals(2, g.stops.size)
            assertEquals(0f, g.stops[0].offset)
            assertEquals(0.5f, g.stops[1].offset)
            assertEquals(0.5f, g.stops[1].stopOpacity)
            assertIs<Color.Resolved>(g.stops[0].stopColor)
            assertTrue(result.issues.isEmpty(), "got ${result.issues}")
        }

    @Test
    fun `unset gradient attributes stay null for href inheritance`() =
        runTest {
            val result = VektorParser.parse("""<svg><linearGradient id="g"/></svg>""")
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(g.x1)
            assertNull(g.y2)
            assertNull(g.gradientUnits)
            assertNull(g.spreadMethod)
            assertNull(g.gradientTransform)
            assertNull(g.href)
            assertTrue(g.stops.isEmpty())
        }

    @Test
    fun `radialGradient parses center radius and focal point`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><radialGradient id="r" cx="30%" cy="40%" r="25%" fx="10%" fy="20%"/></svg>""",
                )
            val g =
                assertIs<SvgRadialGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(Length(30f, LengthUnit.PERCENT), g.cx)
            assertEquals(Length(25f, LengthUnit.PERCENT), g.r)
            assertEquals(Length(10f, LengthUnit.PERCENT), g.fx)
            assertEquals(Length(20f, LengthUnit.PERCENT), g.fy)
        }

    @Test
    fun `gradient elements parse the color attribute for currentColor stops`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g" color="green"><stop offset="1" stop-color="currentColor"/></linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(Color.parse("green"), g.color)
            assertEquals(Color.CurrentColor, g.stops.single().stopColor)
        }

    @Test
    fun `radialGradient parses the SVG2 focal radius`() =
        runTest {
            val result = VektorParser.parse("""<svg><radialGradient id="r" fr="0.2"/></svg>""")
            val g =
                assertIs<SvgRadialGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(Length(0.2f, LengthUnit.USER), g.fr)
            assertNull(
                assertIs<SvgRadialGradient>(
                    VektorParser
                        .parse("""<svg><radialGradient id="r"/></svg>""")
                        .doc.root.children
                        .single(),
                ).fr,
                "unset fr stays null",
            )
        }

    @Test
    fun `href parses with both spellings and strips the hash`() =
        runTest {
            val a = VektorParser.parse("""<svg><linearGradient id="g" href="#base"/></svg>""")
            assertEquals(
                "base",
                assertIs<SvgLinearGradient>(
                    a.doc.root.children
                        .single(),
                ).href,
            )
            val b = VektorParser.parse("""<svg><radialGradient id="g" xlink:href="#base"/></svg>""")
            assertEquals(
                "base",
                assertIs<SvgRadialGradient>(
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
                    """<svg><linearGradient id="g">
                <stop offset="-0.5" stop-color="red"/>
                <stop offset="0.8" stop-color="green"/>
                <stop offset="0.3" stop-color="blue"/>
                <stop offset="150%" stop-color="black"/>
            </linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(listOf(0f, 0.8f, 0.8f, 1f), g.stops.map { it.offset })
        }

    @Test
    fun `stop style declarations override presentation attributes`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="stop-color: #00ff00; stop-opacity: 0.25"/>
            </linearGradient></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            val stop = g.stops.single()
            assertEquals(Color.Resolved(0f, 1f, 0f, 1f), stop.stopColor)
            assertEquals(0.25f, stop.stopOpacity)
        }

    @Test
    fun `bad gradientUnits and spreadMethod warn and stay unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g" gradientUnits="bogus" spreadMethod="nope"/></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(g.gradientUnits)
            assertNull(g.spreadMethod)
            assertEquals(2, result.issues.count { it.severity == Severity.Warning })
        }

    // ---- Pin set A: malformed gradientTransform still unsets and warns once ----

    @Test
    fun `bad gradientTransform unsets the field and records exactly one warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g" gradientTransform="not(a transform)"/></svg>""",
                )
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(g.gradientTransform, "a malformed gradientTransform must fall back to null")
            assertEquals(
                1,
                result.issues.count { it.severity == Severity.Warning && "gradientTransform" in it.message },
                "exactly one gradientTransform warning expected; got ${result.issues}",
            )
        }

    // ---- Pin set B: the new canonical phrasing ------------------------------------------

    @Test
    fun `bad gradientTransform warning uses the canonical treating-as-unset phrasing`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g" gradientTransform="not(a transform)"/></svg>""",
                )
            assertTrue(
                result.issues.any {
                    it.severity == Severity.Warning &&
                        it.message == """could not parse gradientTransform="not(a transform)"; treating as unset"""
                },
                "expected the canonical readAttr phrasing for gradientTransform; got ${result.issues}",
            )
        }

    // ---- Pin set C: inherit short-circuits to null with no warning ----

    @Test
    fun `gradientTransform inherit stays null without warning`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><linearGradient id="g" gradientTransform="inherit"/></svg>""")
            val g =
                assertIs<SvgLinearGradient>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(g.gradientTransform, "inherit must unset gradientTransform")
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    // ---- Characterization pins: lock current <stop> parsing behaviour
    //      so the parseStop closure→accumulator refactor cannot drift it. These pin
    //      the §2 contract: defaults, CSS precedence (style overrides presentation,
    //      keep-prior on malformed), funnel phrasings/severities, and per-stop counts.

    @Test
    fun `stop with no colour or opacity defaults to opaque black at full opacity`() =
        runTest {
            val result = VektorParser.parse("""<svg><linearGradient id="g"><stop offset="0.5"/></linearGradient></svg>""")
            val stop = singleStop(result)
            assertEquals(Color.Resolved(0f, 0f, 0f, 1f), stop.stopColor, "unset stop-color defaults to opaque black")
            assertEquals(1f, stop.stopOpacity, "unset stop-opacity defaults to fully opaque")
            assertEquals(0.5f, stop.offset)
            assertTrue(result.issues.isEmpty(), "a valid bare stop must emit no issues; got ${result.issues}")
        }

    @Test
    fun `malformed stop-color presentation attr warns once and falls back to default black`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><linearGradient id="g"><stop offset="0" stop-color="not-a-color"/></linearGradient></svg>""")
            val stop = singleStop(result)
            assertEquals(Color.Resolved(0f, 0f, 0f, 1f), stop.stopColor, "malformed stop-color falls back to default black")
            assertEquals(1f, stop.stopOpacity)
            assertEquals(
                listOf("""could not parse stop-color="not-a-color"; treating as unset"""),
                result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                "exactly one canonical readAttr warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-opacity presentation attr warns once and falls back to 1`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><linearGradient id="g"><stop offset="0" stop-opacity="huge"/></linearGradient></svg>""")
            val stop = singleStop(result)
            assertEquals(1f, stop.stopOpacity, "malformed stop-opacity falls back to fully opaque")
            assertEquals(
                listOf("""could not parse stop-opacity="huge"; treating as unset"""),
                result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                "exactly one canonical readAttr warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-color in style keeps the presentation value rather than clobbering it`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="stop-color: nonsense"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result)
            assertEquals(
                Color.Resolved(1f, 0f, 0f, 1f),
                stop.stopColor,
                "a failed style coercion must keep the presentation red, not reset to default black",
            )
            assertEquals(
                listOf("could not parse stop-color: nonsense; ignoring the declaration"),
                result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                "exactly one canonical declaration warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `malformed stop-opacity in style keeps the presentation value rather than clobbering it`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-opacity="0.5" style="stop-opacity: bananas"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result)
            assertEquals(
                0.5f,
                stop.stopOpacity,
                "a failed style coercion must keep the presentation 0.5, not reset to default 1",
            )
            assertEquals(
                listOf("could not parse stop-opacity: bananas; ignoring the declaration"),
                result.issues.filter { it.severity == Severity.Warning }.map { it.message },
                "exactly one canonical declaration warning expected; got ${result.issues}",
            )
        }

    @Test
    fun `valid style declarations override both presentation colour and opacity`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" stop-opacity="0.1"
                      style="stop-color: #00ff00; stop-opacity: 0.25"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result)
            assertEquals(Color.Resolved(0f, 1f, 0f, 1f), stop.stopColor, "style stop-color overrides presentation red")
            assertEquals(0.25f, stop.stopOpacity, "style stop-opacity overrides presentation 0.1")
            assertTrue(result.issues.isEmpty(), "all values are valid; no issue expected; got ${result.issues}")
        }

    @Test
    fun `unknown style property on a stop is silently ignored with no warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-color="red" style="fill: blue; some-bogus-prop: x"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result)
            assertEquals(
                Color.Resolved(1f, 0f, 0f, 1f),
                stop.stopColor,
                "non-stop style props must not affect the stop colour",
            )
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "parseStop's else->Unit silently drops non-stop style props (no unknown-property warning); got ${result.issues}",
            )
        }

    @Test
    fun `stop-color inherit unsets to default black without warning`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><linearGradient id="g"><stop offset="0" stop-color="inherit"/></linearGradient></svg>""")
            val stop = singleStop(result)
            assertEquals(
                Color.Resolved(0f, 0f, 0f, 1f),
                stop.stopColor,
                "inherit short-circuits stop-color to unset, then default black applies",
            )
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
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
                val result = VektorParser.parse("<svg>$gradient</svg>")
                val stop = singleStop(result)
                assertEquals(SvgStop(0f, Color.Resolved(1f, 0f, 0f, 1f), 0.5f), stop, gradient)
                assertEquals(emptyList(), result.issues, gradient)
            }
        }

    @Test
    fun `only inherit takes the value of the gradient`() =
        runTest {
            for (stop in listOf("<stop/>", """<stop stop-color="initial" stop-opacity="unset"/>""", """<stop stop-color="nonsense"/>""")) {
                val result = VektorParser.parse("""<svg><linearGradient stop-color="red" stop-opacity="0.5">$stop</linearGradient></svg>""")
                assertEquals(SvgStop(0f, Color.Resolved(0f, 0f, 0f, 1f)), singleStop(result), stop)
            }
        }

    @Test
    fun `stop-opacity inherit unsets to default 1 without warning`() =
        runTest {
            val result =
                VektorParser.parse("""<svg><linearGradient id="g"><stop offset="0" stop-opacity="inherit"/></linearGradient></svg>""")
            val stop = singleStop(result)
            assertEquals(1f, stop.stopOpacity, "inherit short-circuits stop-opacity to unset, then default 1 applies")
            assertTrue(
                result.issues.none { it.severity == Severity.Warning },
                "inherit is legal and must not warn; got ${result.issues}",
            )
        }

    @Test
    fun `two malformed presentation surfaces on one stop warn exactly twice`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><linearGradient id="g">
                <stop offset="0" stop-color="bad" stop-opacity="worse"/>
            </linearGradient></svg>""",
                )
            val stop = singleStop(result)
            assertEquals(Color.Resolved(0f, 0f, 0f, 1f), stop.stopColor, "malformed stop-color falls back to default black")
            assertEquals(1f, stop.stopOpacity, "malformed stop-opacity falls back to fully opaque")
            assertEquals(
                2,
                result.issues.count { it.severity == Severity.Warning },
                "one warning per malformed presentation surface; got ${result.issues}",
            )
        }

    /** A `<stop>`'s single, fully-resolved colour/opacity, for terse pin assertions. */
    private fun singleStop(result: ParseResult): SvgStop =
        assertIs<SvgGradient>(
            result.doc.root.children
                .single(),
        ).stops.single()
}
