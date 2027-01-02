package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorSlotScope
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** How a slot's content is sized and placed from its box, and the view state's geometry queries. */
@OptIn(ExperimentalTestApi::class)
class SlotGeometryTest {
    /**
     * The content is measured at the box's on-screen pixel size — box × fit × ancestor
     * scale × zoom, rounded — at view scale 1 and 2.5, and the slot's own [SlotGeometry] scale
     * does not change it.
     */
    @Test
    fun content_constraints_are_on_screen_px() =
        runComposeUiTest {
            var canvas = IntSize.Zero
            var plain = IntSize.Zero
            var scaledAncestor = IntSize.Zero
            var ownScale = IntSize.Zero
            val viewState = VektorViewState()
            val svg =
                """
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
                  <rect id="plain" x="5" y="5" width="30" height="17"/>
                  <g transform="scale(2)"><rect id="scaled" x="25" y="5" width="10" height="7"/></g>
                  <rect id="own" x="5" y="60" width="30" height="17"/>
                </svg>
                """
            setContent {
                Box(modifier = Modifier.size(size = 150.dp).onSizeChanged { canvas = it }) {
                    Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        Slot(key = "plain", placement = SlotPlacement.Element(id = "plain")) {
                            Box(modifier = Modifier.fillMaxSize().onSizeChanged { plain = it })
                        }
                        Slot(key = "scaled", placement = SlotPlacement.Element(id = "scaled")) {
                            Box(modifier = Modifier.fillMaxSize().onSizeChanged { scaledAncestor = it })
                        }
                        Slot(
                            key = "own",
                            placement = SlotPlacement.Element(id = "own"),
                            geometry = {
                                SlotGeometry(
                                    box = Rect(x = 5f, y = 60f, width = 30f, height = 17f),
                                    scaleX = 3f,
                                    scaleY = 0.5f,
                                )
                            },
                        ) {
                            Box(modifier = Modifier.fillMaxSize().onSizeChanged { ownScale = it })
                        }
                    }
                }
            }
            for (zoom in listOf(1f, 2.5f)) {
                viewState.viewTransform = Affine.scale(sx = zoom, sy = zoom)
                waitForIdle()
                val pxPerUnit = canvas.width / 100f * zoom
                val expected = IntSize(width = (30 * pxPerUnit).roundToInt(), height = (17 * pxPerUnit).roundToInt())
                assertEquals(
                    expected = expected,
                    actual = plain,
                    message = "plain element box in on-screen px at zoom $zoom",
                )
                assertEquals(
                    expected = IntSize(width = (20 * pxPerUnit).roundToInt(), height = (14 * pxPerUnit).roundToInt()),
                    actual = scaledAncestor,
                    message = "an ancestor scale(2) doubles the on-screen size at zoom $zoom",
                )
                assertEquals(
                    expected = expected,
                    actual = ownScale,
                    message = "the slot's own scale is visual and leaves the constraints alone at zoom $zoom",
                )
            }
        }

    /**
     * A slot inside a translated and rotated group, in a 50×50 viewBox, paints exactly
     * where `slotTransform` maps its box: the transform is fit · group · box, the content's
     * coverage centroid and area match the mapped quad, and each corner is sharp to a pixel.
     */
    @Test
    fun nested_group_transforms_and_viewbox_apply() =
        runComposeUiTest {
            val viewState = VektorViewState()
            val svg =
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">""" +
                    """<g transform="translate(20 8) rotate(30)"><rect id="tile" width="20" height="12" fill="red"/></g></svg>"""
            setContent {
                WhiteCanvas(svg = svg, viewState = viewState) {
                    Slot(key = "tile", placement = SlotPlacement.Element(id = "tile")) { Fill(color = SlotBlue) }
                }
            }
            waitForIdle()
            val transform = viewState.slotTransform(key = "tile").let(block = ::assertNotNull)
            val fit = viewState.templateToScreen.let(block = ::assertNotNull)
            val expected =
                fit * Affine.translate(tx = 20f, ty = 8f) * Affine.rotate(radians = 30f * PI.toFloat() / 180f)
            for (corner in listOf(
                Point(x = 0f, y = 0f),
                Point(x = 20f, y = 0f),
                Point(x = 20f, y = 12f),
                Point(x = 0f, y = 12f),
            )) {
                assertClose(
                    expected = expected.apply(p = corner),
                    actual = transform.apply(p = corner),
                    tolerance = HALF_PX,
                    what = "box corner $corner",
                )
            }
            val px = pixels(tag = "c")
            val coverage = px.moments { color -> 1f - color.red }
            val area = abs(x = transform.a * transform.d - transform.b * transform.c) * 20f * 12f
            assertTrue(
                actual = abs(x = coverage.area - area) <= area * AREA_TOLERANCE,
                message = "covered ${coverage.area} px² vs quad $area px²",
            )
            assertClose(
                expected = transform.apply(p = Point(x = 10f, y = 6f)),
                actual = coverage.centroid,
                tolerance = HALF_PX,
                what = "coverage centroid",
            )
            val centre = transform.apply(p = Point(x = 10f, y = 6f))
            for (corner in listOf(
                Point(x = 0f, y = 0f),
                Point(x = 20f, y = 0f),
                Point(x = 20f, y = 12f),
                Point(x = 0f, y = 12f),
            )) {
                val screen = transform.apply(p = corner)
                assertTrue(
                    actual = px.blueAt(point = screen.toward(target = centre, distance = CORNER_PROBE_PX)) > 0.9f,
                    message = "inside corner $corner",
                )
                assertTrue(
                    actual =
                        px.blueAt(point = screen.toward(target = centre, distance = -CORNER_PROBE_PX)) < 0.1f,
                    message = "outside corner $corner",
                )
            }
        }

    /**
     * `slotBounds` equals the pixel bounds of opaque content within 0.5 px after a move, a
     * rotation and a zoom with pan.
     */
    @Test
    fun slot_bounds_and_transform_match_pixels() =
        runComposeUiTest {
            val viewState = VektorViewState()
            var geometry by mutableStateOf(
                value = SlotGeometry(box = Rect(x = 10f, y = 20f, width = 40f, height = 20f)),
            )
            setContent {
                WhiteCanvas(svg = PLAIN, viewState = viewState) {
                    Slot(key = "s", placement = SlotPlacement.Top, geometry = { geometry }) { Fill(color = SlotBlue) }
                }
            }
            waitForIdle()
            val steps =
                listOf(
                    Step(name = "move") {
                        geometry =
                            SlotGeometry(box = Rect(x = 30.3f, y = 20f, width = 40f, height = 20f))
                    },
                    Step(name = "rotation") {
                        geometry =
                            SlotGeometry(
                                box = Rect(x = 30.3f, y = 20f, width = 40f, height = 20f),
                                rotationDegrees = 90f,
                            )
                    },
                    Step(name = "zoom") {
                        viewState.viewTransform =
                            Affine.translate(tx = -10f, ty = -5f) * Affine.scale(sx = 1.5f, sy = 1.5f)
                    },
                )
            for (step in steps) {
                val name = step.name
                step.apply()
                waitForIdle()
                val bounds = viewState.slotBounds(key = "s").let(block = ::assertNotNull)
                val measured = pixels(tag = "c").blueBounds(near = bounds)
                assertClose(
                    expected = Point(x = bounds.x, y = bounds.y),
                    actual = Point(x = measured.x, y = measured.y),
                    tolerance = HALF_PX,
                    what = "$name: top-left",
                )
                assertClose(
                    expected = Point(x = bounds.right, y = bounds.bottom),
                    actual = Point(x = measured.right, y = measured.bottom),
                    tolerance = HALF_PX,
                    what = "$name: bottom-right",
                )
            }
        }

    /**
     * Screen → template → screen is the identity within 1e-3 under a zoom and pan, a
     * template point maps onto its element's pixels, and a singular view maps nothing back.
     */
    @Test
    fun point_mapping_round_trips() =
        runComposeUiTest {
            val viewState = VektorViewState()
            val svg =
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
                    """<rect x="60" y="60" width="10" height="10" fill="#ff0000"/></svg>"""
            setContent { WhiteCanvas(svg = svg, viewState = viewState) }
            waitForIdle()
            viewState.viewTransform = Affine.translate(tx = -30f, ty = -20f) * Affine.scale(sx = 1.3f, sy = 1.3f)
            waitForIdle()
            for (screen in listOf(Point(x = 0f, y = 0f), Point(x = 13.7f, y = 81.2f), Point(x = 99f, y = 2.5f))) {
                val template = viewState.screenToTemplate(point = screen).let(block = ::assertNotNull)
                assertClose(
                    expected = screen,
                    actual = viewState.templateToScreen(point = template).let(block = ::assertNotNull),
                    tolerance = ROUND_TRIP,
                    what = "round trip of $screen",
                )
            }
            val onMark = viewState.templateToScreen(point = Point(x = 65f, y = 65f)).let(block = ::assertNotNull)
            val color = pixels(tag = "c")[onMark.x.toInt(), onMark.y.toInt()]
            assertTrue(
                actual = channelDelta(a = color, b = Color.Red) <= TOLERANCE,
                message = "the mark's centre maps onto red, got $color",
            )
            viewState.viewTransform = Affine.scale(sx = 0f, sy = 0f)
            assertNull(
                actual = viewState.screenToTemplate(point = Point(x = 1f, y = 1f)),
                message = "a singular view maps nothing back",
            )
        }

    /**
     * At each of 10 zoom and pan steps, one per frame, the slot content's edges sit on
     * the same pixel columns as a template mark sharing them, and `slotBounds` is within 0.5 px.
     */
    @Test
    fun zoom_pan_keeps_content_aligned() =
        runComposeUiTest {
            val viewState = VektorViewState()
            mainClock.autoAdvance = false
            setContent {
                WhiteCanvas(svg = MARKED, viewState = viewState) {
                    Slot(key = "s", placement = SlotPlacement.Top, geometry = {
                        SlotGeometry(box = Rect(x = 20f, y = 35f, width = 40f, height = 25f))
                    }) { Fill(color = SlotBlue) }
                }
            }
            mainClock.advanceTimeByFrame()
            val pxPerUnit = pixels(tag = "c").width / 100f
            val centre = 40f * pxPerUnit
            for (step in 1..ZOOM_STEPS) {
                val zoom = 1f + step * 0.09f
                viewState.viewTransform =
                    Affine.translate(tx = centre + step * 0.7f * pxPerUnit, ty = centre - step * 0.4f * pxPerUnit) *
                    Affine.scale(sx = zoom, sy = zoom) *
                    Affine.translate(tx = -centre, ty = -centre)
                mainClock.advanceTimeByFrame()
                val px = pixels(tag = "c")
                val markRow =
                    viewState
                        .templateToScreen(point = Point(x = 40f, y = 27.5f))
                        .let(block = ::assertNotNull)
                        .y
                        .toInt()
                val slotRow =
                    viewState
                        .templateToScreen(point = Point(x = 40f, y = 47.5f))
                        .let(block = ::assertNotNull)
                        .y
                        .toInt()
                val mark = px.rowSpan(y = markRow) { color -> 1f - color.green }
                val content = px.rowSpan(y = slotRow) { color -> 1f - color.red }
                assertTrue(
                    actual = abs(x = mark.start - content.start) <= HALF_PX,
                    message = "step $step: left edges ${mark.start} vs ${content.start}",
                )
                assertTrue(
                    actual = abs(x = mark.end - content.end) <= HALF_PX,
                    message = "step $step: right edges ${mark.end} vs ${content.end}",
                )
                val bounds = viewState.slotBounds(key = "s").let(block = ::assertNotNull)
                assertTrue(
                    actual = abs(x = bounds.x - content.start) <= HALF_PX,
                    message = "step $step: slotBounds left ${bounds.x} vs ${content.start}",
                )
                assertTrue(
                    actual = abs(x = bounds.right - content.end) <= HALF_PX,
                    message = "step $step: slotBounds right ${bounds.right} vs ${content.end}",
                )
            }
        }

    /**
     * A box at x = 10.25 is not rounded: the queries return the exact float position, the
     * painted edge sits there within 0.1 px, and it is unchanged on the next frame. The slot is
     * unclipped: the template clip anti-aliases the same fractional edge as the fill, which
     * squares the edge coverage and pulls the measured edge about 0.2 px inward.
     */
    @Test
    fun subpixel_box_is_not_rounded() =
        runComposeUiTest {
            val viewState = VektorViewState()
            mainClock.autoAdvance = false
            setContent {
                WhiteCanvas(svg = PLAIN, viewState = viewState) {
                    Slot(
                        key = "s",
                        placement = SlotPlacement.Top,
                        geometry = { SlotGeometry(box = Rect(x = 10.25f, y = 20f, width = 30f, height = 30f)) },
                        clipping = SlotClipping.None,
                    ) { Fill(color = SlotBlue) }
                }
            }
            mainClock.advanceTimeByFrame()
            val edge = viewState.templateToScreen(point = Point(x = 10.25f, y = 20f)).let(block = ::assertNotNull)
            val bounds = viewState.slotBounds(key = "s").let(block = ::assertNotNull)
            assertClose(
                expected = edge,
                actual = Point(x = bounds.x, y = bounds.y),
                tolerance = EXACT,
                what = "slotBounds origin",
            )
            val row =
                viewState
                    .templateToScreen(point = Point(x = 25f, y = 35f))
                    .let(block = ::assertNotNull)
                    .y
                    .toInt()
            val first = pixels(tag = "c").rowSpan(y = row) { color -> 1f - color.red }
            assertTrue(
                actual = abs(x = first.start - edge.x) <= SUBPIXEL,
                message = "painted edge ${first.start} vs ${edge.x}",
            )
            mainClock.advanceTimeByFrame()
            val second = pixels(tag = "c").rowSpan(y = row) { color -> 1f - color.red }
            assertEquals(expected = first, actual = second, message = "the edge is unchanged on the next frame")
        }
}

