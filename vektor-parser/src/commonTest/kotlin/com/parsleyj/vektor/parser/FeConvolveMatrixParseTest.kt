package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.parse
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Parser coverage for `<feConvolveMatrix>` (issue #204, FLT-7).
 *
 * The stub in `parseFeConvolveMatrix` ALWAYS returns
 * `ConvolveMatrix(orderX=3, orderY=3, kernel=[], divisor=1f, bias=0f,
 * targetX=1, targetY=1, edgeMode=Duplicate, preserveAlpha=false, inError=true)`
 * regardless of authored attributes.
 *
 * As a result:
 * - Every **valid-parse** test (those that assert field values AND `!inError`)
 *   FAILs against the stub because the stub always sets `inError=true`.
 * - **In-error** tests (those that only assert `inError==true`) PASS at scaffold
 *   and act as **forward locks** that the GREEN impl must preserve.
 *
 * Structure mirrors [FeMorphologyParseTest]: `parse(svg)` → `parseSingleConvolve`
 * helper → assert [FilterPrimitive.ConvolveMatrix] fields.
 */
class FeConvolveMatrixParseTest {
    // ---- Helpers --------------------------------------------------------

    private suspend fun parseSingleConvolve(svg: String): FilterPrimitive.ConvolveMatrix {
        val result = parse(svg)
        val filter =
            assertIs<SvgFilter>(
                result.doc.root.children
                    .single(),
            )
        return assertIs<FilterPrimitive.ConvolveMatrix>(filter.primitives.single())
    }

    // =========================================================================
    // Valid-parse tests — all RED (stub always sets inError=true)
    // =========================================================================

    // ---- order ---------------------------------------------------------------

    /**
     * `order="2"` — a single value must set both orderX and orderY to 2.
     * A 2×2 kernel (4 values) is valid, so the primitive must not be in-error.
     *
     * RED: stub returns inError=true regardless of attributes → assertFalse(inError) fails.
     */
    @Test
    fun `order with one value sets both axes`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 0 0 1"/>
                </filter></svg>""",
                )
            assertEquals(2, c.orderX, "orderX must be 2 for order=\"2\"")
            assertEquals(2, c.orderY, "orderY must be 2 for order=\"2\"")
            assertFalse(c.inError, "a valid 2×2 kernel must not be in-error")
        }

    /**
     * `order="4 2"` — two values set orderX=4 and orderY=2 independently.
     * A 4×2 kernel (8 values) is valid.
     *
     * RED: stub returns inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `order with two values sets axes independently`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="4 2" kernelMatrix="1 0 0 0  0 1 0 0"/>
                </filter></svg>""",
                )
            assertEquals(4, c.orderX, "orderX must be 4 for order=\"4 2\"")
            assertEquals(2, c.orderY, "orderY must be 2 for order=\"4 2\"")
            assertFalse(c.inError, "a valid 4×2 kernel must not be in-error")
        }

    /**
     * When `order` is absent the SVG spec §15.18 lacuna is `3`, so both
     * orderX and orderY default to 3. A 9-value kernelMatrix is required.
     *
     * RED: stub returns inError=true → assertFalse(inError) fails.
     * @covers SVG11.15.13.01
     */
    @Test
    fun `unset order defaults to three by three`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(3, c.orderX, "absent order must default orderX to 3")
            assertEquals(3, c.orderY, "absent order must default orderY to 3")
            assertFalse(c.inError, "a valid 3×3 default-order kernel must not be in-error")
        }

    // ---- kernelMatrix --------------------------------------------------------

    /**
     * `kernelMatrix` values must be stored row-major in the kernel list, exactly
     * as authored. A 3×3 identity kernel (centre cell=1, rest 0) stores 9 floats.
     *
     * RED: stub always returns an empty kernel list → list.size != 9 fails.
     */
    @Test
    fun `kernelMatrix is parsed row-major into the kernel list`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(9, c.kernel.size, "3×3 kernel must produce a 9-element list")
            assertFloatEq(0f, c.kernel[0], "kernel[0] must be 0")
            assertFloatEq(1f, c.kernel[4], "kernel[4] (centre) must be 1")
            assertFloatEq(0f, c.kernel[8], "kernel[8] must be 0")
            assertFalse(c.inError, "identity kernel must not be in-error")
        }

    // ---- divisor -------------------------------------------------------------

    /**
     * When `divisor` is absent, SVG §15.18 says to use the sum of the kernel
     * coefficients. A kernel of `1 1 0 0` sums to 2, so divisor must be 2.
     *
     * RED: stub always returns divisor=1f → assertFloatEq(2f, divisor) fails.
     */
    @Test
    fun `divisor defaults to the kernel sum when absent`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 1 0 0"/>
                </filter></svg>""",
                )
            assertFloatEq(2f, c.divisor, "divisor must default to kernel sum (1+1+0+0=2)")
            assertFalse(c.inError, "kernel summing to 2 without explicit divisor must not be in-error")
        }

    /**
     * When `divisor` is absent AND the kernel sum is zero, §15.18 says divisor
     * defaults to 1 (to avoid division by zero).
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails; also
     * divisor assertion on the zero-sum kernel path.
     */
    @Test
    fun `divisor defaults to one when the kernel sum is zero`() =
        runTest {
            // 2×2 kernel: 1 -1 -1 1 — sum=0
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 -1  -1 1"/>
                </filter></svg>""",
                )
            assertFloatEq(1f, c.divisor, "zero-sum kernel without divisor must use divisor=1")
            assertFalse(c.inError, "zero-sum kernel with implicit divisor=1 must not be in-error")
        }

    // ---- bias ----------------------------------------------------------------

    /**
     * `bias` defaults to 0. When an explicit negative value is authored it must
     * be stored as-is.
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     * @covers SVG11.15.13.04
     */
    @Test
    fun `bias defaults to zero and parses negative values`() =
        runTest {
            // Test default (absent bias) with identity kernel
            val defaultC =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1"/>
                </filter></svg>""",
                )
            assertFloatEq(0f, defaultC.bias, "absent bias must default to 0")
            assertFalse(defaultC.inError, "identity 1×1 kernel must not be in-error")

            // Test explicit negative bias
            val negC =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" bias="-0.5"/>
                </filter></svg>""",
                )
            assertFloatEq(-0.5f, negC.bias, "explicit negative bias must be preserved")
            assertFalse(negC.inError, "kernel with explicit negative bias must not be in-error")
        }

    // ---- targetX / targetY defaults -----------------------------------------

    /**
     * When `targetX`/`targetY` are absent, SVG §15.18 says each defaults to
     * `floor(order/2)`. For a 3×3 kernel that is `floor(3/2)=1`.
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     * (stub happens to return targetX=1,targetY=1 which is the correct default,
     * but since inError=true the overall assertFalse gate fails.)
     * @covers SVG11.15.13.05
     */
    @Test
    fun `targetX and targetY default to floor of order over two`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertEquals(1, c.targetX, "absent targetX must default to floor(3/2)=1")
            assertEquals(1, c.targetY, "absent targetY must default to floor(3/2)=1")
            assertFalse(c.inError, "default-target identity kernel must not be in-error")
        }

    // ---- edgeMode keywords --------------------------------------------------

    /**
     * `edgeMode="duplicate"` → [ConvolveEdgeMode.Duplicate] (also the SVG default).
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `edgeMode duplicate maps to Duplicate`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="duplicate"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Duplicate>(c.edgeMode)
            assertFalse(c.inError, "valid edgeMode=duplicate must not be in-error")
        }

    /**
     * `edgeMode="wrap"` → [ConvolveEdgeMode.Wrap].
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `edgeMode wrap maps to Wrap`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="wrap"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Wrap>(c.edgeMode)
            assertFalse(c.inError, "valid edgeMode=wrap must not be in-error")
        }

    /**
     * `edgeMode="none"` → [ConvolveEdgeMode.None].
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `edgeMode none maps to None`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="none"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.None>(c.edgeMode)
            assertFalse(c.inError, "valid edgeMode=none must not be in-error")
        }

    // ---- preserveAlpha -------------------------------------------------------

    /**
     * `preserveAlpha="true"` must be parsed to `true`; absent defaults to `false`.
     *
     * RED: stub always returns inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `preserveAlpha true is parsed`() =
        runTest {
            val trueC =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" preserveAlpha="true"/>
                </filter></svg>""",
                )
            assertTrue(trueC.preserveAlpha, "preserveAlpha=\"true\" must parse to true")
            assertFalse(trueC.inError, "valid kernel with preserveAlpha=true must not be in-error")

            val defaultC =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1"/>
                </filter></svg>""",
                )
            assertFalse(defaultC.preserveAlpha, "absent preserveAlpha must default to false")
        }

    // =========================================================================
    // In-error tests — FORWARD LOCKS (stub always sets inError=true, correct here)
    // =========================================================================

    /**
     * An explicit `divisor="0"` is forbidden by SVG §15.18 and must mark the
     * primitive in-error.
     *
     * FORWARD LOCK: stub returns inError=true, which is the correct behavior here.
     * @covers SVG11.15.13.03
     */
    @Test
    fun `explicit zero divisor marks the primitive in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" divisor="0"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "divisor=0 must mark the primitive in-error")
        }

    /**
     * `order="0"` is invalid per SVG §15.18 (order must be a positive integer).
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `order of zero is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="0" kernelMatrix=""/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "order=0 must mark the primitive in-error")
        }

    /**
     * A negative `order` is invalid per SVG §15.18.
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `negative order is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="-3" kernelMatrix="1 0 0 1 0 0 1 0 0"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "negative order must mark the primitive in-error")
        }

    /**
     * An `order` attribute with three (or more) whitespace-separated tokens is
     * malformed: SVG `<number-optional-number>` allows at most two values.
     * The primitive must be in-error.
     *
     * RED: current production code ignores the third token and treats the value as
     * `order="3 3"`, yielding a valid 3×3 kernel with the nine supplied values →
     * returns inError=false. The assertion `assertTrue(inError)` therefore FAILS
     * now and will PASS once GREEN rejects extra tokens.
     */
    @Test
    fun `order with three tokens is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3 3 3" kernelMatrix="0 0 0  0 1 0  0 0 0"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "order with three tokens must mark the primitive in-error")
        }

    /**
     * A `kernelMatrix` with fewer values than `orderX × orderY` is in-error.
     *
     * FORWARD LOCK: stub returns inError=true (stub kernel is empty, which is
     * also too few values — this will still be inError on GREEN).
     * @covers SVG11.15.13.02
     */
    @Test
    fun `kernel with too few values is in error`() =
        runTest {
            // order=3 requires 9 values; only 4 supplied
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="1 0 0 1"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "fewer kernel values than orderX×orderY must be in-error")
        }

    /**
     * A `kernelMatrix` with more values than `orderX × orderY` is in-error.
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `kernel with too many values is in error`() =
        runTest {
            // order=2 requires 4 values; 6 supplied
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="2" kernelMatrix="1 0 0 1 0 0"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "more kernel values than orderX×orderY must be in-error")
        }

    /**
     * An empty `kernelMatrix` string is treated as zero values, which is always
     * fewer than the required `orderX × orderY`; the primitive is in-error.
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `empty kernelMatrix is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix=""/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "empty kernelMatrix must be in-error")
        }

    /**
     * An absent `kernelMatrix` attribute means no kernel values are provided;
     * the primitive is always in-error (there is no valid implicit kernel).
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `absent kernelMatrix is in error`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "absent kernelMatrix must be in-error")
        }

    /**
     * A `targetX` value of `>= orderX` is out of range (must be in `[0, orderX-1]`);
     * SVG §15.18 says this makes the primitive in-error.
     *
     * FORWARD LOCK: stub returns inError=true.
     */
    @Test
    fun `target out of range is in error`() =
        runTest {
            // order=3, targetX=3 which equals orderX → out of range
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="3" kernelMatrix="0 0 0  0 1 0  0 0 0" targetX="3"/>
                </filter></svg>""",
                )
            assertTrue(c.inError, "targetX >= orderX must mark the primitive in-error")
        }

    /**
     * An unknown `edgeMode` keyword (not `duplicate`, `wrap`, or `none`) must
     * fall back to [ConvolveEdgeMode.Duplicate] per SVG §15.18. The primitive
     * is NOT in-error — the edgeMode just degrades gracefully.
     *
     * This test asserts Duplicate + !inError (a valid kernel is supplied), so it
     * is a RED test: the stub returns inError=true → assertFalse(inError) fails.
     *
     * RED: stub inError=true → assertFalse(inError) fails.
     */
    @Test
    fun `unknown edgeMode falls back to duplicate`() =
        runTest {
            val c =
                parseSingleConvolve(
                    """<svg><filter id="f">
                    <feConvolveMatrix order="1" kernelMatrix="1" edgeMode="bogus"/>
                </filter></svg>""",
                )
            assertIs<ConvolveEdgeMode.Duplicate>(c.edgeMode)
            assertFalse(c.inError, "unknown edgeMode must degrade to Duplicate without in-error")
        }
}

// ---------------------------------------------------------------------------
// File-level private helpers (no local functions)
// ---------------------------------------------------------------------------

private fun assertFloatEq(
    expected: Float,
    actual: Float,
    message: String? = null,
    eps: Float = 0.0001f,
) {
    val diff = abs(expected - actual)
    assertTrue(
        diff <= eps,
        (message?.let { "$it: " } ?: "") +
            "expected $actual ≈ $expected (tolerance $eps, diff=$diff)",
    )
}
