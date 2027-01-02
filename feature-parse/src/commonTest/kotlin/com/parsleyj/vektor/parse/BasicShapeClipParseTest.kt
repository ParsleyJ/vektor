package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.style.BasicShape
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.GeometryBox
import com.parsleyj.vektor.document.style.ShapeRadius
import com.parsleyj.vektor.parse.VektorParser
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
                    svgBody = """<rect width="100" height="100" clip-path="inset(0 round 1px 2px 3px 4px / 5px 6px 7px 8px)"/>""",
                )
            val radii = assertIs<BasicShape.Inset>(value = assertIs<ClipPathValue.Shape>(value = value).shape).radii
            assertEquals(
                expected = listOf(1f, 2f, 3f, 4f),
                actual =
                    listOf(
                        radii.topLeft,
                        radii.topRight,
                        radii.bottomRight,
                        radii.bottomLeft,
                    ).map { it.horizontal.value },
            )
            assertEquals(
                expected = listOf(5f, 6f, 7f, 8f),
                actual =
                    listOf(
                        radii.topLeft,
                        radii.topRight,
                        radii.bottomRight,
                        radii.bottomLeft,
                    ).map { it.vertical.value },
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
                            value =
                                clipPathOf(
                                    svgBody = """<rect clip-path="inset(0 round ${horizontal.key} / ${vertical.key})"/>""",
                                ),
                        )
                    val radii = assertIs<BasicShape.Inset>(value = shape.shape).radii
                    val corners = listOf(radii.topLeft, radii.topRight, radii.bottomRight, radii.bottomLeft)
                    assertEquals(expected = horizontal.value, actual = corners.map { it.horizontal.value })
                    assertEquals(expected = vertical.value, actual = corners.map { it.vertical.value })
                    assertTrue(
                        actual =
                            corners.all {
                                it.horizontal.unit == LengthUnit.PERCENT &&
                                    it.vertical.unit == LengthUnit.PERCENT
                            },
                    )
                }
                val shape =
                    assertIs<ClipPathValue.Shape>(
                        value = clipPathOf(svgBody = """<rect clip-path="inset(0 round ${horizontal.key})"/>"""),
                    )
                val radii = assertIs<BasicShape.Inset>(value = shape.shape).radii
                assertEquals(
                    expected = horizontal.value,
                    actual =
                        listOf(
                            radii.topLeft,
                            radii.topRight,
                            radii.bottomRight,
                            radii.bottomLeft,
                        ).map { it.vertical.value },
                )
            }
            for (radii in listOf(
                "",
                "1px 2px 3px 4px 5px",
                "1px / 1px 2px 3px 4px 5px",
                "1px / 2px / 3px",
                "1px -2px",
                "1px / -2px",
            )) {
                assertNull(
                    actual = clipPathOf(svgBody = """<rect clip-path="inset(0 round $radii)"/>"""),
                    message = radii,
                )
            }
        }

    @Test
    fun `url reference still parses to ClipPathValue Ref`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="url(#myClip)"/>""")
            assertEquals(
                expected = ClipPathValue.Ref(id = "myClip"),
                actual = value,
                message = "url(#id) path must not be broken by basic-shape routing",
            )
        }

    // ---- regression guard: url(#id) must still parse -------------------------

    @Test
    fun `circle with no args parses to closest-side radius at center with border-box default`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle()"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val circle = assertIs<BasicShape.Circle>(value = shape.shape)
            assertEquals(
                expected = ShapeRadius.ClosestSide,
                actual = circle.radius,
                message = "omitted radius defaults to closest-side",
            )
            assertEquals(
                expected = Length(value = 50f, unit = LengthUnit.PERCENT),
                actual = circle.cx,
                message = "omitted cx defaults to 50%",
            )
            assertEquals(
                expected = Length(value = 50f, unit = LengthUnit.PERCENT),
                actual = circle.cy,
                message = "omitted cy defaults to 50%",
            )
            assertEquals(
                expected = GeometryBox.BorderBox,
                actual = shape.referenceBox,
                message = "omitted geometry-box defaults to border-box",
            )
        }

    // ---- circle() -----------------------------------------------------------

    @Test
    fun `circle with view-box keyword parses to ViewBox reference box`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle() view-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            assertEquals(expected = GeometryBox.ViewBox, actual = shape.referenceBox)
            assertIs<BasicShape.Circle>(value = shape.shape)
        }

    @Test
    fun `circle with stroke-box keyword parses to StrokeBox reference box`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle() stroke-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            assertEquals(expected = GeometryBox.StrokeBox, actual = shape.referenceBox)
            assertIs<BasicShape.Circle>(value = shape.shape)
        }

    @Test
    fun `circle with explicit radius and at position parses`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle(40% at 60% 80%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val circle = assertIs<BasicShape.Circle>(value = shape.shape)
            val radius = assertIs<ShapeRadius.Fixed>(value = circle.radius, message = "explicit radius must be Fixed")
            assertEquals(expected = Length(value = 40f, unit = LengthUnit.PERCENT), actual = radius.length)
            assertEquals(expected = Length(value = 60f, unit = LengthUnit.PERCENT), actual = circle.cx)
            assertEquals(expected = Length(value = 80f, unit = LengthUnit.PERCENT), actual = circle.cy)
        }

    @Test
    fun `circle with closest-side keyword radius and pixel position parses`() =
        runTest {
            val value =
                clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle(closest-side at 30px 20px)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val circle = assertIs<BasicShape.Circle>(value = shape.shape)
            assertEquals(expected = ShapeRadius.ClosestSide, actual = circle.radius)
            assertEquals(expected = Length(value = 30f, unit = LengthUnit.PX), actual = circle.cx)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PX), actual = circle.cy)
        }

    @Test
    fun `ellipse with rx ry and at position parses`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="ellipse(30% 20% at 50% 50%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val ellipse = assertIs<BasicShape.Ellipse>(value = shape.shape)
            val rx = assertIs<ShapeRadius.Fixed>(value = ellipse.rx)
            val ry = assertIs<ShapeRadius.Fixed>(value = ellipse.ry)
            assertEquals(expected = Length(value = 30f, unit = LengthUnit.PERCENT), actual = rx.length)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PERCENT), actual = ry.length)
            assertEquals(expected = Length(value = 50f, unit = LengthUnit.PERCENT), actual = ellipse.cx)
            assertEquals(expected = Length(value = 50f, unit = LengthUnit.PERCENT), actual = ellipse.cy)
        }

    // ---- ellipse() ----------------------------------------------------------

    @Test
    fun `ellipse with farthest-side rx and closest-side ry parses`() =
        runTest {
            val value =
                clipPathOf(
                    svgBody = """<rect width="1" height="1" clip-path="ellipse(farthest-side closest-side at 0% 0%)"/>""",
                )
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val ellipse = assertIs<BasicShape.Ellipse>(value = shape.shape)
            assertEquals(expected = ShapeRadius.FarthestSide, actual = ellipse.rx)
            assertEquals(expected = ShapeRadius.ClosestSide, actual = ellipse.ry)
        }

    @Test
    fun `inset with single value and no round parses to uniform edges zero radii`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="inset(10%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val inset = assertIs<BasicShape.Inset>(value = shape.shape)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.top)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.right)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.bottom)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.left)
            // no round — corner radii default to zero
            assertEquals(expected = Length(value = 0f, unit = LengthUnit.USER), actual = inset.radii.topLeft.horizontal)
            assertEquals(expected = Length(value = 0f, unit = LengthUnit.USER), actual = inset.radii.topLeft.vertical)
        }

    // ---- inset() ------------------------------------------------------------

    @Test
    fun `inset with two values applies top-bottom and left-right`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="inset(10% 20%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val inset = assertIs<BasicShape.Inset>(value = shape.shape)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.top)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PERCENT), actual = inset.right)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.bottom)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PERCENT), actual = inset.left)
        }

    @Test
    fun `inset with four edges and round radius parses`() =
        runTest {
            val value =
                clipPathOf(svgBody = """<rect width="1" height="1" clip-path="inset(10% 20% 30% 40% round 5px)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val inset = assertIs<BasicShape.Inset>(value = shape.shape)
            assertEquals(expected = Length(value = 10f, unit = LengthUnit.PERCENT), actual = inset.top)
            assertEquals(expected = Length(value = 20f, unit = LengthUnit.PERCENT), actual = inset.right)
            assertEquals(expected = Length(value = 30f, unit = LengthUnit.PERCENT), actual = inset.bottom)
            assertEquals(expected = Length(value = 40f, unit = LengthUnit.PERCENT), actual = inset.left)
            assertEquals(expected = Length(value = 5f, unit = LengthUnit.PX), actual = inset.radii.topLeft.horizontal)
            assertEquals(expected = Length(value = 5f, unit = LengthUnit.PX), actual = inset.radii.topLeft.vertical)
        }

    @Test
    fun `a circle with only a radius stands at the centre`() =
        runTest {
            val center = Length(value = 50f, unit = LengthUnit.PERCENT)
            val shapes =
                listOf("circle(40%)", "circle(farthest-side)", "circle(40% 40%)").map {
                    clipPathOf(svgBody = """<rect width="1" height="1" clip-path="$it"/>""")
                }
            val circles =
                listOf(
                    BasicShape.Circle(
                        radius = ShapeRadius.Fixed(length = Length(value = 40f, unit = LengthUnit.PERCENT)),
                        cx = center,
                        cy = center,
                    ),
                    BasicShape.Circle(radius = ShapeRadius.FarthestSide, cx = center, cy = center),
                )
            assertEquals(
                expected =
                    circles.map { ClipPathValue.Shape(shape = it, referenceBox = GeometryBox.BorderBox) } + null,
                actual = shapes,
            )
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
                    val expected = clipPathOf(svgBody = """<rect clip-path="$shape ${entry.value})"/>""")
                    assertNotNull(actual = expected)
                    assertEquals(
                        expected = expected,
                        actual = clipPathOf(svgBody = """<rect clip-path="$shape ${entry.key})"/>"""),
                        message = "$shape ${entry.key})",
                    )
                }
            }
            for (place in listOf("", "top 3px", "3px left", "left right", "top bottom", "middle", "1px 2px 3px")) {
                assertNull(actual = clipPathOf(svgBody = """<rect clip-path="circle(at $place)"/>"""), message = place)
            }
        }

    @Test
    fun `a slash separates the horizontal from the vertical corner radius`() =
        runTest {
            for (radii in listOf("5px / 3px", "5px/3px")) {
                val shape =
                    assertIs<ClipPathValue.Shape>(
                        value = clipPathOf(svgBody = """<rect clip-path="inset(1px round $radii)"/>"""),
                    )
                val inset = assertIs<BasicShape.Inset>(value = shape.shape)
                assertEquals(
                    expected = Length(value = 5f, unit = LengthUnit.PX),
                    actual = inset.radii.topLeft.horizontal,
                )
                assertEquals(expected = Length(value = 3f, unit = LengthUnit.PX), actual = inset.radii.topLeft.vertical)
            }
            for (radii in listOf("5px /", "/ 3px", "5px / 3px / 2px")) {
                assertNull(
                    actual = clipPathOf(svgBody = """<rect clip-path="inset(1px round $radii)"/>"""),
                    message = radii,
                )
            }
        }

    @Test
    fun `polygon with evenodd rule and point pairs parses`() =
        runTest {
            val value =
                clipPathOf(
                    svgBody = """<rect width="1" height="1" clip-path="polygon(evenodd 0% 0%, 100% 0%, 50% 100%)"/>""",
                )
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val poly = assertIs<BasicShape.Polygon>(value = shape.shape)
            assertEquals(expected = FillRule.EvenOdd, actual = poly.rule)
            assertEquals(expected = 3, actual = poly.points.size)
            assertEquals(
                expected =
                    Length(value = 0f, unit = LengthUnit.PERCENT) to Length(value = 0f, unit = LengthUnit.PERCENT),
                actual = poly.points[0],
            )
            assertEquals(
                expected =
                    Length(value = 100f, unit = LengthUnit.PERCENT) to Length(value = 0f, unit = LengthUnit.PERCENT),
                actual = poly.points[1],
            )
            assertEquals(
                expected =
                    Length(value = 50f, unit = LengthUnit.PERCENT) to Length(value = 100f, unit = LengthUnit.PERCENT),
                actual = poly.points[2],
            )
        }

    // ---- polygon() ----------------------------------------------------------

    @Test
    fun `polygon without fill-rule defaults to nonzero`() =
        runTest {
            val value =
                clipPathOf(svgBody = """<rect width="1" height="1" clip-path="polygon(0% 0%, 100% 0%, 50% 100%)"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val poly = assertIs<BasicShape.Polygon>(value = shape.shape)
            assertEquals(
                expected = FillRule.NonZero,
                actual = poly.rule,
                message = "omitted fill-rule defaults to nonzero",
            )
            assertEquals(expected = 3, actual = poly.points.size)
        }

    @Test
    fun `path with quoted d delegates to the path data parser`() =
        runTest {
            // "M 10 10 L 90 10 L 50 90 Z" — a triangle
            val value =
                clipPathOf(svgBody = """<rect width="1" height="1" clip-path="path('M 10 10 L 90 10 L 50 90 Z')"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val pathShape = assertIs<BasicShape.Path>(value = shape.shape)
            // The parse must produce non-empty PathData — at least 4 commands (M L L Z)
            assertTrue(actual = pathShape.data.commands.isNotEmpty(), message = "path data must not be empty")
            assertEquals(
                expected = FillRule.NonZero,
                actual = pathShape.rule,
                message = "omitted fill-rule in path() defaults to nonzero",
            )
        }

    // ---- path() -------------------------------------------------------------

    @Test
    fun `path with evenodd fill rule parses`() =
        runTest {
            val value =
                clipPathOf(
                    svgBody = """<rect width="1" height="1" clip-path="path(evenodd, 'M 0 0 L 10 0 L 5 10 Z')"/>""",
                )
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            val pathShape = assertIs<BasicShape.Path>(value = shape.shape)
            assertEquals(expected = FillRule.EvenOdd, actual = pathShape.rule)
            assertTrue(actual = pathShape.data.commands.isNotEmpty())
        }

    @Test
    fun `fill-box keyword parses to FillBox reference box`() =
        runTest {
            val value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="circle() fill-box"/>""")
            val shape = assertIs<ClipPathValue.Shape>(value = value)
            assertEquals(expected = GeometryBox.FillBox, actual = shape.referenceBox)
        }

    // ---- fill-box and view-box with shapes ----------------------------------

    @Test
    fun `malformed circle args warn and leave clip-path unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="1" height="1" clip-path="circle(notavalue)"/></svg>""",
                )
            assertNull(
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.clipPath,
                message = "malformed basic-shape args must leave clip-path unset",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                message = "malformed circle args must emit a Warning mentioning clip-path; got ${result.issues}",
            )
        }

    // ---- malformed input warns and leaves clip-path unset -------------------

    @Test
    fun `malformed polygon with no points warns and leaves clip-path unset`() =
        runTest {
            val result = VektorParser.parse(xml = """<svg><rect width="1" height="1" clip-path="polygon()"/></svg>""")
            val rect =
                assertIs<SvgRect>(
                    value =
                        result.doc.root.children
                            .single(),
                )
            assertNull(
                actual = rect.style.clipPath,
                message = "empty polygon() must not parse to a shape — it is degenerate",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning },
                message = "degenerate polygon() must emit a warning; got ${result.issues}",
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
                ).map { clipPathOf(svgBody = """<rect width="1" height="1" clip-path="$it"/>""") }
            assertEquals(expected = listOf<ClipPathValue?>(null, null, null, null), actual = shapes)
        }

    @Test
    fun `negative insets and places and polygon points stay allowed`() =
        runTest {
            val inset =
                assertIs<ClipPathValue.Shape>(
                    value = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="inset(-5px)"/>"""),
                )
            assertEquals(
                expected = Length(value = -5f, unit = LengthUnit.PX),
                actual = assertIs<BasicShape.Inset>(value = inset.shape).top,
            )
            val circle =
                assertIs<ClipPathValue.Shape>(
                    value =
                        clipPathOf(
                            svgBody = """<rect width="1" height="1" clip-path="circle(5px at -5px 0px)"/>""",
                        ),
                )
            val circleShape = assertIs<BasicShape.Circle>(value = circle.shape)
            assertEquals(expected = Length(value = -5f, unit = LengthUnit.PX), actual = circleShape.cx)
            assertEquals(expected = Length(value = 0f, unit = LengthUnit.PX), actual = circleShape.cy)
            val polygon =
                assertIs<ClipPathValue.Shape>(
                    value =
                        clipPathOf(
                            svgBody = """<rect width="1" height="1" clip-path="polygon(-5px 0px, 10px 0px, 10px 10px)"/>""",
                        ),
                )
            assertEquals(
                expected = Length(value = -5f, unit = LengthUnit.PX) to Length(value = 0f, unit = LengthUnit.PX),
                actual = assertIs<BasicShape.Polygon>(value = polygon.shape).points[0],
            )
        }

    @Test
    fun `a word after the shape that is no box warns and leaves clip-path unset`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg><rect width="1" height="1" clip-path="circle(5px) foo"/></svg>""",
                )
            assertNull(
                actual =
                    assertIs<SvgRect>(
                        value =
                            result.doc.root.children
                                .single(),
                    ).style.clipPath,
                message = "a word that is no geometry box must leave clip-path unset",
            )
            assertTrue(
                actual = result.issues.any { it.severity == Severity.Warning && "clip-path" in it.message },
                message = "a stray word after the shape must emit a Warning mentioning clip-path; got ${result.issues}",
            )
        }

    @Test
    fun `a box before the shape means the same as the same box after it`() =
        runTest {
            for (box in listOf(
                "border-box",
                "fill-box",
                "stroke-box",
                "view-box",
                "margin-box",
                "padding-box",
                "content-box",
            )) {
                for (shape in listOf("circle(5px)", "path('M 10 10 L 90 10 L 50 90 Z')")) {
                    val after = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="$shape $box"/>""")
                    val before = clipPathOf(svgBody = """<rect width="1" height="1" clip-path="$box $shape"/>""")
                    assertNotNull(actual = after, message = "$shape $box")
                    assertEquals(expected = after, actual = before, message = "$box $shape")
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
                        value =
                            clipPathOf(
                                svgBody = """<rect width="1" height="1" clip-path="circle(5px) ${entry.key}"/>""",
                            ),
                    )
                assertEquals(expected = entry.value, actual = trailing.referenceBox, message = entry.key)
                val leading =
                    assertIs<ClipPathValue.Shape>(
                        value =
                            clipPathOf(
                                svgBody = """<rect width="1" height="1" clip-path="${entry.key} circle(5px)"/>""",
                            ),
                    )
                assertEquals(expected = entry.value, actual = leading.referenceBox, message = entry.key)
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
                ).map { clipPathOf(svgBody = """<rect width="1" height="1" clip-path="$it"/>""") }
            assertEquals(expected = listOf<ClipPathValue?>(null, null, null), actual = shapes)
        }

    private suspend fun clipPathOf(svgBody: String): ClipPathValue? {
        val result = VektorParser.parse(xml = "<svg>$svgBody</svg>")
        val rect =
            assertIs<SvgRect>(
                value =
                    result.doc.root.children
                        .single(),
                message = "expected a single rect child; issues: ${result.issues}",
            )
        return rect.style.clipPath
    }
}