private const val TOLERANCE: Float = 3f / 255f
private const val HALF_PX = 0.5f
private const val SUBPIXEL = 0.1f
private const val EXACT = 1e-4f
private const val ROUND_TRIP = 1e-3f
private const val AREA_TOLERANCE = 0.03f
private const val CORNER_PROBE_PX = 2f
private const val ZOOM_STEPS = 10
private const val PLAIN = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"/>"""
private const val MARKED =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
        """<rect x="20" y="25" width="40" height="5" fill="#ff0000"/></svg>"""

/** A 100.dp white canvas tagged `c` showing [svg] under [viewState] with [slots] declared over it. */
@Composable
private fun WhiteCanvas(
    svg: String,
    viewState: VektorViewState,
    slots: @Composable VektorSlotScope.() -> Unit = {},
) {
    Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "c").background(color = Color.White)) {
        Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState, slots = slots)
    }
}

/** One named change applied between captures. */
private class Step(
    val name: String,
    val apply: () -> Unit,
)

/** A run of covered pixels along one row: where it starts and ends, in fractional pixels. */
private data class Span(
    val start: Float,
    val end: Float,
)

/** Total coverage and its centroid, in pixels. */
private class Moments(
    val area: Float,
    val centroid: Point,
)

/**
 * The span of a solid shape crossing row [y], from the coverage sum (its length) and the
 * coverage-weighted mean column (its centre), so anti-aliased edges give fractional ends.
 */
