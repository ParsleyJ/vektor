package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.parse.VektorParser
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feOffset>`.
 *
 * Structure mirrors [FeColorMatrixParseTest]: `VektorParser.parse(svg)` → assert
 * `result.doc` shape + the parsed [FilterPrimitive.Offset] values.
 */
class FeOffsetParseTest {
    // ---- Helpers --------------------------------------------------------

    /**
     * `<feOffset dx="20" dy="40"/>` must parse to `Offset(dx=20f, dy=40f)`.
     */
    @Test
    fun `feOffset parses dx and dy into Offset primitive`() =
        runTest {
            val offset =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset dx="20" dy="40"/></filter></svg>""",
                )
            assertFloatEquals(expected = 20f, actual = offset.dx, message = "dx must be 20")
            assertFloatEquals(expected = 40f, actual = offset.dy, message = "dy must be 40")
        }

    // ---- dx and dy present -----------------------------------------------

    /**
     * `<feOffset/>` (no attributes) → `Offset(dx=0f, dy=0f)` per SVG §15.21
     * lacuna value of 0.
     *
     * @covers SVG11.15.21.01
     */
    @Test
    fun `feOffset defaults dx and dy to zero when omitted`() =
        runTest {
            val offset =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset/></filter></svg>""",
                )
            assertFloatEquals(expected = 0f, actual = offset.dx, message = "absent dx must default to 0")
            assertFloatEquals(expected = 0f, actual = offset.dy, message = "absent dy must default to 0")
        }

    /**
     * `<feOffset dx="-15" dy="-25"/>` must parse negative floats.
     */
    @Test
    fun `feOffset parses negative dx and dy`() =
        runTest {
            val offset =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset dx="-15" dy="-25"/></filter></svg>""",
                )
            assertFloatEquals(expected = -15f, actual = offset.dx, message = "dx must be -15")
            assertFloatEquals(expected = -25f, actual = offset.dy, message = "dy must be -25")
        }

    /**
     * `<feOffset dx="2.5"/>` must parse a fractional value.
     */
    @Test
    fun `feOffset parses fractional dx and dy`() =
        runTest {
            val offset =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset dx="2.5"/></filter></svg>""",
                )
            assertFloatEquals(expected = 2.5f, actual = offset.dx, message = "dx must be 2.5")
            // dy absent → defaults to 0.
            assertFloatEquals(expected = 0f, actual = offset.dy, message = "absent dy must default to 0")
        }

    /**
     * Only `dx` provided: the set axis must be read, the absent axis
     * defaults to 0.  And the inverse: only `dy` provided.
     */
    @Test
    fun `feOffset with only dx defaults dy to zero`() =
        runTest {
            val offsetDxOnly =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset dx="30"/></filter></svg>""",
                )
            assertFloatEquals(expected = 30f, actual = offsetDxOnly.dx, message = "dx must be 30")
            assertFloatEquals(expected = 0f, actual = offsetDxOnly.dy, message = "absent dy must default to 0")

            val offsetDyOnly =
                parseSingleOffset(
                    svg = """<svg><filter id="f"><feOffset dy="50"/></filter></svg>""",
                )
            assertFloatEquals(expected = 0f, actual = offsetDyOnly.dx, message = "absent dx must default to 0")
            assertFloatEquals(expected = 50f, actual = offsetDyOnly.dy, message = "dy must be 50")
        }

    private suspend fun parseSingleOffset(svg: String): FilterPrimitive.Offset {
        val result = VektorParser.parse(xml = svg)
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return assertIs<FilterPrimitive.Offset>(value = filter.primitives.single())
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
    val diff = abs(x = expected - actual)
    assertTrue(
        actual = diff <= eps,
        message =
            (message?.let { "$it: " } ?: "") +
                "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}
