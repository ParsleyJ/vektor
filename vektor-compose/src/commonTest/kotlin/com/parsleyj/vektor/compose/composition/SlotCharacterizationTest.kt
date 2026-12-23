package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.build.close
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.compose.InputTargetTap
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.internal.inbound.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.internal.inbound.VektorInstrumentation
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Characterization of slot hit shapes, geometry queries and template tap routing across
 * geometry, zoom, clipping, slot-set and document changes. Each test pins today's behaviour.
 *
 * Every document has a 100×100 viewBox over a 100.dp canvas, so touch positions are given in
 * viewBox units through [at].
 */
@OptIn(ExperimentalTestApi::class)
class SlotCharacterizationTest {
    /**
     * Moving a clipped slot's box rebuilds its hit shape: after the move the old area takes no
     * tap, the new area inside the clip does, and the new area outside the clip does not.
     */
    @Test
    fun hit_shape_follows_box_move() =
        runComposeUiTest {
            var moved by mutableStateOf(value = false)
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = LEFT_HALF_CLIP, modifier = Modifier.fillMaxSize()) {
                        Slot(
                            key = "s",
                            placement = SlotPlacement.Element("s"),
                            geometry = { movedGeometry(moved) },
                        ) {
                            Box(Modifier.fillMaxSize().clickable { taps++ })
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput { click(at(15f, 25f)) }
            waitForIdle()
            assertEquals(1, taps, "the box before the move takes the tap")

            moved = true
            waitForIdle()
            canvas.performTouchInput { click(at(15f, 25f)) }
            waitForIdle()
            assertEquals(1, taps, "the old area no longer takes taps")
            canvas.performTouchInput { click(at(60f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "the moved box's part outside the clip takes no tap")
            canvas.performTouchInput { click(at(40f, 50f)) }
            waitForIdle()
            assertEquals(2, taps, "the moved box's part inside the clip takes the tap")
        }

    /** Zooming a clipped slot rebuilds its hit shape at the slot's new pixel size. */
    @Test
    fun hit_shape_follows_zoom() =
        runComposeUiTest {
            val viewState = VektorViewState()
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = NARROW_CLIP, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        Slot(key = "s", placement = SlotPlacement.Element("s")) {
                            Box(Modifier.fillMaxSize().clickable { taps++ })
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput { click(at(45f, 40f)) }
            waitForIdle()
            assertEquals(1, taps, "before the zoom, the part inside the clip takes the tap")

            viewState.viewTransform = Affine.scale(1.5f, 1.5f)
            waitForIdle()
            canvas.performTouchInput { click(at(90f, 60f)) }
            waitForIdle()
            assertEquals(1, taps, "zoomed, the clipped-away part takes no tap")
            canvas.performTouchInput { click(at(67.5f, 60f)) }
            waitForIdle()
            assertEquals(2, taps, "zoomed, the same point inside the clip takes the tap")
        }

    /** Replacing the document so the ancestor clip shrinks rebuilds the kept slot's hit shape. */
    @Test
    fun hit_shape_follows_clip_chain_change() =
        runComposeUiTest {
            var svg by mutableStateOf(WIDE_CLIP)
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = svg, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "s", placement = SlotPlacement.Element("s")) {
                            Box(Modifier.fillMaxSize().clickable { taps++ })
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "under the wide clip the right part takes the tap")

            svg = NARROW_CLIP
            waitForIdle()
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "the newly clipped-away right part takes no tap")
            canvas.performTouchInput { click(at(30f, 50f)) }
            waitForIdle()
            assertEquals(2, taps, "the part still inside the clip takes the tap")
        }

    /**
     * Switching a clipped slot to [SlotClipping.None] makes its clipped-away area tappable, also
     * when a filter keeps the clip on the slot's painting.
     */
    @Test
    fun clipping_none_drops_hit_shape() =
        runComposeUiTest {
            var svg by mutableStateOf(NARROW_CLIP)
            var clipping by mutableStateOf(SlotClipping.Template)
            var taps = 0
            val issues = ArrayList<SvgIssue>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = svg, modifier = Modifier.fillMaxSize(), onIssue = { issue -> issues += issue }) {
                        Slot(key = "s", placement = SlotPlacement.Element("s"), clipping = clipping) {
                            Box(Modifier.fillMaxSize().clickable { taps++ })
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(0, taps, "clipped: the clipped-away part takes no tap")

            clipping = SlotClipping.None
            waitForIdle()
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "unclipped: the whole box takes the tap")

            clipping = SlotClipping.Template
            waitForIdle()
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "clipped again: the clipped-away part takes no tap")

            svg = UNLIFTABLE_CLIP
            waitForIdle()
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "clipped under a filter: the clipped-away part takes no tap")

            clipping = SlotClipping.None
            waitForIdle()
            assertTrue(issues.any { issue -> "filter encloses" in issue.message }, "the clip stays; got $issues")
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(2, taps, "unclipped under a filter: the whole box takes the tap")
        }

