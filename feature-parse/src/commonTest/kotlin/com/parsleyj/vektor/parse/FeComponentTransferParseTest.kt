package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feComponentTransfer>`.
 *
 * Structure mirrors [FeColorMatrixParseTest]: `VektorParser.parse(svg)` → unwrap
 * [SvgFilter] → assert [FilterPrimitive.ComponentTransfer] channel fields.
 */
class FeComponentTransferParseTest {
    // ---- Helpers --------------------------------------------------------

    @Test
    fun `feFuncR table parses tableValues into Table`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues="0 0.5 1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Table>(value = ct.r, message = "feFuncR type=table must produce Table")
            assertEquals(expected = 3, actual = fn.values.size, message = "tableValues must parse 3 entries")
            assertFloatEquals(expected = 0f, actual = fn.values[0], message = "values[0] must be 0")
            assertFloatEquals(expected = 0.5f, actual = fn.values[1], message = "values[1] must be 0.5")
            assertFloatEquals(expected = 1f, actual = fn.values[2], message = "values[2] must be 1")
        }

    // ---- type=table -----------------------------------------------------

    @Test
    fun `feFuncG discrete parses tableValues into Discrete`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncG type="discrete" tableValues="0 0.25 0.75 1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Discrete>(
                    value = ct.g,
                    message = "feFuncG type=discrete must produce Discrete",
                )
            assertEquals(expected = 4, actual = fn.values.size, message = "tableValues must parse 4 entries")
            assertFloatEquals(expected = 0f, actual = fn.values[0], message = "values[0] must be 0")
            assertFloatEquals(expected = 0.25f, actual = fn.values[1], message = "values[1] must be 0.25")
            assertFloatEquals(expected = 0.75f, actual = fn.values[2], message = "values[2] must be 0.75")
            assertFloatEquals(expected = 1f, actual = fn.values[3], message = "values[3] must be 1")
        }

    @Test
    fun `feFuncB linear reads slope and intercept`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncB type="linear" slope="0.5" intercept="0.1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Linear>(value = ct.b, message = "feFuncB type=linear must produce Linear")
            assertFloatEquals(expected = 0.5f, actual = fn.slope, message = "slope must be 0.5")
            assertFloatEquals(expected = 0.1f, actual = fn.intercept, message = "intercept must be 0.1")
        }

    @Test
    fun `feFuncA gamma reads amplitude exponent offset`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncA type="gamma" amplitude="2" exponent="0.5" offset="0.1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Gamma>(value = ct.a, message = "feFuncA type=gamma must produce Gamma")
            assertFloatEquals(expected = 2f, actual = fn.amplitude, message = "amplitude must be 2")
            assertFloatEquals(expected = 0.5f, actual = fn.exponent, message = "exponent must be 0.5")
            assertFloatEquals(expected = 0.1f, actual = fn.offset, message = "offset must be 0.1")
        }

    @Test
    fun `feFunc type identity yields Identity`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="identity"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Identity>(
                value = ct.r,
                message = "feFuncR type=identity must produce Identity",
            )
        }

    /** @covers SVG11.15.11.01 */
    @Test
    fun `a missing feFunc child defaults that channel to Identity`() =
        runTest {
            // Only feFuncR is present; feFuncG/B/A should default to Identity.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.5" intercept="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            // G, B, A absent → all Identity
            assertIs<TransferFunction.Identity>(value = ct.g, message = "absent feFuncG must default to Identity")
            assertIs<TransferFunction.Identity>(value = ct.b, message = "absent feFuncB must default to Identity")
            assertIs<TransferFunction.Identity>(value = ct.a, message = "absent feFuncA must default to Identity")
        }

    @Test
    fun `self-closing feComponentTransfer yields all identity channels`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer/>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Identity>(value = ct.r, message = "self-close: r must be Identity")
            assertIs<TransferFunction.Identity>(value = ct.g, message = "self-close: g must be Identity")
            assertIs<TransferFunction.Identity>(value = ct.b, message = "self-close: b must be Identity")
            assertIs<TransferFunction.Identity>(value = ct.a, message = "self-close: a must be Identity")
        }

    @Test
    fun `all four channels parse independently`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.8" intercept="0"/>
                        <feFuncG type="table" tableValues="0 1"/>
                        <feFuncB type="discrete" tableValues="0 0.5 1"/>
                        <feFuncA type="gamma" amplitude="1" exponent="2" offset="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Linear>(value = ct.r, message = "R must parse as Linear")
            assertIs<TransferFunction.Table>(value = ct.g, message = "G must parse as Table")
            assertIs<TransferFunction.Discrete>(value = ct.b, message = "B must parse as Discrete")
            assertIs<TransferFunction.Gamma>(value = ct.a, message = "A must parse as Gamma")
        }

    @Test
    fun `unknown feFunc type falls back to Identity`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="random"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            // Unknown type → Identity (SVG §15.11 default)
            assertIs<TransferFunction.Identity>(
                value = ct.r,
                message = "unknown type keyword must fall back to Identity",
            )
        }

    @Test
    fun `linear with invalid slope falls back to default one`() =
        runTest {
            // "0.5px" is not a valid float — slope must fall back to default 1.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.5px" intercept="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Linear>(
                    value = ct.r,
                    message = "type=linear with bad slope must still produce Linear",
                )
            assertFloatEquals(expected = 1f, actual = fn.slope, message = "invalid slope must default to 1")
        }

    @Test
    fun `gamma with invalid offset falls back to default zero`() =
        runTest {
            // "abc" is not a valid float — offset must fall back to 0.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncA type="gamma" amplitude="1" exponent="1" offset="abc"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Gamma>(
                    value = ct.a,
                    message = "type=gamma with bad offset must still produce Gamma",
                )
            assertFloatEquals(expected = 0f, actual = fn.offset, message = "invalid offset must default to 0")
        }

    @Test
    fun `empty tableValues yields an empty Table`() =
        runTest {
            // tableValues="" → empty list → Table with 0 entries → maps to identity at LUT time.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues=""/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Table>(value = ct.r, message = "empty tableValues must still produce Table")
            assertTrue(
                actual = fn.values.isEmpty(),
                message = "empty tableValues must parse to an empty list; got ${fn.values}",
            )
        }

    @Test
    fun `non numeric tableValues yields an empty Table`() =
        runTest {
            // tableValues="1px" is non-numeric → empty list.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues="1px"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Table>(
                    value = ct.r,
                    message = "non-numeric tableValues must still produce Table",
                )
            assertTrue(
                actual = fn.values.isEmpty(),
                message = "non-numeric tableValues must parse to an empty list; got ${fn.values}",
            )
        }

    @Test
    fun `duplicate feFuncB keeps the last function`() =
        runTest {
            // Two <feFuncB> children: last one (linear) wins.
            val ct =
                parseSingleComponentTransfer(
                    svg = """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncB type="discrete" tableValues="0 1"/>
                        <feFuncB type="linear" slope="0.3" intercept="0.2"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn =
                assertIs<TransferFunction.Linear>(
                    value = ct.b,
                    message = "last feFuncB (linear) must win over first (discrete)",
                )
            assertFloatEquals(expected = 0.3f, actual = fn.slope, message = "slope of last feFuncB must be 0.3")
            assertFloatEquals(expected = 0.2f, actual = fn.intercept, message = "intercept of last feFuncB must be 0.2")
        }

    private suspend fun parseSingleComponentTransfer(svg: String): FilterPrimitive.ComponentTransfer {
        val result = VektorParser.parse(xml = svg)
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return assertIs<FilterPrimitive.ComponentTransfer>(value = filter.primitives.single())
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertFloatEquals(
    expected: Float,
    actual: Float,
    message: String? = null,
) {
    val diff = kotlin.math.abs(x = expected - actual)
    assertTrue(
        actual = diff <= 0.0001f,
        message = message ?: "expected $actual to be within 0.0001 of $expected (diff=$diff)",
    )
}
