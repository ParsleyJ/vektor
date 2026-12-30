package com.parsleyj.vektor.parser

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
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
            Affine(1f, 2f, 3f, 4f, 5f, 6f),
            parseSvgTransform("matrix(1,2,3,4,5,6)"),
        )
    }

    /** @covers SVG11.7.6.04 */
    @Test
    fun `translate with one arg defaults ty to zero`() {
        assertEquals(Affine.translate(10f, 0f), parseSvgTransform("translate(10)"))
    }

    // ---- single functions -------------------------------------------------

    @Test
    fun `translate with two args`() {
        assertEquals(Affine.translate(10f, 20f), parseSvgTransform("translate(10 20)"))
    }

    /** @covers SVG11.7.6.05 */
    @Test
    fun `scale with one arg is uniform`() {
        assertEquals(Affine.scale(2f, 2f), parseSvgTransform("scale(2)"))
    }

    @Test
    fun `scale with two args`() {
        assertEquals(Affine.scale(2f, 3f), parseSvgTransform("scale(2, 3)"))
    }

    /** @covers SVG11.7.6.06 */
    @Test
    fun `rotate takes degrees about the origin`() {
        assertAffineEquals(Affine.rotate(radians(90f)), parseSvgTransform("rotate(90)"))
    }

    /** @covers SVG11.7.6.07 */
    @Test
    fun `rotate with pivot expands to translate rotate untranslate`() {
        assertAffineEquals(
            Affine.rotate(radians(45f), 10f, 10f),
            parseSvgTransform("rotate(45, 10, 10)"),
        )
    }

    /** @covers SVG11.7.6.08 */
    @Test
    fun `skewX takes degrees`() {
        assertAffineEquals(Affine.skewX(radians(45f)), parseSvgTransform("skewX(45)"))
    }

    /** @covers SVG11.7.6.09 */
    @Test
    fun `skewY takes degrees`() {
        assertAffineEquals(Affine.skewY(radians(30f)), parseSvgTransform("skewY(30)"))
    }

    /** @covers SVG11.7.6.01 */
    @Test
    fun `chained transforms compose with the leftmost outermost`() {
        assertAffineEquals(
            Affine.translate(10f, 0f) * Affine.rotate(radians(90f)),
            parseSvgTransform("translate(10) rotate(90)"),
        )
    }

    @Test
    fun `chain applies right-to-left to points`() {
        // scale first, then translate: (1, 1) -> (2, 2) -> (12, 2).
        val affine = parseSvgTransform("translate(10, 0) scale(2)").let(::assertNotNull)
        val p = affine.apply(Point(1f, 1f))
        assertTrue(abs(p.x - 12f) <= eps && abs(p.y - 2f) <= eps, "expected (12, 2), got $p")
    }

    // ---- composition ------------------------------------------------------

    /** @covers SVG11.7.5.01 */
    @Test
    fun `three-deep chain composes in order`() {
        assertAffineEquals(
            Affine.translate(5f, 6f) * Affine.scale(2f, 2f) * Affine.skewX(radians(45f)),
            parseSvgTransform("translate(5 6) scale(2) skewX(45)"),
        )
    }

    @Test
    fun `commas and whitespace are interchangeable between args`() {
        val expected = Affine.translate(10f, 20f)
        assertEquals(expected, parseSvgTransform("translate(10,20)"))
        assertEquals(expected, parseSvgTransform("translate(10 , 20)"))
        assertEquals(expected, parseSvgTransform("translate( 10  20 )"))
    }

    /** @covers SVG11.7.6.02 */
    @Test
    fun `functions may be separated by comma-wsp`() {
        val expected = Affine.translate(10f, 0f) * Affine.scale(2f, 2f)
        assertEquals(expected, parseSvgTransform("translate(10) , scale(2)"))
        assertEquals(expected, parseSvgTransform("translate(10),scale(2)"))
        assertEquals(expected, parseSvgTransform("  translate(10)   scale(2)  "))
    }

    // ---- separator tolerance ----------------------------------------------

    @Test
    fun `whitespace between function name and paren is tolerated`() {
        assertEquals(Affine.translate(10f, 0f), parseSvgTransform("translate (10)"))
    }

    @Test
    fun `scientific notation signs and bare fractions parse`() {
        assertEquals(Affine.translate(10f, -0.25f), parseSvgTransform("translate(1e1, -2.5e-1)"))
        assertEquals(Affine.scale(0.5f, 0.5f), parseSvgTransform("scale(.5)"))
        assertEquals(Affine.translate(3f, 0f), parseSvgTransform("translate(+3)"))
    }

    @Test
    fun `unknown function invalidates the whole attribute`() {
        assertNull(parseSvgTransform("translate(10) rote(45)"))
    }

    // ---- number forms -----------------------------------------------------

    @Test
    fun `valid prefix is not kept on a later error`() {
        assertNull(parseSvgTransform("scale(2) garbage"))
    }

    // ---- whole-attribute error policy ---------------------------------------

    @Test
    fun `wrong arg counts invalidate`() {
        assertNull(parseSvgTransform("matrix(1,2,3,4,5)"))
        assertNull(parseSvgTransform("matrix(1,2,3,4,5,6,7)"))
        assertNull(parseSvgTransform("translate()"))
        assertNull(parseSvgTransform("translate(1, 2, 3)"))
        assertNull(parseSvgTransform("scale(1, 2, 3)"))
        assertNull(parseSvgTransform("rotate(45, 10)"))
        assertNull(parseSvgTransform("skewX(1, 2)"))
    }

    @Test
    fun `malformed syntax invalidates`() {
        assertNull(parseSvgTransform("translate(10"))
        assertNull(parseSvgTransform("translate 10)"))
        assertNull(parseSvgTransform("translate(10) 5"))
        assertNull(parseSvgTransform("translate(oops)"))
        assertNull(parseSvgTransform("translate(10,,20)"))
        assertNull(parseSvgTransform("translate(10),scale(2),"))
        assertNull(parseSvgTransform("translate(10),,scale(2)"))
    }

    @Test
    fun `empty or blank input invalidates`() {
        assertNull(parseSvgTransform(""))
        assertNull(parseSvgTransform("   "))
    }

    @Test
    fun `function names are case-sensitive`() {
        assertNull(parseSvgTransform("Translate(10)"))
        assertNull(parseSvgTransform("skewx(45)"))
    }

    @Test
    fun `leading whitespace before the first function is skipped`() {
        // skipWsp at scan start, isolated from the trailing/inter-function cases.
        assertEquals(Affine.translate(10f, 0f), parseSvgTransform("   \t\n translate(10)"))
    }

    @Test
    fun `trailing whitespace after the last function stays valid`() {
        // skipWsp -> atEnd after the final call must accept, not treat the wsp
        // as a missing trailing call.
        assertEquals(Affine.translate(10f, 0f), parseSvgTransform("translate(10)   \t\n "))
    }

    // ---- packed arguments ---------------------------------------------------

    @Test
    fun `packed signs start arguments except inside exponents`() {
        assertEquals(Affine.translate(10f, -20f), parseSvgTransform("translate(10-20)"))
        assertEquals(Affine.translate(0.1f, 20f), parseSvgTransform("translate(1e-1+2E+1)"))
        assertAffineEquals(Affine.rotate(radians(45f), -10f, -10f), parseSvgTransform("rotate(45-10-10)"))
    }

    @Test
    fun `packed decimals split at the second dot`() {
        assertEquals(Affine.translate(1.5f, 0.5f), parseSvgTransform("translate(1.5.5)"))
        assertEquals(Affine.translate(0.5f, 0.5f), parseSvgTransform("matrix(1 0 0 1 .5.5)"))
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
            val expected = parseSvgTransform(form.value).let(::assertNotNull)
            assertEquals(expected, parseSvgTransform(form.key), form.key)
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
            val expected = parseSvgTransform(form.value).let(::assertNotNull)
            assertAffineEquals(expected, parseSvgTransform(form.key))
        }
    }

    @Test
    fun `an angle too large to hold in degrees invalidates`() {
        assertNotNull(parseSvgTransform("rotate(1e35turn)"))
        assertNull(parseSvgTransform("rotate(1e38turn)"))
        assertNull(parseSvgTransform("rotate(-1e38turn, 10, 20)"))
        assertNull(parseSvgTransform("skewX(1e38rad)"))
    }

    private fun assertAffineEquals(
        expected: Affine,
        actual: Affine?,
    ) {
        val got = assertNotNull(actual, "expected $expected, got null")
        assertTrue(
            abs(expected.a - got.a) <= eps &&
                abs(expected.b - got.b) <= eps &&
                abs(expected.c - got.c) <= eps &&
                abs(expected.d - got.d) <= eps &&
                abs(expected.e - got.e) <= eps &&
                abs(expected.f - got.f) <= eps,
            "expected $expected, got $got",
        )
    }

    private fun radians(degrees: Float): Float = degrees / 180f * PI.toFloat()
}