    /**
     * A clipped slot removed and re-added with the same key takes taps only inside its clip again,
     * and has bounds only while it is declared. The re-added slot has a new marker, so its hit
     * shape is built from scratch: forgetting the removed slot's shape only frees memory, and no
     * test here can observe it.
     */
    @Test
    fun slot_removed_and_readded_keeps_clip() =
        runComposeUiTest {
            val viewState = VektorViewState()
            var present by mutableStateOf(value = true)
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = NARROW_CLIP, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        if (present) {
                            Slot(key = "s", placement = SlotPlacement.Element("s")) {
                                Box(Modifier.fillMaxSize().clickable { taps++ })
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas")
            assertNotNull(viewState.slotBounds("s"), "the declared slot has bounds")

            present = false
            waitForIdle()
            assertNull(viewState.slotBounds("s"), "a removed slot has no bounds")
            canvas.performTouchInput { click(at(30f, 50f)) }
            waitForIdle()
            assertEquals(0, taps, "a removed slot takes no tap")

            present = true
            waitForIdle()
            assertNotNull(viewState.slotBounds("s"), "the re-added slot has bounds")
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(0, taps, "the re-added slot's clipped-away part takes no tap")
            canvas.performTouchInput { click(at(30f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "the re-added slot takes taps inside its clip")
        }

    /**
     * Every geometry query is `null` before the first layout. The slot queries stay `null` for
     * slot content that asks while the first layout measures it: the splice is published by then,
     * the content fit is not.
     */
    @Test
    fun queries_null_before_first_layout() =
        runComposeUiTest {
            val viewState = VektorViewState()
            assertNull(viewState.templateToScreen, "templateToScreen")
            assertNull(viewState.templateToScreen(Point(1f, 1f)), "templateToScreen(point)")
            assertNull(viewState.screenToTemplate(Point(1f, 1f)), "screenToTemplate(point)")
            assertNull(viewState.slotTransform("s"), "slotTransform")
            assertNull(viewState.slotBounds("s"), "slotBounds")

            val boundsWhileMeasured = ArrayList<Rect?>()
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = WIDE_CLIP, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        Slot(key = "s", placement = SlotPlacement.Element("s")) {
                            Layout(content = {}) { _, constraints ->
                                boundsWhileMeasured += viewState.slotBounds("s")
                                layout(constraints.maxWidth, constraints.maxHeight) {}
                            }
                        }
                    }
                }
            }
            waitForIdle()
            assertNull(boundsWhileMeasured.first(), "slotBounds, asked while the first layout measures the slot")
            assertNotNull(viewState.slotBounds("s"), "slotBounds after layout")
        }

    /**
     * After layout, the slot queries are `null` for an undeclared key and for a slot whose anchor
     * is missing: under `display="none"`, so not in the painted tree, or naming no element. Both
     * have an explicit geometry, so only the anchor keeps them from having bounds.
     */
    @Test
    fun queries_null_for_undeclared_and_missing_anchor() =
        runComposeUiTest {
            val viewState = VektorViewState()
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(svg = HIDDEN_ANCHOR, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                        Slot(key = "shown", placement = SlotPlacement.Element("shown")) {
                            Box(Modifier.fillMaxSize())
                        }
                        Slot(
                            key = "hidden",
                            placement = SlotPlacement.Element("hidden"),
                            geometry = { SlotGeometry(MOVED_BOX) },
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                        Slot(
                            key = "unknown",
                            placement = SlotPlacement.Element("no-such-id"),
                            geometry = { SlotGeometry(MOVED_BOX) },
                        ) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            waitForIdle()
            assertNotNull(viewState.templateToScreen, "templateToScreen after layout")
            assertNotNull(viewState.slotBounds("shown"), "the placed slot has bounds")
            assertNull(viewState.slotTransform("undeclared"), "slotTransform, undeclared key")
            assertNull(viewState.slotBounds("undeclared"), "slotBounds, undeclared key")
            assertNull(viewState.slotTransform("hidden"), "slotTransform, anchor under display=none")
            assertNull(viewState.slotBounds("hidden"), "slotBounds, anchor under display=none")
            assertNull(viewState.slotTransform("unknown"), "slotTransform, anchor naming no element")
            assertNull(viewState.slotBounds("unknown"), "slotBounds, anchor naming no element")
        }

    /** A geometry-only change moves [VektorViewState.slotBounds] without re-running the splice. */
    @Test
    fun geometry_change_moves_bounds_without_splice() =
        runComposeUiTest {
            var moved by mutableStateOf(value = false)
            val viewState = VektorViewState()
            val instrumentation = VektorInstrumentation()
            setContent {
                CompositionLocalProvider(LocalVektorInstrumentation provides instrumentation) {
                    Box(Modifier.size(100.dp)) {
                        Vektor(svg = LEFT_HALF_CLIP, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                            Slot(
                                key = "s",
                                placement = SlotPlacement.Element("s"),
                                geometry = { movedGeometry(moved) },
                            ) {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val before = viewState.slotBounds("s").let(::assertNotNull)
            val splices = instrumentation.splices

            moved = true
            waitForIdle()
            val after = viewState.slotBounds("s").let(::assertNotNull)
            assertNotEquals(before, after, "the bounds follow the new geometry")
            val pxPerUnit: Float = density.density
            assertEquals(MOVED_BOX.x, after.x / pxPerUnit, 0.5f, "moved x in template units")
            assertEquals(MOVED_BOX.width, after.width / pxPerUnit, 0.5f, "moved width in template units")
            assertEquals(splices, instrumentation.splices, "a geometry-only change does not re-splice")
        }

    /**
     * With a slot declared, a tap reaches an input target at its new position and not at its old
     * one, after a new document moves it and after an in-place edit reshapes it. The edit keeps
     * the target's node id and bounds, so its tap box survives and only the tree it reads changes.
     */
    @Test
    fun tap_routes_to_new_tree_with_slots() =
        runComposeUiTest {
            var document by mutableStateOf(VektorParser.parse(TARGET_LEFT).doc)
            val moved = VektorParser.parse(TARGET_RIGHT).doc
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = document,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf("t"),
                        onInputTarget = { tap -> targetTaps += tap },
                    ) {
                        Slot(key = "s", placement = SlotPlacement.Element("s")) {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            assertTapFollowsTarget(LEFT_TARGET_POINT, RIGHT_TARGET_POINT, targetTaps) { document = moved }
            assertTapFollowsTarget(RIGHT_TARGET_POINT, FLIPPED_TARGET_POINT, targetTaps) {
                document = document.withFlippedTarget()
            }
        }

    /** [tap_routes_to_new_tree_with_slots] without slots. */
    @Test
    fun tap_routes_to_new_tree_without_slots() =
        runComposeUiTest {
            var document by mutableStateOf(VektorParser.parse(TARGET_LEFT).doc)
            val moved = VektorParser.parse(TARGET_RIGHT).doc
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = document,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf("t"),
                        onInputTarget = { tap -> targetTaps += tap },
                    )
                }
            }
            assertTapFollowsTarget(LEFT_TARGET_POINT, RIGHT_TARGET_POINT, targetTaps) { document = moved }
            assertTapFollowsTarget(RIGHT_TARGET_POINT, FLIPPED_TARGET_POINT, targetTaps) {
                document = document.withFlippedTarget()
            }
        }
}

/** Taps the target at [from], runs [changeDocument], then taps [from] and the target's new point [to]. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.assertTapFollowsTarget(
    from: Point,
    to: Point,
    targetTaps: List<InputTargetTap>,
    changeDocument: () -> Unit,
) {
    waitForIdle()
    val before = targetTaps.size
    val canvas = onNodeWithTag("canvas")
    canvas.performTouchInput { click(at(from.x, from.y)) }
    waitForIdle()
    assertEquals(before + 1, targetTaps.size, "before the change, the target takes the tap at its first point")

    changeDocument()
    waitForIdle()
    canvas.performTouchInput { click(at(from.x, from.y)) }
    waitForIdle()
    assertEquals(before + 1, targetTaps.size, "after the change, the target's old point takes no tap")
    canvas.performTouchInput { click(at(to.x, to.y)) }
    waitForIdle()
    assertEquals(before + 2, targetTaps.size, "after the change, the target's new point takes the tap")
    assertEquals(to.x, targetTaps.last().position.x, 1f, "tap x in template units")
}

/** [TARGET_RIGHT]'s document with its target edited to the other half of the same square. */
private fun SvgDocument.withFlippedTarget(): SvgDocument =
    set(
        getElementById("t").let(::assertNotNull).nodeId,
        SvgPath.D,
        Build
            .path {
                moveTo(70f, 70f)
                lineTo(70f, 90f)
                lineTo(90f, 90f)
                close()
            }.d,
    )

/** [MOVED_BOX] once [moved], else the element's own box. */
private fun movedGeometry(moved: Boolean): SlotGeometry? =
    if (moved) {
        SlotGeometry(MOVED_BOX)
    } else {
        null
    }

/** A point in viewBox units on the 100×100-viewBox test canvas. */
private fun TouchInjectionScope.at(
    x: Float,
    y: Float,
): Offset = Offset(width * x / 100f, height * y / 100f)

/** The box a moved slot takes: it straddles the clip edge at x = 50. */
private val MOVED_BOX: Rect = Rect(30f, 30f, 40f, 40f)

/** A point in [TARGET_LEFT]'s target. */
private val LEFT_TARGET_POINT: Point = Point(25f, 75f)

/** A point in [TARGET_RIGHT]'s target, outside the flipped one. */
private val RIGHT_TARGET_POINT: Point = Point(85f, 75f)

/** A point in the target of [withFlippedTarget], outside [TARGET_RIGHT]'s. */
private val FLIPPED_TARGET_POINT: Point = Point(75f, 85f)

/** A 10..40 square slot rect under a clip that keeps the left half of the canvas. */
private const val LEFT_HALF_CLIP: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="left"><rect x="0" y="0" width="50" height="100"/></clipPath>
  <g clip-path="url(#left)">
    <rect id="s" x="10" y="10" width="30" height="30" fill="#888888"/>
  </g>
</svg>"""

/** A 20..80 slot rect under a clip that covers the whole canvas. */
private const val WIDE_CLIP: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="c"><rect x="0" y="0" width="100" height="100"/></clipPath>
  <g clip-path="url(#c)">
    <rect id="s" x="20" y="20" width="60" height="60" fill="#888888"/>
  </g>
</svg>"""

/** [WIDE_CLIP] with the clip narrowed to the left half of the canvas. */
private const val NARROW_CLIP: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="c"><rect x="0" y="0" width="50" height="100"/></clipPath>
  <g clip-path="url(#c)">
    <rect id="s" x="20" y="20" width="60" height="60" fill="#888888"/>
  </g>
</svg>"""

/** [NARROW_CLIP] with a filter and a sibling on the clipped group, so an unclipped slot cannot escape the clip. */
private const val UNLIFTABLE_CLIP: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <clipPath id="c"><rect x="0" y="0" width="50" height="100"/></clipPath>
  <filter id="blur"><feGaussianBlur stdDeviation="1"/></filter>
  <g clip-path="url(#c)" filter="url(#blur)">
    <rect x="0" y="0" width="10" height="10" fill="#00ff00"/>
    <rect id="s" x="20" y="20" width="60" height="60" fill="#888888"/>
  </g>
</svg>"""

/** A shown rect, and a rect under a `display="none"` group that is not in the painted tree. */
private const val HIDDEN_ANCHOR: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="shown" x="10" y="10" width="30" height="30" fill="#888888"/>
  <g display="none"><rect id="hidden" x="60" y="60" width="30" height="30" fill="#888888"/></g>
</svg>"""

/** A slot rect at the top and an input-target triangle at the bottom left, the upper right half of its square. */
private const val TARGET_LEFT: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="s" x="10" y="10" width="30" height="30" fill="#888888"/>
  <path id="t" d="M10 70 H30 V90 Z" fill="#ff0000"/>
</svg>"""

/** [TARGET_LEFT] with the triangle moved to the bottom right. */
private const val TARGET_RIGHT: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="s" x="10" y="10" width="30" height="30" fill="#888888"/>
  <path id="t" d="M70 70 H90 V90 Z" fill="#ff0000"/>
</svg>"""
