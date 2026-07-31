package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feOffset>` (issue #199, FLT-4).
 *
 * The stub in [parseFeOffset] always returns `Offset(dx=0f, dy=0f)`
 * regardless of authored `dx`/`dy` attributes, so every test that
 * asserts on non-zero values fails until GREEN is implemented.
 *
 * "Forward lock" tests (marked in comments) exercise the zero/default
 * path that the stub already handles correctly — they PASS now and act
 * as regression guards.
 *
 * Structure mirrors [FeColorMatrixParseTest]: `parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Offset] values.
 */
class FeOffsetParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleOffset(svg: String): FilterPrimitive.Offset {
        val result = parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.Offset>(filter.primitives.single())
    }

    // ---- dx and dy present -----------------------------------------------

    /**
     * `<feOffset dx="20" dy="40"/>` must parse to `Offset(dx=20f, dy=40f)`.
     *
     * RED: stub returns `(0, 0)` so assertEquals on 20f/40f fails.
     */
    @Test
    fun `feOffset parses dx and dy into Offset primitive`() =
        runTest {
            val offset =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset dx="20" dy="40"/></filter></svg>""",
                )
            assertFloatEquals(20f, offset.dx, message = "dx must be 20")
            assertFloatEquals(40f, offset.dy, message = "dy must be 40")
        }

    /**
     * `<feOffset/>` (no attributes) → `Offset(dx=0f, dy=0f)` per SVG §15.10
     * lacuna value of 0.
     *
     * FORWARD LOCK: stub already returns (0, 0).
     * @covers SVG11.15.21.01
     */
    @Test
    fun `feOffset defaults dx and dy to zero when omitted`() =
        runTest {
            val offset =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset/></filter></svg>""",
                )
            assertFloatEquals(0f, offset.dx, message = "absent dx must default to 0")
            assertFloatEquals(0f, offset.dy, message = "absent dy must default to 0")
        }

    /**
     * `<feOffset dx="-15" dy="-25"/>` must parse negative floats.
     *
     * RED: stub returns (0, 0); asserting −15 and −25 fails.
     */
    @Test
    fun `feOffset parses negative dx and dy`() =
        runTest {
            val offset =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset dx="-15" dy="-25"/></filter></svg>""",
                )
            assertFloatEquals(-15f, offset.dx, message = "dx must be -15")
            assertFloatEquals(-25f, offset.dy, message = "dy must be -25")
        }

    /**
     * `<feOffset dx="2.5"/>` must parse a fractional value.
     *
     * RED: stub ignores dx; asserting 2.5f fails.
     */
    @Test
    fun `feOffset parses fractional dx and dy`() =
        runTest {
            val offset =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset dx="2.5"/></filter></svg>""",
                )
            assertFloatEquals(2.5f, offset.dx, message = "dx must be 2.5")
            // dy absent → defaults to 0 (FORWARD LOCK for the dy side).
            assertFloatEquals(0f, offset.dy, message = "absent dy must default to 0")
        }

    /**
     * Only `dx` provided: the set axis must be read, the absent axis
     * defaults to 0.  And the inverse: only `dy` provided.
     *
     * RED: stub ignores attributes, so the non-zero parsed axis fails.
     */
    @Test
    fun `feOffset with only dx defaults dy to zero`() =
        runTest {
            val offsetDxOnly =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset dx="30"/></filter></svg>""",
                )
            assertFloatEquals(30f, offsetDxOnly.dx, message = "dx must be 30")
            assertFloatEquals(0f, offsetDxOnly.dy, message = "absent dy must default to 0")

            val offsetDyOnly =
                parseSingleOffset(
                    """<svg><filter id="f"><feOffset dy="50"/></filter></svg>""",
                )
            assertFloatEquals(0f, offsetDyOnly.dx, message = "absent dx must default to 0")
            assertFloatEquals(50f, offsetDyOnly.dy, message = "dy must be 50")
        }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertFloatEquals(
    expected: Float,
    actual: Float,
    eps: Float = 0.0001f,
    message: String? = null,
) {
    val diff = abs(expected - actual)
    assertTrue(
        diff <= eps,
        (message?.let { "$it: " } ?: "") +
            "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}
