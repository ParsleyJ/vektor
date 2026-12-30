package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.style.EnableBackground
import com.parsleyj.vektor.core.style.ResolvedStyle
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
        assertEquals(EnableBackground.New(null), parseSvgEnableBackground("new"))
    }

    @Test
    fun `new with four numbers maps to New with the region`() {
        assertEquals(
            EnableBackground.New(Rect(1f, 2f, 30f, 40f)),
            parseSvgEnableBackground("new 1 2 30 40"),
        )
    }

    @Test
    fun `keywords are case insensitive`() {
        assertEquals(EnableBackground.New(null), parseSvgEnableBackground("New"))
        assertEquals(EnableBackground.New(Rect(1f, 2f, 3f, 4f)), parseSvgEnableBackground("NEW 1 2 3 4"))
    }

    @Test
    fun `negative x and y are allowed`() {
        assertEquals(EnableBackground.New(Rect(-1f, -2f, 3f, 4f)), parseSvgEnableBackground("new -1 -2 3 4"))
    }

    // =========================================================================
    // Rejection cases — all null (unset, resolved to accumulate)
    // =========================================================================

    @Test
    fun `blank yields null`() {
        assertNull(parseSvgEnableBackground(""))
        assertNull(parseSvgEnableBackground("   "))
    }

    @Test
    fun `inherit yields null`() {
        assertNull(parseSvgEnableBackground("inherit"))
    }

    @Test
    fun `a bad keyword yields null`() {
        assertNull(parseSvgEnableBackground("sometimes"))
    }

    @Test
    fun `two numbers yield null`() {
        assertNull(parseSvgEnableBackground("new 1 2"))
    }

    @Test
    fun `three numbers yield null`() {
        assertNull(parseSvgEnableBackground("new 1 2 3"))
    }

    @Test
    fun `five numbers yield null`() {
        assertNull(parseSvgEnableBackground("new 1 2 3 4 5"))
    }

    @Test
    fun `zero width yields null`() {
        assertNull(parseSvgEnableBackground("new 1 2 0 4"))
    }

    @Test
    fun `negative height yields null`() {
        assertNull(parseSvgEnableBackground("new 1 2 3 -4"))
    }

    @Test
    fun `a non-numeric component yields null`() {
        assertNull(parseSvgEnableBackground("new 1 two 3 4"))
    }

    @Test
    fun `a kotlin-style float suffix is not an SVG number`() {
        assertNull(parseSvgEnableBackground("new 1f 2 3 4"))
    }

    @Test
    fun `a non-finite component yields null`() {
        assertNull(parseSvgEnableBackground("new 1 2 NaN 4"))
        assertNull(parseSvgEnableBackground("new 1 2 3 Infinity"))
    }

    @Test
    fun `accumulate with a region yields null`() {
        assertNull(parseSvgEnableBackground("accumulate 1 2 3 4"))
    }

    // =========================================================================
    // End to end: attribute, style attribute, style sheet
    // =========================================================================

    @Test
    fun `the presentation attribute sets the property on a container`() =
        runTest {
            val group = parseGroup("""<g enable-background="new 1 2 30 40"><rect width="1" height="1"/></g>""")
            assertEquals(EnableBackground.New(Rect(1f, 2f, 30f, 40f)), group.style.enableBackground)
        }

    @Test
    fun `the style attribute sets the property`() =
        runTest {
            val group = parseGroup("""<g style="enable-background: new"><rect width="1" height="1"/></g>""")
            assertEquals(EnableBackground.New(null), group.style.enableBackground)
        }

    @Test
    fun `a style sheet rule sets the property`() =
        runTest {
            val group =
                parseGroup(
                    """<style>#a { enable-background: new }</style><g id="a"><rect width="1" height="1"/></g>""",
                )
            assertEquals(EnableBackground.New(null), group.style.enableBackground)
        }

    @Test
    fun `an invalid attribute value warns and stays unset and resolves to accumulate`() =
        runTest {
            val result = VektorParser.parse("""<svg><g enable-background="new 1 2"><rect width="1" height="1"/></g></svg>""")
            val group =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(group.style.enableBackground, "an invalid value leaves the property unset")
            assertEquals(EnableBackground.Accumulate, ResolvedStyle(group.style).enableBackground)
            assertTrue(
                result.issues.any { issue -> "could not parse enable-background" in issue.message },
                "an invalid value reports the usual unreadable-value issue: ${result.issues}",
            )
        }

    @Test
    fun `an invalid declaration warns and keeps an earlier value`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><g style="enable-background: new; enable-background: new 1 2"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertEquals(EnableBackground.New(null), group.style.enableBackground)
            assertTrue(result.issues.any { issue -> "could not parse enable-background" in issue.message })
        }

    @Test
    fun `a kotlin-style float suffix in the region falls back with a warning`() =
        runTest {
            val result = VektorParser.parse("""<svg><g enable-background="new 1f 2 3 4"><rect width="1" height="1"/></g></svg>""")
            val group =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(group.style.enableBackground, "1f is not an SVG <number>, so the value is unreadable")
            assertEquals(EnableBackground.Accumulate, ResolvedStyle(group.style).enableBackground)
            assertTrue(
                result.issues.any { issue -> "could not parse enable-background" in issue.message },
                "the unreadable value reports the usual issue: ${result.issues}",
            )
        }

    @Test
    fun `accumulate unsets the property without a warning and resolves to Accumulate`() =
        runTest {
            for (keyword in listOf("accumulate", "ACCUMULATE")) {
                val result = VektorParser.parse("""<svg><g enable-background="$keyword"><rect width="1" height="1"/></g></svg>""")
                val group =
                    assertIs<SvgG>(
                        result.doc.root.children
                            .single(),
                    )
                assertNull(group.style.enableBackground, "accumulate is the clearing keyword: unset, not stored")
                assertEquals(EnableBackground.Accumulate, ResolvedStyle(group.style).enableBackground)
                assertTrue(result.issues.isEmpty(), "accumulate is valid and must not warn: ${result.issues}")
            }
        }

    @Test
    fun `the property is not inherited`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><g enable-background="new"><g id="inner"><rect width="1" height="1"/></g></g></svg>""",
                )
            val outer =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            val inner = assertIs<SvgG>(outer.children.single())
            assertEquals(EnableBackground.New(null), outer.style.enableBackground)
            assertNull(inner.style.enableBackground, "enable-background must not reach the child group")
        }

    @Test
    fun `a clear keyword unsets the property`() =
        runTest {
            val result =
                VektorParser.parse(
                    """<svg><g enable-background="new" style="enable-background: initial"><rect width="1" height="1"/></g></svg>""",
                )
            val group =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(group.style.enableBackground)
        }

    // =========================================================================
    // Writer round-trip
    // =========================================================================

    @Test
    fun `new and new with a region round-trip through the writer`() =
        runTest {
            val bare = roundTrip("""<svg><g enable-background="new"><rect width="1" height="1"/></g></svg>""")
            assertTrue("""enable-background="new"""" in bare.written, bare.written)
            val region = roundTrip("""<svg><g enable-background="new 1 2 30 40"><rect width="1" height="1"/></g></svg>""")
            assertTrue("""enable-background="new 1 2 30 40"""" in region.written, region.written)
        }

    @Test
    fun `accumulate writes nothing`() =
        runTest {
            val result = VektorParser.parse("""<svg><g enable-background="accumulate"><rect width="1" height="1"/></g></svg>""")
            val group =
                assertIs<SvgG>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(group.style.enableBackground)
            val written = writeSvg(result.doc)
            assertTrue("enable-background" !in written.svg, written.svg)
            val reparsed = VektorParser.parse(written.svg).doc
            val reparsedGroup = assertIs<SvgG>(reparsed.root.children.single())
            assertNull(reparsedGroup.style.enableBackground)
            assertEquals(EnableBackground.Accumulate, ResolvedStyle(reparsedGroup.style).enableBackground)
        }

    private suspend fun parseGroup(body: String): SvgG =
        assertIs<SvgG>(
            VektorParser
                .parse("<svg>$body</svg>")
                .doc.root.children
                .single(),
        )
}
