package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.style.EnableBackground
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.core.writeSvg
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgEnableBackground
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser, cascade and writer contracts for `enable-background` (SVG 1.1
 * §14.4, ADR-0037 Decision 4): `accumulate` | `new` | `new x y w h`, as a
 * presentation attribute and via CSS, not inherited, initial `accumulate`.
 * An invalid value reports the usual unreadable-value issue and leaves the
 * property unset, which resolves to [EnableBackground.Accumulate].
 */
class EnableBackgroundTest {
    // =========================================================================
    // parseSvgEnableBackground — coercion unit tests
    // =========================================================================

    @Test
    fun `bare new maps to New without a region`() {
        assertEquals(expected = EnableBackground.New(region = null), actual = parseSvgEnableBackground(raw = "new"))
    }

    @Test
    fun `new with four numbers maps to New with the region`() {
        assertEquals(
            expected = EnableBackground.New(region = Rect(x = 1f, y = 2f, width = 30f, height = 40f)),
            actual = parseSvgEnableBackground(raw = "new 1 2 30 40"),
        )
    }

    @Test
    fun `keywords are case insensitive`() {
        assertEquals(expected = EnableBackground.New(region = null), actual = parseSvgEnableBackground(raw = "New"))
        assertEquals(
            expected = EnableBackground.New(region = Rect(x = 1f, y = 2f, width = 3f, height = 4f)),
            actual = parseSvgEnableBackground(raw = "NEW 1 2 3 4"),
        )
    }

    @Test
    fun `negative x and y are allowed`() {
        assertEquals(
            expected = EnableBackground.New(region = Rect(x = -1f, y = -2f, width = 3f, height = 4f)),
            actual = parseSvgEnableBackground(raw = "new -1 -2 3 4"),
        )
    }

    // =========================================================================
    // Rejection cases — all null (unset, resolved to accumulate)
    // =========================================================================

