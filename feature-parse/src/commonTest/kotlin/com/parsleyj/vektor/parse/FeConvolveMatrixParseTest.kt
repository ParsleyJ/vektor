package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.testsupport.assertCloseTo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feConvolveMatrix>`.
 *
 * Structure mirrors [FeMorphologyParseTest]: `VektorParser.parse(svg)` → `parseSingleConvolve`
 * helper → assert [FilterPrimitive.ConvolveMatrix] fields.
 */
class FeConvolveMatrixParseTest {
    // ---- Helpers --------------------------------------------------------

    /**
     * `order="2"` — a single value must set both orderX and orderY to 2.
     * A 2×2 kernel (4 values) is valid, so the primitive must not be in-error.
     */
    @Test
    fun `order with one value sets both axes`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 0 0 1"/>
                </filter></svg>""",
                )
            assertEquals(expected = 2, actual = c.orderX, message = "orderX must be 2 for order=\"2\"")
            assertEquals(expected = 2, actual = c.orderY, message = "orderY must be 2 for order=\"2\"")
            assertFalse(actual = c.inError, message = "a valid 2×2 kernel must not be in-error")
        }

    // =========================================================================
    // Valid-parse tests
    // =========================================================================

    // ---- order ---------------------------------------------------------------

    /**
     * `order="4 2"` — two values set orderX=4 and orderY=2 independently.
     * A 4×2 kernel (8 values) is valid.
     */
    @Test
    fun `order with two values sets axes independently`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="4 2" kernelMatrix="1 0 0 0  0 1 0 0"/>
                </filter></svg>""",
                )
            assertEquals(expected = 4, actual = c.orderX, message = "orderX must be 4 for order=\"4 2\"")
            assertEquals(expected = 2, actual = c.orderY, message = "orderY must be 2 for order=\"4 2\"")
            assertFalse(actual = c.inError, message = "a valid 4×2 kernel must not be in-error")
        }

    @Test
    fun `blanks around order and target are not an error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order=" 2 " kernelMatrix="1 0 0 1" targetX=" 0" targetY="0 "/>
                </filter></svg>""",
                )
            assertEquals(expected = 2, actual = c.orderX)
            assertEquals(expected = 0, actual = c.targetX)
            assertEquals(expected = 0, actual = c.targetY)
            assertFalse(actual = c.inError)
        }

    @Test
    fun `decimal order or target is an error`() =
        runTest {
            for (attributes in listOf(
                """order="2.0"""",
                """order="2" targetX="1.0"""",
                """order="2" targetY=" 1.0"""",
            )) {
                val c =
                    parseSingleConvolve(
                        svg = """<svg><filter id="f"><feConvolveMatrix $attributes kernelMatrix="1 0 0 1"/></filter></svg>""",
                    )
                assertTrue(actual = c.inError, message = attributes)
            }
        }

    /**
     * When `order` is absent the SVG spec §15.13 lacuna is `3`, so both
     * orderX and orderY default to 3. A 9-value kernelMatrix is required.
     *
     * @covers SVG11.15.13.01
     */
    @Test
    fun `unset order defaults to three by three`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(expected = 3, actual = c.orderX, message = "absent order must default orderX to 3")
            assertEquals(expected = 3, actual = c.orderY, message = "absent order must default orderY to 3")
            assertFalse(actual = c.inError, message = "a valid 3×3 default-order kernel must not be in-error")
        }

    /**
     * `kernelMatrix` values must be stored row-major in the kernel list, exactly
     * as authored. A 3×3 identity kernel (centre cell=1, rest 0) stores 9 floats.
     */
    @Test
    fun `kernelMatrix is parsed row-major into the kernel list`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(expected = 9, actual = c.kernel.size, message = "3×3 kernel must produce a 9-element list")
            assertCloseTo(expected = 0f, actual = c.kernel[0], message = "kernel[0] must be 0")
            assertCloseTo(expected = 1f, actual = c.kernel[4], message = "kernel[4] (centre) must be 1")
            assertCloseTo(expected = 0f, actual = c.kernel[8], message = "kernel[8] must be 0")
            assertFalse(actual = c.inError, message = "identity kernel must not be in-error")
        }

    // ---- kernelMatrix --------------------------------------------------------

    /**
     * When `divisor` is absent, SVG §15.13 says to use the sum of the kernel
     * coefficients. A kernel of `1 1 0 0` sums to 2, so divisor must be 2.
     */
    @Test
    fun `divisor defaults to the kernel sum when absent`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 1 0 0"/>
                </filter></svg>""",
                )
            assertCloseTo(expected = 2f, actual = c.divisor, message = "divisor must default to kernel sum (1+1+0+0=2)")
            assertFalse(
                actual = c.inError,
                message = "kernel summing to 2 without explicit divisor must not be in-error",
            )
        }

    // ---- divisor -------------------------------------------------------------

    /**
     * When `divisor` is absent AND the kernel sum is zero, §15.13 says divisor
     * defaults to 1 (to avoid division by zero).
     */
    @Test
    fun `divisor defaults to one when the kernel sum is zero`() =
        runTest {
            // 2×2 kernel: 1 -1 -1 1 — sum=0
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 -1  -1 1"/>
                </filter></svg>""",
                )
            assertCloseTo(
                expected = 1f,
                actual = c.divisor,
                message = "zero-sum kernel without divisor must use divisor=1",
            )
            assertFalse(actual = c.inError, message = "zero-sum kernel with implicit divisor=1 must not be in-error")
        }

    /**
     * `bias` defaults to 0. When an explicit negative value is authored it must
     * be stored as-is.
     *
     * @covers SVG11.15.13.04
     */
    @Test
    fun `bias defaults to zero and parses negative values`() =
        runTest {
            // Test default (absent bias) with identity kernel
            val defaultC =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1"/>
                </filter></svg>""",
                )
            assertCloseTo(expected = 0f, actual = defaultC.bias, message = "absent bias must default to 0")
            assertFalse(actual = defaultC.inError, message = "identity 1×1 kernel must not be in-error")

            // Test explicit negative bias
            val negC =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" bias="-0.5"/>
                </filter></svg>""",
                )
            assertCloseTo(expected = -0.5f, actual = negC.bias, message = "explicit negative bias must be preserved")
            assertFalse(actual = negC.inError, message = "kernel with explicit negative bias must not be in-error")
        }

    // ---- bias ----------------------------------------------------------------

    /**
     * When `targetX`/`targetY` are absent, SVG §15.13 says each defaults to
     * `floor(order/2)`. For a 3×3 kernel that is `floor(3/2)=1`.
     *
     * @covers SVG11.15.13.05
     */
    @Test
    fun `targetX and targetY default to floor of order over two`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(expected = 1, actual = c.targetX, message = "absent targetX must default to floor(3/2)=1")
            assertEquals(expected = 1, actual = c.targetY, message = "absent targetY must default to floor(3/2)=1")
            assertFalse(actual = c.inError, message = "default-target identity kernel must not be in-error")
        }

    // ---- targetX / targetY defaults -----------------------------------------

    /**
     * `edgeMode="duplicate"` → [ConvolveEdgeMode.Duplicate] (also the SVG default).
     */
    @Test
    fun `edgeMode duplicate maps to Duplicate`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="duplicate"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Duplicate>(value = c.edgeMode)
            assertFalse(actual = c.inError, message = "valid edgeMode=duplicate must not be in-error")
        }

    // ---- edgeMode keywords --------------------------------------------------

    /**
     * `edgeMode="wrap"` → [ConvolveEdgeMode.Wrap].
     */
    @Test
    fun `edgeMode wrap maps to Wrap`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="wrap"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Wrap>(value = c.edgeMode)
            assertFalse(actual = c.inError, message = "valid edgeMode=wrap must not be in-error")
        }

    /**
     * `edgeMode="none"` → [ConvolveEdgeMode.None].
     */
    @Test
    fun `edgeMode none maps to None`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="none"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.None>(value = c.edgeMode)
            assertFalse(actual = c.inError, message = "valid edgeMode=none must not be in-error")
        }

    /**
     * `preserveAlpha="true"` must be parsed to `true`; absent defaults to `false`.
     */
    @Test
    fun `preserveAlpha true is parsed`() =
        runTest {
            val trueC =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" preserveAlpha="true"/>
                </filter></svg>""",
                )
            assertTrue(actual = trueC.preserveAlpha, message = "preserveAlpha=\"true\" must parse to true")
            assertFalse(actual = trueC.inError, message = "valid kernel with preserveAlpha=true must not be in-error")

            val defaultC =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1"/>
                </filter></svg>""",
                )
            assertFalse(actual = defaultC.preserveAlpha, message = "absent preserveAlpha must default to false")
        }

    // ---- preserveAlpha -------------------------------------------------------

    /**
     * An explicit `divisor="0"` is forbidden by SVG §15.13 and must mark the
     * primitive in-error.
     *
     * @covers SVG11.15.13.03
     */
    @Test
    fun `explicit zero divisor marks the primitive in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" divisor="0"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "divisor=0 must mark the primitive in-error")
        }

    // =========================================================================
    // In-error tests
    // =========================================================================

    /**
     * `order="0"` is invalid per SVG §15.13 (order must be a positive integer).
     */
    @Test
    fun `order of zero is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="0" kernelMatrix=""/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "order=0 must mark the primitive in-error")
        }

    /**
     * A negative `order` is invalid per SVG §15.13.
     */
    @Test
    fun `negative order is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="-3" kernelMatrix="1 0 0 1 0 0 1 0 0"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "negative order must mark the primitive in-error")
        }

    /**
     * An `order` attribute with three (or more) whitespace-separated tokens is
     * malformed: SVG `<number-optional-number>` allows at most two values.
     * The primitive must be in-error.
     */
    @Test
    fun `order with three tokens is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3 3 3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "order with three tokens must mark the primitive in-error")
        }

    /**
     * A `kernelMatrix` with fewer values than `orderX × orderY` is in-error.
     *
     * @covers SVG11.15.13.02
     */
    @Test
    fun `kernel with too few values is in error`() =
        runTest {
            // order=3 requires 9 values; only 4 supplied
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="1 0 0 1"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "fewer kernel values than orderX×orderY must be in-error")
        }

    /**
     * A `kernelMatrix` with more values than `orderX × orderY` is in-error.
     */
    @Test
    fun `kernel with too many values is in error`() =
        runTest {
            // order=2 requires 4 values; 6 supplied
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 0 0 1 0 0"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "more kernel values than orderX×orderY must be in-error")
        }

    /**
     * An empty `kernelMatrix` string is treated as zero values, which is always
     * fewer than the required `orderX × orderY`; the primitive is in-error.
     */
    @Test
    fun `empty kernelMatrix is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix=""/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "empty kernelMatrix must be in-error")
        }

    /**
     * An absent `kernelMatrix` attribute means no kernel values are provided;
     * the primitive is always in-error (there is no valid implicit kernel).
     */
    @Test
    fun `absent kernelMatrix is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "absent kernelMatrix must be in-error")
        }

    /**
     * A `targetX` value of `>= orderX` is out of range (must be in `[0, orderX-1]`);
     * SVG §15.13 says this makes the primitive in-error.
     */
    @Test
    fun `target out of range is in error`() =
        runTest {
            // order=3, targetX=3 which equals orderX → out of range
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0" targetX="3"/>
                </filter></svg>""",
                )
            assertTrue(actual = c.inError, message = "targetX >= orderX must mark the primitive in-error")
        }

    /**
     * An unknown `edgeMode` keyword (not `duplicate`, `wrap`, or `none`) must
     * fall back to [ConvolveEdgeMode.Duplicate] per SVG §15.13. The primitive
     * is NOT in-error — the edgeMode just degrades gracefully.
     */
    @Test
    fun `unknown edgeMode falls back to duplicate`() =
        runTest {
            val c =
                parseSingleConvolve(
                    svg = """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="bogus"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Duplicate>(value = c.edgeMode)
            assertFalse(actual = c.inError, message = "unknown edgeMode must degrade to Duplicate without in-error")
        }

    private suspend fun parseSingleConvolve(svg: String): FilterPrimitive.ConvolveMatrix {
        val result = VektorParser.parse(xml = svg)
        val filter =
            assertIs<SvgFilter>(
                value =
                    result.doc.root.children
                        .single(),
            )
        return assertIs<FilterPrimitive.ConvolveMatrix>(value = filter.primitives.single())
    }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------
