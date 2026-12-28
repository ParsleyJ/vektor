package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.ShapeRadius
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Parser coverage for CSS `<basic-shape>` values on the `clip-path` property.
 * These tests pin the parse results of
 * [parseSvgBasicShapeClip].
 *
 * All tests drive through the full `VektorParser.parse(svg)` entry-point so they exercise
 * the same `StyleAttributeReader.clipPathProp` + `parseSvgBasicShapeClip`
 * call-chain that production code uses. A `url(#id)` regression guard is
 * included to confirm the existing path stays green.
 */
class BasicShapeClipParseTest {
    @Test
    fun `inset accepts four corner radii on each axis`() =
        runTest {
            val value =
                clipPathOf(
                    """<rect width="100" height="100" clip-path="inset(0 round 1px 2px 3px 4px / 5px 6px 7px 8px)"/>""",
                )
            val radii = assertIs<BasicShape.Inset>(assertIs<ClipPathValue.Shape>(value).shape).radii
            assertEquals(
                listOf(1f, 2f, 3f, 4f),
                listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft).map { it.horizontal.value },
            )
            assertEquals(
                listOf(5f, 6f, 7f, 8f),
                listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft).map { it.vertical.value },
            )
        }

    @Test
    fun `inset expands each radius shorthand and rejects malformed radii`() =
        runTest {
            val cases =
                mapOf(
                    "10%" to listOf(10f, 10f, 10f, 10f),
                    "10% 20%" to listOf(10f, 20f, 10f, 20f),
                    "10% 20% 30%" to listOf(10f, 20f, 30f, 20f),
                    "10% 20% 30% 40%" to listOf(10f, 20f, 30f, 40f),
                )
            for (horizontal in cases) {
                for (vertical in cases) {
                    val shape =
                        assertIs<ClipPathValue.Shape>(
                            clipPathOf("""<rect clip-path="inset(0 round ${horizontal.key} / ${vertical.key})"/>"""),
                        )
                    val radii = assertIs<BasicShape.Inset>(shape.shape).radii
                    val corners = listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft)
                    assertEquals(horizontal.value, corners.map { it.horizontal.value })
                    assertEquals(vertical.value, corners.map { it.vertical.value })
                    assertTrue(corners.all { it.horizontal.unit == LengthUnit.PERCENT && it.vertical.unit == LengthUnit.PERCENT })
                }
                val shape = assertIs<ClipPathValue.Shape>(clipPathOf("""<rect clip-path="inset(0 round ${horizontal.key})"/>"""))
                val radii = assertIs<BasicShape.Inset>(shape.shape).radii
                assertEquals(
                    horizontal.value,
                    listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft).map { it.vertical.value },
                )
            }
            for (radii in listOf("", "1px 2px 3px 4px 5px", "1px / 1px 2px 3px 4px 5px", "1px / 2px / 3px", "1px -2px", "1px / -2px")) {
                assertNull(clipPathOf("""<rect clip-path="inset(0 round $radii)"/>"""), radii)
            }
        }

    @Test
    fun `url reference still parses to ClipPathValue Ref`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="url(#myClip)"/>""")
            assertEquals(ClipPathValue.Ref("myClip"), value, "url(#id) path must not be broken by basic-shape routing")
        }

    // ---- regression guard: url(#id) must still parse -------------------------

    @Test
    fun `circle with no args parses to closest-side radius at center with border-box default`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle()"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val circle = assertIs<BasicShape.Circle>(shape.shape)
            assertEquals(ShapeRadius.ClosestSide, circle.radius, "omitted radius defaults to closest-side")
            assertEquals(Length(50f, LengthUnit.PERCENT), circle.cx, "omitted cx defaults to 50%")
            assertEquals(Length(50f, LengthUnit.PERCENT), circle.cy, "omitted cy defaults to 50%")
            assertEquals(GeometryBox.BorderBox, shape.referenceBox, "omitted geometry-box defaults to border-box")
        }

    // ---- circle() -----------------------------------------------------------

    @Test
    fun `circle with view-box keyword parses to ViewBox reference box`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle() view-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            assertEquals(GeometryBox.ViewBox, shape.referenceBox)
            assertIs<BasicShape.Circle>(shape.shape)
        }

    @Test
    fun `circle with stroke-box keyword parses to StrokeBox reference box`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle() stroke-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            assertEquals(GeometryBox.StrokeBox, shape.referenceBox)
            assertIs<BasicShape.Circle>(shape.shape)
        }

    @Test
    fun `circle with explicit radius and at position parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle(40% at 60% 80%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val circle = assertIs<BasicShape.Circle>(shape.shape)
            val radius = assertIs<ShapeRadius.Fixed>(circle.radius, "explicit radius must be Fixed")
            assertEquals(Length(40f, LengthUnit.PERCENT), radius.length)
            assertEquals(Length(60f, LengthUnit.PERCENT), circle.cx)
            assertEquals(Length(80f, LengthUnit.PERCENT), circle.cy)
        }

    @Test
    fun `circle with closest-side keyword radius and pixel position parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle(closest-side at 30px 20px)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val circle = assertIs<BasicShape.Circle>(shape.shape)
            assertEquals(ShapeRadius.ClosestSide, circle.radius)
            assertEquals(Length(30f, LengthUnit.PX), circle.cx)
            assertEquals(Length(20f, LengthUnit.PX), circle.cy)
        }

    @Test
    fun `ellipse with rx ry and at position parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="ellipse(30% 20% at 50% 50%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val ellipse = assertIs<BasicShape.Ellipse>(shape.shape)
            val rx = assertIs<ShapeRadius.Fixed>(ellipse.rx)
            val ry = assertIs<ShapeRadius.Fixed>(ellipse.ry)
            assertEquals(Length(30f, LengthUnit.PERCENT), rx.length)
            assertEquals(Length(20f, LengthUnit.PERCENT), ry.length)
            assertEquals(Length(50f, LengthUnit.PERCENT), ellipse.cx)
            assertEquals(Length(50f, LengthUnit.PERCENT), ellipse.cy)
        }

    // ---- ellipse() ----------------------------------------------------------

    @Test
    fun `ellipse with farthest-side rx and closest-side ry parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="ellipse(farthest-side closest-side at 0% 0%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val ellipse = assertIs<BasicShape.Ellipse>(shape.shape)
            assertEquals(ShapeRadius.FarthestSide, ellipse.rx)
            assertEquals(ShapeRadius.ClosestSide, ellipse.ry)
        }

    @Test
    fun `inset with single value and no round parses to uniform edges zero radii`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="inset(10%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val inset = assertIs<BasicShape.Inset>(shape.shape)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.top)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.right)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.bottom)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.left)
            // no round — corner radii default to zero
            assertEquals(Length(0f, LengthUnit.USER), inset.radii.topLeft.horizontal)
            assertEquals(Length(0f, LengthUnit.USER), inset.radii.topLeft.vertical)
        }

    // ---- inset() ------------------------------------------------------------

    @Test
    fun `inset with two values applies top-bottom and left-right`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="inset(10% 20%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val inset = assertIs<BasicShape.Inset>(shape.shape)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.top)
            assertEquals(Length(20f, LengthUnit.PERCENT), inset.right)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.bottom)
            assertEquals(Length(20f, LengthUnit.PERCENT), inset.left)
        }

    @Test
    fun `inset with four edges and round radius parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="inset(10% 20% 30% 40% round 5px)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val inset = assertIs<BasicShape.Inset>(shape.shape)
            assertEquals(Length(10f, LengthUnit.PERCENT), inset.top)
            assertEquals(Length(20f, LengthUnit.PERCENT), inset.right)
            assertEquals(Length(30f, LengthUnit.PERCENT), inset.bottom)
            assertEquals(Length(40f, LengthUnit.PERCENT), inset.left)
            assertEquals(Length(5f, LengthUnit.PX), inset.radii.topLeft.horizontal)
            assertEquals(Length(5f, LengthUnit.PX), inset.radii.topLeft.vertical)
        }

    @Test
    fun `a circle with only a radius stands at the centre`() =
        runTest {
            val center = Length(50f, LengthUnit.PERCENT)
            val shapes =
                listOf("circle(40%)", "circle(farthest-side)", "circle(40% 40%)").map {
                    clipPathOf("""<rect width="1" height="1" clip-path="$it"/>""")
                }
            val circles =
                listOf(
                    BasicShape.Circle(ShapeRadius.Fixed(Length(40f, LengthUnit.PERCENT)), center, center),
                    BasicShape.Circle(ShapeRadius.FarthestSide, center, center),
                )
            assertEquals(circles.map { ClipPathValue.Shape(it, GeometryBox.BorderBox) } + null, shapes)
        }

    @Test
    fun `the place of a circle and an ellipse can have keywords`() =
        runTest {
            val places =
                mapOf(
                    "center" to "50% 50%",
                    "top" to "50% 0%",
                    "left" to "0% 50%",
                    "10px" to "10px 50%",
                    "Right Bottom" to "100% 100%",
                    "bottom right" to "100% 100%",
                    "center left" to "0% 50%",
                    "top center" to "50% 0%",
                    "right 3px" to "100% 3px",
                    "3px top" to "3px 0%",
                )
            for (entry in places) {
                for (shape in listOf("circle(40% at", "circle(at", "ellipse(40% 30% at", "ellipse(at")) {
                    val expected = clipPathOf("""<rect clip-path="$shape ${entry.value})"/>""")
                    assertNotNull(expected)
                    assertEquals(expected, clipPathOf("""<rect clip-path="$shape ${entry.key})"/>"""), "$shape ${entry.key})")
                }
            }
            for (place in listOf("", "top 3px", "3px left", "left right", "top bottom", "middle", "1px 2px 3px")) {
                assertNull(clipPathOf("""<rect clip-path="circle(at $place)"/>"""), place)
            }
        }

    @Test
    fun `a slash separates the horizontal from the vertical corner radius`() =
        runTest {
            for (radii in listOf("5px / 3px", "5px/3px")) {
                val shape = assertIs<ClipPathValue.Shape>(clipPathOf("""<rect clip-path="inset(1px round $radii)"/>"""))
                val inset = assertIs<BasicShape.Inset>(shape.shape)
                assertEquals(Length(5f, LengthUnit.PX), inset.radii.topLeft.horizontal)
                assertEquals(Length(3f, LengthUnit.PX), inset.radii.topLeft.vertical)
            }
            for (radii in listOf("5px /", "/ 3px", "5px / 3px / 2px")) {
                assertNull(clipPathOf("""<rect clip-path="inset(1px round $radii)"/>"""), radii)
            }
        }

    @Test
    fun `polygon with evenodd rule and point pairs parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="polygon(evenodd 0% 0%, 100% 0%, 50% 100%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val poly = assertIs<BasicShape.Polygon>(shape.shape)
            assertEquals(FillRule.EvenOdd, poly.rule)
            assertEquals(3, poly.points.size)
            assertEquals(Length(0f, LengthUnit.PERCENT) to Length(0f, LengthUnit.PERCENT), poly.points[0])
            assertEquals(Length(100f, LengthUnit.PERCENT) to Length(0f, LengthUnit.PERCENT), poly.points[1])
            assertEquals(Length(50f, LengthUnit.PERCENT) to Length(100f, LengthUnit.PERCENT), poly.points[2])
        }

    // ---- polygon() ----------------------------------------------------------

    @Test
    fun `polygon without fill-rule defaults to nonzero`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="polygon(0% 0%, 100% 0%, 50% 100%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val poly = assertIs<BasicShape.Polygon>(shape.shape)
            assertEquals(FillRule.NonZero, poly.rule, "omitted fill-rule defaults to nonzero")
            assertEquals(3, poly.points.size)
        }

    @Test
    fun `path with quoted d delegates to the path data parser`() =
        runTest {
            // "M 10 10 L 90 10 L 50 90 Z" — a triangle
            val value = clipPathOf("""<rect width="1" height="1" clip-path="path('M 10 10 L 90 10 L 50 90 Z')"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val pathShape = assertIs<BasicShape.Path>(shape.shape)
            // The parse must produce non-empty PathData — at least 4 commands (M L L Z)
            assertTrue(pathShape.data.commands.isNotEmpty(), "path data must not be empty")
            assertEquals(
                FillRule.NonZero,
                pathShape.rule,
                "omitted fill-rule in path() defaults to nonzero",
            )
        }

    // ---- path() -------------------------------------------------------------

    @Test
    fun `path with evenodd fill rule parses`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="path(evenodd, 'M 0 0 L 10 0 L 5 10 Z')"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            val pathShape = assertIs<BasicShape.Path>(shape.shape)
            assertEquals(FillRule.EvenOdd, pathShape.rule)
            assertTrue(pathShape.data.commands.isNotEmpty())
        }

    @Test
    fun `fill-box keyword parses to FillBox reference box`() =
        runTest {
            val value = clipPathOf("""<rect width="1" height="1" clip-path="circle() fill-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value)
            assertEquals(GeometryBox.FillBox, shape.referenceBox)
        }

    // ---- fill-box and view-box with shapes ----------------------------------

    @Test
    fun `malformed circle args warn and leave clip-path unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="circle(notavalue)"/></svg>""")
            assertNull(
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.clipPath,
                "malformed basic-shape args must leave clip-path unset",
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                "malformed circle args must emit a Warning mentioning clip-path; got ${result.issues}",
            )
        }

    // ---- malformed input warns and leaves clip-path unset -------------------

    @Test
    fun `malformed polygon with no points warns and leaves clip-path unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="polygon()"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                )
            assertNull(rect.style.clipPath, "empty polygon() must not parse to a shape — it is degenerate")
            assertTrue(
                result.issues.any { it.severity == Severity.Warning },
                "degenerate polygon() must emit a warning; got ${result.issues}",
            )
        }

    // ---- unreadable values: negative radii, stray words, two boxes ---------

    @Test
    fun `a negative radius makes the clip shape unreadable`() =
        runTest {
            val shapes =
                listOf(
                    "circle(-5px)",
                    "ellipse(10px -5px)",
                    "inset(1px round -5px)",
                    "inset(1px round 5px / -3px)",
                ).map { clipPathOf("""<rect width="1" height="1" clip-path="$it"/>""") }
            assertEquals(listOf<ClipPathValue?>(null, null, null, null), shapes)
        }

    @Test
    fun `negative insets and places and polygon points stay allowed`() =
        runTest {
            val inset = assertIs<ClipPathValue.Shape>(clipPathOf("""<rect width="1" height="1" clip-path="inset(-5px)"/>"""))
            assertEquals(Length(-5f, LengthUnit.PX), assertIs<BasicShape.Inset>(inset.shape).top)
            val circle =
                assertIs<ClipPathValue.Shape>(
                    clipPathOf("""<rect width="1" height="1" clip-path="circle(5px at -5px 0px)"/>"""),
                )
            val circleShape = assertIs<BasicShape.Circle>(circle.shape)
            assertEquals(Length(-5f, LengthUnit.PX), circleShape.cx)
            assertEquals(Length(0f, LengthUnit.PX), circleShape.cy)
            val polygon =
                assertIs<ClipPathValue.Shape>(
                    clipPathOf("""<rect width="1" height="1" clip-path="polygon(-5px 0px, 10px 0px, 10px 10px)"/>"""),
                )
            assertEquals(
                Length(-5f, LengthUnit.PX) to Length(0f, LengthUnit.PX),
                assertIs<BasicShape.Polygon>(polygon.shape).points[0],
            )
        }

    @Test
    fun `a word after the shape that is no box warns and leaves clip-path unset`() =
        runTest {
            val result = VektorParser.parse("""<svg><rect width="1" height="1" clip-path="circle(5px) foo"/></svg>""")
            assertNull(
                assertIs<SvgRect>(
                    result.doc.root.children
                        .single(),
                ).style.clipPath,
                "a word that is no geometry box must leave clip-path unset",
            )
            assertTrue(
                result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                "a stray word after the shape must emit a Warning mentioning clip-path; got ${result.issues}",
            )
        }

    @Test
    fun `a box before the shape means the same as the same box after it`() =
        runTest {
            for (box in listOf("border-box", "fill-box", "stroke-box", "view-box", "margin-box", "padding-box", "content-box")) {
                for (shape in listOf("circle(5px)", "path('M 10 10 L 90 10 L 50 90 Z')")) {
                    val after = clipPathOf("""<rect width="1" height="1" clip-path="$shape $box"/>""")
                    val before = clipPathOf("""<rect width="1" height="1" clip-path="$box $shape"/>""")
                    assertNotNull(after, "$shape $box")
                    assertEquals(after, before, "$box $shape")
                }
            }
        }

    @Test
    fun `margin-box reads as the stroke box and padding-box and content-box as the fill box`() =
        runTest {
            val boxes =
                mapOf(
                    "margin-box" to GeometryBox.StrokeBox,
                    "padding-box" to GeometryBox.FillBox,
                    "content-box" to GeometryBox.FillBox,
                )
            for (entry in boxes) {
                val trailing =
                    assertIs<ClipPathValue.Shape>(
                        clipPathOf("""<rect width="1" height="1" clip-path="circle(5px) ${entry.key}"/>"""),
                    )
                assertEquals(entry.value, trailing.referenceBox, entry.key)
                val leading =
                    assertIs<ClipPathValue.Shape>(
                        clipPathOf("""<rect width="1" height="1" clip-path="${entry.key} circle(5px)"/>"""),
                    )
                assertEquals(entry.value, leading.referenceBox, entry.key)
            }
        }

    @Test
    fun `two box keywords make the clip shape unreadable`() =
        runTest {
            val shapes =
                listOf(
                    "fill-box circle(5px) view-box",
                    "circle(5px) fill-box view-box",
                    "fill-box stroke-box circle(5px)",
                ).map { clipPathOf("""<rect width="1" height="1" clip-path="$it"/>""") }
            assertEquals(listOf<ClipPathValue?>(null, null, null), shapes)
        }

    private suspend fun clipPathOf(svgBody: String): ClipPathValue? {
        val result = VektorParser.parse("<svg>$svgBody</svg>")
        val rect =
            assertIs<SvgRect>(
                result.doc.root.children
                    .single(),
                "expected a single rect child; issues: ${result.issues}",
            )
        return rect.style.clipPath
    }
}
