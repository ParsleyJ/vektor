package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feComponentTransfer>` (issue #198, FLT-3).
 *
 * The stub in [parseFeComponentTransfer] skips all `feFunc*` children and
 * returns all-[TransferFunction.Identity], so every test that asserts on a
 * non-Identity channel fails until GREEN is implemented.
 *
 * "Forward lock" tests (marked in comments) exercise the identity or
 * degenerate paths that the stub already handles correctly — they pass
 * against the current code and act as regression guards.
 *
 * Structure mirrors [FeColorMatrixParseTest]: `parse(svg)` → unwrap
 * [SvgFilter] → assert [FilterPrimitive.ComponentTransfer] channel fields.
 */
class FeComponentTransferParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleComponentTransfer(svg: String): FilterPrimitive.ComponentTransfer {
        val result = parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.ComponentTransfer>(filter.primitives.single())
    }

    // ---- type=table -----------------------------------------------------

    @Test
    fun `feFuncR table parses tableValues into Table`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues="0 0.5 1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Table>(ct.r, "feFuncR type=table must produce Table")
            assertEquals(3, fn.values.size, "tableValues must parse 3 entries")
            assertFloatEquals(0f, fn.values[0], "values[0] must be 0")
            assertFloatEquals(0.5f, fn.values[1], "values[1] must be 0.5")
            assertFloatEquals(1f, fn.values[2], "values[2] must be 1")
        }

    @Test
    fun `feFuncG discrete parses tableValues into Discrete`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncG type="discrete" tableValues="0 0.25 0.75 1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Discrete>(ct.g, "feFuncG type=discrete must produce Discrete")
            assertEquals(4, fn.values.size, "tableValues must parse 4 entries")
            assertFloatEquals(0f, fn.values[0], "values[0] must be 0")
            assertFloatEquals(0.25f, fn.values[1], "values[1] must be 0.25")
            assertFloatEquals(0.75f, fn.values[2], "values[2] must be 0.75")
            assertFloatEquals(1f, fn.values[3], "values[3] must be 1")
        }

    @Test
    fun `feFuncB linear reads slope and intercept`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncB type="linear" slope="0.5" intercept="0.1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Linear>(ct.b, "feFuncB type=linear must produce Linear")
            assertFloatEquals(0.5f, fn.slope, "slope must be 0.5")
            assertFloatEquals(0.1f, fn.intercept, "intercept must be 0.1")
        }

    @Test
    fun `feFuncA gamma reads amplitude exponent offset`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncA type="gamma" amplitude="2" exponent="0.5" offset="0.1"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Gamma>(ct.a, "feFuncA type=gamma must produce Gamma")
            assertFloatEquals(2f, fn.amplitude, "amplitude must be 2")
            assertFloatEquals(0.5f, fn.exponent, "exponent must be 0.5")
            assertFloatEquals(0.1f, fn.offset, "offset must be 0.1")
        }

    @Test
    fun `feFunc type identity yields Identity`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="identity"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Identity>(
                ct.r,
                "feFuncR type=identity must produce Identity",
            )
        }

    /** @covers SVG11.15.11.01 */
    @Test
    fun `a missing feFunc child defaults that channel to Identity`() =
        runTest {
            // Only feFuncR is present; feFuncG/B/A should default to Identity.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.5" intercept="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            // G, B, A absent → all Identity
            assertIs<TransferFunction.Identity>(ct.g, "absent feFuncG must default to Identity")
            assertIs<TransferFunction.Identity>(ct.b, "absent feFuncB must default to Identity")
            assertIs<TransferFunction.Identity>(ct.a, "absent feFuncA must default to Identity")
        }

    @Test
    fun `self-closing feComponentTransfer yields all identity channels`() =
        runTest {
            // FORWARD LOCK: the stub already returns all-Identity for self-close.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer/>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Identity>(ct.r, "self-close: r must be Identity")
            assertIs<TransferFunction.Identity>(ct.g, "self-close: g must be Identity")
            assertIs<TransferFunction.Identity>(ct.b, "self-close: b must be Identity")
            assertIs<TransferFunction.Identity>(ct.a, "self-close: a must be Identity")
        }

    @Test
    fun `all four channels parse independently`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.8" intercept="0"/>
                        <feFuncG type="table" tableValues="0 1"/>
                        <feFuncB type="discrete" tableValues="0 0.5 1"/>
                        <feFuncA type="gamma" amplitude="1" exponent="2" offset="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            assertIs<TransferFunction.Linear>(ct.r, "R must parse as Linear")
            assertIs<TransferFunction.Table>(ct.g, "G must parse as Table")
            assertIs<TransferFunction.Discrete>(ct.b, "B must parse as Discrete")
            assertIs<TransferFunction.Gamma>(ct.a, "A must parse as Gamma")
        }

    @Test
    fun `unknown feFunc type falls back to Identity`() =
        runTest {
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="random"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            // Unknown type → Identity (SVG §15.11 default)
            assertIs<TransferFunction.Identity>(
                ct.r,
                "unknown type keyword must fall back to Identity",
            )
        }

    @Test
    fun `linear with invalid slope falls back to default one`() =
        runTest {
            // "0.5px" is not a valid float — slope must fall back to default 1.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="linear" slope="0.5px" intercept="0"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Linear>(ct.r, "type=linear with bad slope must still produce Linear")
            assertFloatEquals(1f, fn.slope, "invalid slope must default to 1")
        }

    @Test
    fun `gamma with invalid offset falls back to default zero`() =
        runTest {
            // "abc" is not a valid float — offset must fall back to 0.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncA type="gamma" amplitude="1" exponent="1" offset="abc"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Gamma>(ct.a, "type=gamma with bad offset must still produce Gamma")
            assertFloatEquals(0f, fn.offset, "invalid offset must default to 0")
        }

    @Test
    fun `empty tableValues yields an empty Table`() =
        runTest {
            // tableValues="" → empty list → Table with 0 entries → maps to identity at LUT time.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues=""/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Table>(ct.r, "empty tableValues must still produce Table")
            assertTrue(fn.values.isEmpty(), "empty tableValues must parse to an empty list; got ${fn.values}")
        }

    @Test
    fun `non numeric tableValues yields an empty Table`() =
        runTest {
            // tableValues="1px" is non-numeric → empty list.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncR type="table" tableValues="1px"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Table>(ct.r, "non-numeric tableValues must still produce Table")
            assertTrue(fn.values.isEmpty(), "non-numeric tableValues must parse to an empty list; got ${fn.values}")
        }

    @Test
    fun `duplicate feFuncB keeps the last function`() =
        runTest {
            // Two <feFuncB> children: last one (linear) wins.
            val ct =
                parseSingleComponentTransfer(
                    """<svg><filter id="f">
                    <feComponentTransfer>
                        <feFuncB type="discrete" tableValues="0 1"/>
                        <feFuncB type="linear" slope="0.3" intercept="0.2"/>
                    </feComponentTransfer>
                </filter></svg>""",
                )
            val fn = assertIs<TransferFunction.Linear>(ct.b, "last feFuncB (linear) must win over first (discrete)")
            assertFloatEquals(0.3f, fn.slope, "slope of last feFuncB must be 0.3")
            assertFloatEquals(0.2f, fn.intercept, "intercept of last feFuncB must be 0.2")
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
    val diff = kotlin.math.abs(expected - actual)
    assertTrue(
        diff <= 0.0001f,
        message ?: "expected $actual to be within 0.0001 of $expected (diff=$diff)",
    )
}
