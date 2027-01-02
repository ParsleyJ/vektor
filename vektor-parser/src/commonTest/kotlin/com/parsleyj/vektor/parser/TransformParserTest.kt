package com.parsleyj.vektor.parser

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Grammar coverage for [parseSvgTransform] — the SVG `transform=`
 * mini-language. Error policy under test: ANY error invalidates the
 * WHOLE attribute (`null` return), per CSS/SVG2 semantics — no
 * valid-prefix recovery (unlike the `points` list).
 */
class TransformParserTest {
    private val eps = 1e-5f

    /** @covers SVG11.7.6.03 */
    @Test
    fun `matrix maps positional args onto a b c d e f`() {
        assertEquals(
            expected = Affine(a = 1f, b = 2f, c = 3f, d = 4f, e = 5f, f = 6f),
            actual = parseSvgTransform(raw = "matrix(1,2,3,4,5,6)"),
        )
    }

    /** @covers SVG11.7.6.04 */
    @Test
    fun `translate with one arg defaults ty to zero`() {
        assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = parseSvgTransform(raw = "translate(10)"))
    }

    // ---- single functions -------------------------------------------------

    @Test
    fun `translate with two args`() {
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 20f),
            actual = parseSvgTransform(raw = "translate(10 20)"),
        )
    }

    /** @covers SVG11.7.6.05 */
    @Test
    fun `scale with one arg is uniform`() {
        assertEquals(expected = Affine.scale(sx = 2f, sy = 2f), actual = parseSvgTransform(raw = "scale(2)"))
    }

    @Test
    fun `scale with two args`() {
        assertEquals(expected = Affine.scale(sx = 2f, sy = 3f), actual = parseSvgTransform(raw = "scale(2, 3)"))
    }

    /** @covers SVG11.7.6.06 */
    @Test
    fun `rotate takes degrees about the origin`() {
        assertAffineEquals(
            expected = Affine.rotate(radians = radians(degrees = 90f)),
            actual = parseSvgTransform(raw = "rotate(90)"),
        )
    }

    /** @covers SVG11.7.6.07 */
    @Test
    fun `rotate with pivot expands to translate rotate untranslate`() {
        assertAffineEquals(
            expected = Affine.rotate(radians = radians(degrees = 45f), cx = 10f, cy = 10f),
            actual = parseSvgTransform(raw = "rotate(45, 10, 10)"),
        )
    }

    /** @covers SVG11.7.6.08 */
    @Test
    fun `skewX takes degrees`() {
        assertAffineEquals(
            expected = Affine.skewX(radians = radians(degrees = 45f)),
            actual = parseSvgTransform(raw = "skewX(45)"),
        )
    }

    /** @covers SVG11.7.6.09 */
    @Test
    fun `skewY takes degrees`() {
        assertAffineEquals(
            expected = Affine.skewY(radians = radians(degrees = 30f)),
            actual = parseSvgTransform(raw = "skewY(30)"),
        )
    }

    /** @covers SVG11.7.6.01 */
    @Test
    fun `chained transforms compose with the leftmost outermost`() {
        assertAffineEquals(
            expected = Affine.translate(tx = 10f, ty = 0f) * Affine.rotate(radians = radians(degrees = 90f)),
            actual = parseSvgTransform(raw = "translate(10) rotate(90)"),
        )
    }

    @Test
    fun `chain applies right-to-left to points`() {
        // scale first, then translate: (1, 1) -> (2, 2) -> (12, 2).
        val affine = parseSvgTransform(raw = "translate(10, 0) scale(2)").let(block = ::assertNotNull)
        val p = affine.apply(p = Point(x = 1f, y = 1f))
        assertTrue(actual = abs(x = p.x - 12f) <= eps && abs(x = p.y - 2f) <= eps, message = "expected (12, 2), got $p")
    }

    // ---- composition ------------------------------------------------------

    /** @covers SVG11.7.5.01 */
    @Test
    fun `three-deep chain composes in order`() {
        assertAffineEquals(
            expected =
                Affine.translate(tx = 5f, ty = 6f) * Affine.scale(sx = 2f, sy = 2f) *
                    Affine.skewX(radians = radians(degrees = 45f)),
            actual = parseSvgTransform(raw = "translate(5 6) scale(2) skewX(45)"),
        )
    }

    @Test
    fun `commas and whitespace are interchangeable between args`() {
        val expected = Affine.translate(tx = 10f, ty = 20f)
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "translate(10,20)"))
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "translate(10 , 20)"))
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "translate( 10  20 )"))
    }

    /** @covers SVG11.7.6.02 */
    @Test
    fun `functions may be separated by comma-wsp`() {
        val expected = Affine.translate(tx = 10f, ty = 0f) * Affine.scale(sx = 2f, sy = 2f)
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "translate(10) , scale(2)"))
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "translate(10),scale(2)"))
        assertEquals(expected = expected, actual = parseSvgTransform(raw = "  translate(10)   scale(2)  "))
    }

    // ---- separator tolerance ----------------------------------------------

    @Test
    fun `whitespace between function name and paren is tolerated`() {
        assertEquals(expected = Affine.translate(tx = 10f, ty = 0f), actual = parseSvgTransform(raw = "translate (10)"))
    }

    @Test
    fun `scientific notation signs and bare fractions parse`() {
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = -0.25f),
            actual = parseSvgTransform(raw = "translate(1e1, -2.5e-1)"),
        )
        assertEquals(expected = Affine.scale(sx = 0.5f, sy = 0.5f), actual = parseSvgTransform(raw = "scale(.5)"))
        assertEquals(expected = Affine.translate(tx = 3f, ty = 0f), actual = parseSvgTransform(raw = "translate(+3)"))
    }

    @Test
    fun `unknown function invalidates the whole attribute`() {
        assertNull(actual = parseSvgTransform(raw = "translate(10) rote(45)"))
    }

    // ---- number forms -----------------------------------------------------

    @Test
    fun `valid prefix is not kept on a later error`() {
        assertNull(actual = parseSvgTransform(raw = "scale(2) garbage"))
    }

    // ---- whole-attribute error policy ---------------------------------------

    @Test
    fun `wrong arg counts invalidate`() {
        assertNull(actual = parseSvgTransform(raw = "matrix(1,2,3,4,5)"))
        assertNull(actual = parseSvgTransform(raw = "matrix(1,2,3,4,5,6,7)"))
        assertNull(actual = parseSvgTransform(raw = "translate()"))
        assertNull(actual = parseSvgTransform(raw = "translate(1, 2, 3)"))
        assertNull(actual = parseSvgTransform(raw = "scale(1, 2, 3)"))
        assertNull(actual = parseSvgTransform(raw = "rotate(45, 10)"))
        assertNull(actual = parseSvgTransform(raw = "skewX(1, 2)"))
    }

    @Test
    fun `malformed syntax invalidates`() {
        assertNull(actual = parseSvgTransform(raw = "translate(10"))
        assertNull(actual = parseSvgTransform(raw = "translate 10)"))
        assertNull(actual = parseSvgTransform(raw = "translate(10) 5"))
        assertNull(actual = parseSvgTransform(raw = "translate(oops)"))
        assertNull(actual = parseSvgTransform(raw = "translate(10,,20)"))
        assertNull(actual = parseSvgTransform(raw = "translate(10),scale(2),"))
        assertNull(actual = parseSvgTransform(raw = "translate(10),,scale(2)"))
    }

    @Test
    fun `empty or blank input invalidates`() {
        assertNull(actual = parseSvgTransform(raw = ""))
        assertNull(actual = parseSvgTransform(raw = "   "))
    }

    @Test
    fun `function names are case-sensitive`() {
        assertNull(actual = parseSvgTransform(raw = "Translate(10)"))
        assertNull(actual = parseSvgTransform(raw = "skewx(45)"))
    }

    @Test
    fun `leading whitespace before the first function is skipped`() {
        // skipWsp at scan start, isolated from the trailing/inter-function cases.
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 0f),
            actual = parseSvgTransform(raw = "   \t\n translate(10)"),
        )
    }

    @Test
    fun `trailing whitespace after the last function stays valid`() {
        // skipWsp -> atEnd after the final call must accept, not treat the wsp
        // as a missing trailing call.
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 0f),
            actual = parseSvgTransform(raw = "translate(10)   \t\n "),
        )
    }

    // ---- packed arguments ---------------------------------------------------

    @Test
    fun `packed signs start arguments except inside exponents`() {
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = -20f),
            actual = parseSvgTransform(raw = "translate(10-20)"),
        )
        assertEquals(
            expected = Affine.translate(tx = 0.1f, ty = 20f),
            actual = parseSvgTransform(raw = "translate(1e-1+2E+1)"),
        )
        assertAffineEquals(
            expected = Affine.rotate(radians = radians(degrees = 45f), cx = -10f, cy = -10f),
            actual = parseSvgTransform(raw = "rotate(45-10-10)"),
        )
    }

    @Test
    fun `packed decimals split at the second dot`() {
        assertEquals(
            expected = Affine.translate(tx = 1.5f, ty = 0.5f),
            actual = parseSvgTransform(raw = "translate(1.5.5)"),
        )
        assertEquals(
            expected = Affine.translate(tx = 0.5f, ty = 0.5f),
            actual = parseSvgTransform(raw = "matrix(1 0 0 1 .5.5)"),
        )
    }

    // ---- units --------------------------------------------------------------

    @Test
    fun `px and deg give exactly the transform without units`() {
        val accepted =
            mapOf(
                "translate(10px)" to "translate(10)",
                "translate(10px,20)" to "translate(10,20)",
                "translate(10 20px)" to "translate(10 20)",
                "translate(-10.5px , +20PX )" to "translate(-10.5 , +20)",
                "translate(1e3px 1E-1Px)" to "translate(1e3 1E-1)",
                "rotate(45deg)" to "rotate(45)",
                "rotate(-33.3DEG)" to "rotate(-33.3)",
                "rotate(1e1deg)" to "rotate(1e1)",
                "rotate(45deg 10px 20px)" to "rotate(45 10 20)",
                "rotate(45, 10px, 20)" to "rotate(45, 10, 20)",
                "rotate(45deg,10-20px)" to "rotate(45,10-20)",
                "skewX(30deg)" to "skewX(30)",
                "skewY( -30Deg )" to "skewY( -30 )",
                "translate(40px,10px) rotate(10deg)" to "translate(40,10) rotate(10)",
            )
        for (form in accepted) {
            val expected = parseSvgTransform(raw = form.value).let(block = ::assertNotNull)
            assertEquals(expected = expected, actual = parseSvgTransform(raw = form.key), message = form.key)
        }
    }

    @Test
    fun `rad turn and grad convert to degrees`() {
        val accepted =
            mapOf(
                "rotate(3.1415927rad)" to "rotate(180)",
                "rotate(-1.5707964RAD 10px 20)" to "rotate(-90 10 20)",
                "skewX(0.7853982rad)" to "skewX(45)",
                "skewY(0.7853982rad)" to "skewY(45)",
                "rotate(-.25turn, 10, 20px)" to "rotate(-90, 10, 20)",
                "rotate(25e-2Turn)" to "rotate(90)",
                "skewX(0.125turn)" to "skewX(45)",
                "skewY(0.125turn)" to "skewY(45)",
                "rotate(100grad)" to "rotate(90)",
                "rotate(-1e2GRAD)" to "rotate(-90)",
                "skewX(50grad)" to "skewX(45)",
                "skewY(50grad)" to "skewY(45)",
                "translate(10px,20) rotate(0.5turn)" to "translate(10,20) rotate(180)",
            )
        for (form in accepted) {
            val expected = parseSvgTransform(raw = form.value).let(block = ::assertNotNull)
            assertAffineEquals(expected = expected, actual = parseSvgTransform(raw = form.key))
        }
    }

    @Test
    fun `an angle too large to hold in degrees invalidates`() {
        assertNotNull(actual = parseSvgTransform(raw = "rotate(1e35turn)"))
        assertNull(actual = parseSvgTransform(raw = "rotate(1e38turn)"))
        assertNull(actual = parseSvgTransform(raw = "rotate(-1e38turn, 10, 20)"))
        assertNull(actual = parseSvgTransform(raw = "skewX(1e38rad)"))
    }

    private fun assertAffineEquals(
        expected: Affine,
        actual: Affine?,
    ) {
        val got = assertNotNull(actual = actual, message = "expected $expected, got null")
        assertTrue(
            actual =
                abs(x = expected.a - got.a) <= eps &&
                    abs(x = expected.b - got.b) <= eps &&
                    abs(x = expected.c - got.c) <= eps &&
                    abs(x = expected.d - got.d) <= eps &&
                    abs(x = expected.e - got.e) <= eps &&
                    abs(x = expected.f - got.f) <= eps,
            message = "expected $expected, got $got",
        )
    }

    private fun radians(degrees: Float): Float = degrees / 180f * PI.toFloat()
}
