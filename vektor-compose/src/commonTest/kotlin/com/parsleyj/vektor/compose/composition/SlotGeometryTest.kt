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
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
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
     * R12: the content is measured at the box's on-screen pixel size — box × fit × ancestor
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
                Box(Modifier.size(150.dp).onSizeChanged { canvas = it }) {
                    Vektor(svg = svg, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        Slot(key = "plain", placement = SlotPlacement.Element("plain")) {
                            Box(Modifier.fillMaxSize().onSizeChanged { plain = it })
                        }
                        Slot(key = "scaled", placement = SlotPlacement.Element("scaled")) {
                            Box(Modifier.fillMaxSize().onSizeChanged { scaledAncestor = it })
                        }
                        Slot(
                            key = "own",
                            placement = SlotPlacement.Element("own"),
                            geometry = { SlotGeometry(Rect(5f, 60f, 30f, 17f), scaleX = 3f, scaleY = 0.5f) },
                        ) {
                            Box(Modifier.fillMaxSize().onSizeChanged { ownScale = it })
                        }
                    }
                }
            }
            for (zoom in listOf(1f, 2.5f)) {
                viewState.viewTransform = Affine.scale(zoom, zoom)
                waitForIdle()
                val pxPerUnit = canvas.width / 100f * zoom
                val expected = IntSize((30 * pxPerUnit).roundToInt(), (17 * pxPerUnit).roundToInt())
                assertEquals(expected, plain, "plain element box in on-screen px at zoom $zoom")
                assertEquals(
                    IntSize((20 * pxPerUnit).roundToInt(), (14 * pxPerUnit).roundToInt()),
                    scaledAncestor,
                    "an ancestor scale(2) doubles the on-screen size at zoom $zoom",
                )
                assertEquals(expected, ownScale, "the slot's own scale is visual and leaves the constraints alone at zoom $zoom")
            }
        }

    /**
     * R11: a slot inside a translated and rotated group, in a 50×50 viewBox, paints exactly
     * where `slotTransform` maps its box: the transform is fit · group · box, the content's
     * coverage centroid and area match the mapped quad, and each corner is sharp to a pixel.
     */
    @Test
    fun nested_group_transforms_and_viewbox_apply() =
        runComposeUiTest {
            val viewState = VektorViewState()
            val svg =
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">""" +
                    """<g transform="translate(20 8) rotate(30)"><rect id="photo" width="20" height="12" fill="red"/></g></svg>"""
            setContent {
                WhiteCanvas(svg, viewState) {
                    Slot("photo", SlotPlacement.Element("photo")) { Fill(SlotBlue) }
                }
            }
            waitForIdle()
            val transform = viewState.slotTransform("photo").let(::assertNotNull)
            val fit = viewState.templateToScreen.let(::assertNotNull)
            val expected = fit * Affine.translate(20f, 8f) * Affine.rotate(30f * PI.toFloat() / 180f)
            for (corner in listOf(Point(0f, 0f), Point(20f, 0f), Point(20f, 12f), Point(0f, 12f))) {
                assertClose(expected.apply(corner), transform.apply(corner), HALF_PX, "box corner $corner")
            }
            val px = pixels("c")
            val coverage = px.moments { color -> 1f - color.red }
            val area = abs(transform.a * transform.d - transform.b * transform.c) * 20f * 12f
            assertTrue(abs(coverage.area - area) <= area * AREA_TOLERANCE, "covered ${coverage.area} px² vs quad $area px²")
            assertClose(transform.apply(Point(10f, 6f)), coverage.centroid, HALF_PX, "coverage centroid")
            val centre = transform.apply(Point(10f, 6f))
            for (corner in listOf(Point(0f, 0f), Point(20f, 0f), Point(20f, 12f), Point(0f, 12f))) {
                val screen = transform.apply(corner)
                assertTrue(px.blueAt(screen.toward(centre, CORNER_PROBE_PX)) > 0.9f, "inside corner $corner")
                assertTrue(px.blueAt(screen.toward(centre, -CORNER_PROBE_PX)) < 0.1f, "outside corner $corner")
            }
        }

    /**
     * R13: `slotBounds` equals the pixel bounds of opaque content within 0.5 px after a move, a
     * rotation and a zoom with pan.
     */
    @Test
    fun slot_bounds_and_transform_match_pixels() =
        runComposeUiTest {
            val viewState = VektorViewState()
            var geometry by mutableStateOf(SlotGeometry(Rect(10f, 20f, 40f, 20f)))
            setContent {
                WhiteCanvas(PLAIN, viewState) {
                    Slot("s", SlotPlacement.Top, geometry = { geometry }) { Fill(SlotBlue) }
                }
            }
            waitForIdle()
            val steps =
                listOf(
                    Step("move") { geometry = SlotGeometry(Rect(30.3f, 20f, 40f, 20f)) },
                    Step("rotation") { geometry = SlotGeometry(Rect(30.3f, 20f, 40f, 20f), rotationDegrees = 90f) },
                    Step("zoom") { viewState.viewTransform = Affine.translate(-10f, -5f) * Affine.scale(1.5f, 1.5f) },
                )
            for (step in steps) {
                val name = step.name
                step.apply()
                waitForIdle()
                val bounds = viewState.slotBounds("s").let(::assertNotNull)
                val measured = pixels("c").blueBounds(bounds)
                assertClose(Point(bounds.x, bounds.y), Point(measured.x, measured.y), HALF_PX, "$name: top-left")
                assertClose(Point(bounds.right, bounds.bottom), Point(measured.right, measured.bottom), HALF_PX, "$name: bottom-right")
            }
        }

    /**
     * R14: screen → template → screen is the identity within 1e-3 under a zoom and pan, a
     * template point maps onto its element's pixels, and a singular view maps nothing back.
     */
    @Test
    fun point_mapping_round_trips() =
        runComposeUiTest {
            val viewState = VektorViewState()
            val svg =
                """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">""" +
                    """<rect x="60" y="60" width="10" height="10" fill="#ff0000"/></svg>"""
            setContent { WhiteCanvas(svg, viewState) }
            waitForIdle()
            viewState.viewTransform = Affine.translate(-30f, -20f) * Affine.scale(1.3f, 1.3f)
            waitForIdle()
            for (screen in listOf(Point(0f, 0f), Point(13.7f, 81.2f), Point(99f, 2.5f))) {
                val template = viewState.screenToTemplate(screen).let(::assertNotNull)
                assertClose(screen, viewState.templateToScreen(template).let(::assertNotNull), ROUND_TRIP, "round trip of $screen")
            }
            val onMark = viewState.templateToScreen(Point(65f, 65f)).let(::assertNotNull)
            val color = pixels("c")[onMark.x.toInt(), onMark.y.toInt()]
            assertTrue(channelDelta(color, Color.Red) <= TOLERANCE, "the mark's centre maps onto red, got $color")
            viewState.viewTransform = Affine.scale(0f, 0f)
            assertNull(viewState.screenToTemplate(Point(1f, 1f)), "a singular view maps nothing back")
        }

    /**
     * R15, AC7: at each of 10 zoom and pan steps, one per frame, the slot content's edges sit on
     * the same pixel columns as a template mark sharing them, and `slotBounds` is within 0.5 px.
     */
    @Test
    fun zoom_pan_keeps_content_aligned() =
        runComposeUiTest {
            val viewState = VektorViewState()
            mainClock.autoAdvance = false
            setContent {
                WhiteCanvas(MARKED, viewState) {
                    Slot("s", SlotPlacement.Top, geometry = { SlotGeometry(Rect(20f, 35f, 40f, 25f)) }) { Fill(SlotBlue) }
                }
            }
            mainClock.advanceTimeByFrame()
            val pxPerUnit = pixels("c").width / 100f
            val centre = 40f * pxPerUnit
            for (step in 1..ZOOM_STEPS) {
                val zoom = 1f + step * 0.09f
                viewState.viewTransform =
                    Affine.translate(centre + step * 0.7f * pxPerUnit, centre - step * 0.4f * pxPerUnit) *
                    Affine.scale(zoom, zoom) *
                    Affine.translate(-centre, -centre)
                mainClock.advanceTimeByFrame()
                val px = pixels("c")
                val markRow =
                    viewState
                        .templateToScreen(Point(40f, 27.5f))
                        .let(::assertNotNull)
                        .y
                        .toInt()
                val slotRow =
                    viewState
                        .templateToScreen(Point(40f, 47.5f))
                        .let(::assertNotNull)
                        .y
                        .toInt()
                val mark = px.rowSpan(markRow) { color -> 1f - color.green }
                val content = px.rowSpan(slotRow) { color -> 1f - color.red }
                assertTrue(abs(mark.start - content.start) <= HALF_PX, "step $step: left edges ${mark.start} vs ${content.start}")
                assertTrue(abs(mark.end - content.end) <= HALF_PX, "step $step: right edges ${mark.end} vs ${content.end}")
                val bounds = viewState.slotBounds("s").let(::assertNotNull)
                assertTrue(abs(bounds.x - content.start) <= HALF_PX, "step $step: slotBounds left ${bounds.x} vs ${content.start}")
                assertTrue(abs(bounds.right - content.end) <= HALF_PX, "step $step: slotBounds right ${bounds.right} vs ${content.end}")
            }
        }

    /**
     * R16: a box at x = 10.25 is not rounded: the queries return the exact float position, the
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
                WhiteCanvas(PLAIN, viewState) {
                    Slot(
                        "s",
                        SlotPlacement.Top,
                        geometry = { SlotGeometry(Rect(10.25f, 20f, 30f, 30f)) },
                        clipping = SlotClipping.None,
                    ) { Fill(SlotBlue) }
                }
            }
            mainClock.advanceTimeByFrame()
            val edge = viewState.templateToScreen(Point(10.25f, 20f)).let(::assertNotNull)
            val bounds = viewState.slotBounds("s").let(::assertNotNull)
            assertClose(edge, Point(bounds.x, bounds.y), EXACT, "slotBounds origin")
            val row =
                viewState
                    .templateToScreen(Point(25f, 35f))
                    .let(::assertNotNull)
                    .y
                    .toInt()
            val first = pixels("c").rowSpan(row) { color -> 1f - color.red }
            assertTrue(abs(first.start - edge.x) <= SUBPIXEL, "painted edge ${first.start} vs ${edge.x}")
            mainClock.advanceTimeByFrame()
            val second = pixels("c").rowSpan(row) { color -> 1f - color.red }
            assertEquals(first, second, "the edge is unchanged on the next frame")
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
    Box(Modifier.size(100.dp).testTag("c").background(Color.White)) {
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
    return Span(centre - sum / 2f, centre + sum / 2f)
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
    return Span(centre - sum / 2f, centre + sum / 2f)
}

/** The measured bounds of an axis-aligned blue rectangle on white, crossed through the centre of [near]. */
private fun PixelMap.blueBounds(near: Rect): Rect {
    val horizontal = rowSpan((near.y + near.height / 2f).toInt()) { color -> 1f - color.red }
    val vertical = columnSpan((near.x + near.width / 2f).toInt()) { color -> 1f - color.red }
    return Rect(horizontal.start, vertical.start, horizontal.end - horizontal.start, vertical.end - vertical.start)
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
    return Moments(sum, Point(sumX / sum, sumY / sum))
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
    val length = hypot(dx, dy)
    return Point(x + dx / length * distance, y + dy / length * distance)
}

private fun assertClose(
    expected: Point,
    actual: Point,
    tolerance: Float,
    what: String,
) {
    assertTrue(abs(expected.x - actual.x) <= tolerance && abs(expected.y - actual.y) <= tolerance, "$what: expected $expected, got $actual")
}