    @Test
    fun `blank yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = ""))
        assertNull(actual = parseSvgEnableBackground(raw = "   "))
    }

    @Test
    fun `inherit yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "inherit"))
    }

    @Test
    fun `a bad keyword yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "sometimes"))
    }

    @Test
    fun `two numbers yield null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2"))
    }

    @Test
    fun `three numbers yield null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 3"))
    }

    @Test
    fun `five numbers yield null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 3 4 5"))
    }

    @Test
    fun `zero width yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 0 4"))
    }

    @Test
    fun `negative height yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 3 -4"))
    }

    @Test
    fun `a non-numeric component yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 two 3 4"))
    }

    @Test
    fun `a kotlin-style float suffix is not an SVG number`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1f 2 3 4"))
    }

    @Test
    fun `a non-finite component yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 NaN 4"))
        assertNull(actual = parseSvgEnableBackground(raw = "new 1 2 3 Infinity"))
    }

    @Test
    fun `accumulate with a region yields null`() {
        assertNull(actual = parseSvgEnableBackground(raw = "accumulate 1 2 3 4"))
    }

    // =========================================================================
    // End to end: attribute, style attribute, style sheet
    // =========================================================================

    @Test
    fun `the presentation attribute sets the property on a container`() =
        runTest {
            val group = parseGroup(body = """<g enable-background="new 1 2 30 40"><rect width="1" height="1"/></g>""")
            assertEquals(
                expected = EnableBackground.New(region = Rect(x = 1f, y = 2f, width = 30f, height = 40f)),
                actual = group.style.enableBackground,
            )
        }

    @Test
    fun `the style attribute sets the property`() =
        runTest {
            val group = parseGroup(body = """<g style="enable-background: new"><rect width="1" height="1"/></g>""")
            assertEquals(expected = EnableBackground.New(region = null), actual = group.style.enableBackground)
        }

    @Test
    fun `a style sheet rule sets the property`() =
        runTest {
            val group =
                parseGroup(
                    body = """<style>#a { enable-background: new }</style><g id="a"><rect width="1" height="1"/></g>""",
                )
            assertEquals(expected = EnableBackground.New(region = null), actual = group.style.enableBackground)
        }

    @Test
    fun `an invalid attribute value warns and stays unset and resolves to accumulate`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g enable-background="new 1 2"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = group.style.enableBackground, message = "an invalid value leaves the property unset")
            assertEquals(
                expected = EnableBackground.Accumulate,
                actual = ResolvedStyle(style = group.style).enableBackground,
            )
            assertTrue(
                actual = result.issues.any { issue -> "could not parse enable-background" in issue.message },
                message = "an invalid value reports the usual unreadable-value issue: ${result.issues}",
            )
        }

    @Test
    fun `an invalid declaration warns and keeps an earlier value`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g style="enable-background: new; enable-background: new 1 2"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertEquals(expected = EnableBackground.New(region = null), actual = group.style.enableBackground)
            assertTrue(actual = result.issues.any { issue -> "could not parse enable-background" in issue.message })
        }

    @Test
    fun `a kotlin-style float suffix in the region falls back with a warning`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g enable-background="new 1f 2 3 4"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(
                actual = group.style.enableBackground,
                message = "1f is not an SVG <number>, so the value is unreadable",
            )
            assertEquals(
                expected = EnableBackground.Accumulate,
                actual = ResolvedStyle(style = group.style).enableBackground,
            )
            assertTrue(
                actual = result.issues.any { issue -> "could not parse enable-background" in issue.message },
                message = "the unreadable value reports the usual issue: ${result.issues}",
            )
        }

    @Test
    fun `accumulate unsets the property without a warning and resolves to Accumulate`() =
        runTest {
            for (keyword in listOf("accumulate", "ACCUMULATE")) {
                val result =
                    VektorParser.parse(
                        xml = """<svg><g enable-background="$keyword"><rect width="1" height="1"/></g></svg>""",
                    )
                val group =
                    assertIs<SvgG>(
                        value =
                            result.doc.root.children
                                .single(),
                    )
                assertNull(
                    actual = group.style.enableBackground,
                    message = "accumulate is the clearing keyword: unset, not stored",
                )
                assertEquals(
                    expected = EnableBackground.Accumulate,
                    actual = ResolvedStyle(style = group.style).enableBackground,
                )
                assertTrue(
                    actual = result.issues.isEmpty(),
                    message = "accumulate is valid and must not warn: ${result.issues}",
                )
            }
        }

    @Test
    fun `the property is not inherited`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g enable-background="new"><g id="inner"><rect width="1" height="1"/></g></g></svg>""",
                )
            val outer =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            val inner = assertIs<SvgG>(value = outer.children.single())
            assertEquals(expected = EnableBackground.New(region = null), actual = outer.style.enableBackground)
            assertNull(
                actual = inner.style.enableBackground,
                message = "enable-background must not reach the child group",
            )
        }

    @Test
    fun `a clear keyword unsets the property`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g enable-background="new" style="enable-background: initial"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = group.style.enableBackground)
        }

    // =========================================================================
    // Writer round-trip
    // =========================================================================

    @Test
    fun `new and new with a region round-trip through the writer`() =
        runTest {
            val bare = roundTrip(xml = """<svg><g enable-background="new"><rect width="1" height="1"/></g></svg>""")
            assertTrue(actual = """enable-background="new"""" in bare.written, message = bare.written)
            val region =
                roundTrip(xml = """<svg><g enable-background="new 1 2 30 40"><rect width="1" height="1"/></g></svg>""")
            assertTrue(actual = """enable-background="new 1 2 30 40"""" in region.written, message = region.written)
        }

    @Test
    fun `accumulate writes nothing`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><g enable-background="accumulate"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(actual = group.style.enableBackground)
            val written = writeSvg(doc = result.doc)
            assertTrue(actual = "enable-background" !in written.svg, message = written.svg)
            val reparsed = VektorParser.parse(xml = written.svg).doc
            val reparsedGroup = assertIs<SvgG>(value = reparsed.root.children.single())
            assertNull(actual = reparsedGroup.style.enableBackground)
            assertEquals(
                expected = EnableBackground.Accumulate,
                actual = ResolvedStyle(style = reparsedGroup.style).enableBackground,
            )
        }

    private suspend fun parseGroup(body: String): SvgG =
        assertIs<SvgG>(
            value =
                VektorParser
                    .parse(xml = "<svg>$body</svg>")
                    .doc.root.children
                    .single(),
        )
}