private fun PixelMap.rowSpan(
    y: Int,
    coverage: (Color) -> Float,
): Span {
    var sum = 0f
    var weighted = 0f
    for (x in 0 until width) {
        val c = coverage(this[x, y])
        sum += c
        weighted += c * (x + 0.5f)
    }
    val centre = weighted / sum
    return Span(start = centre - sum / 2f, end = centre + sum / 2f)
}

/** The span of a solid shape crossing column [x]; see [rowSpan]. */
private fun PixelMap.columnSpan(
    x: Int,
    coverage: (Color) -> Float,
): Span {
    var sum = 0f
    var weighted = 0f
    for (y in 0 until height) {
        val c = coverage(this[x, y])
        sum += c
        weighted += c * (y + 0.5f)
    }
    val centre = weighted / sum
    return Span(start = centre - sum / 2f, end = centre + sum / 2f)
}

/** The measured bounds of an axis-aligned blue rectangle on white, crossed through the centre of [near]. */
private fun PixelMap.blueBounds(near: Rect): Rect {
    val horizontal = rowSpan(y = (near.y + near.height / 2f).toInt()) { color -> 1f - color.red }
    val vertical = columnSpan(x = (near.x + near.width / 2f).toInt()) { color -> 1f - color.red }
    return Rect(
        x = horizontal.start,
        y = vertical.start,
        width = horizontal.end - horizontal.start,
        height =
            vertical.end - vertical.start,
    )
}

private fun PixelMap.moments(coverage: (Color) -> Float): Moments {
    var sum = 0f
    var sumX = 0f
    var sumY = 0f
    for (y in 0 until height) {
        for (x in 0 until width) {
            val c = coverage(this[x, y])
            sum += c
            sumX += c * (x + 0.5f)
            sumY += c * (y + 0.5f)
        }
    }
    return Moments(area = sum, centroid = Point(x = sumX / sum, y = sumY / sum))
}

/** Blue coverage on white at screen [point]. */
private fun PixelMap.blueAt(point: Point): Float = 1f - this[point.x.toInt(), point.y.toInt()].red

/** This point moved [distance] px toward [target]; a negative distance moves away. */
private fun Point.toward(
    target: Point,
    distance: Float,
): Point {
    val dx = target.x - x
    val dy = target.y - y
    val length = hypot(x = dx, y = dy)
    return Point(x = x + dx / length * distance, y = y + dy / length * distance)
}

private fun assertClose(
    expected: Point,
    actual: Point,
    tolerance: Float,
    what: String,
) {
    assertTrue(
        actual = abs(x = expected.x - actual.x) <= tolerance && abs(x = expected.y - actual.y) <= tolerance,
        message = "$what: expected $expected, got $actual",
    )
}
