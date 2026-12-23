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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.InputTargetTap
import com.parsleyj.vektor.compose.LocalVektorInstrumentation
import com.parsleyj.vektor.compose.SlotClipping
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorInstrumentation
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.core.geometry.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Characterization of slot hit shapes, geometry queries and template tap routing across
 * geometry, clipping, slot-set and document changes. Each test pins today's behaviour.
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

    /** Switching a clipped slot to [SlotClipping.None] makes its clipped-away area tappable. */
    @Test
    fun clipping_none_drops_hit_shape() =
        runComposeUiTest {
            var clipping by mutableStateOf(SlotClipping.Template)
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = NARROW_CLIP, modifier = Modifier.fillMaxSize()) {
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
        }

    /** A clipped slot removed and re-added with the same key takes taps only inside its clip again. */
    @Test
    fun slot_removed_and_readded_keeps_clip() =
        runComposeUiTest {
            var present by mutableStateOf(value = true)
            var taps = 0
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(svg = NARROW_CLIP, modifier = Modifier.fillMaxSize()) {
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
            present = false
            waitForIdle()
            canvas.performTouchInput { click(at(30f, 50f)) }
            waitForIdle()
            assertEquals(0, taps, "a removed slot takes no tap")

            present = true
            waitForIdle()
            canvas.performTouchInput { click(at(70f, 50f)) }
            waitForIdle()
            assertEquals(0, taps, "the re-added slot's clipped-away part takes no tap")
            canvas.performTouchInput { click(at(30f, 50f)) }
            waitForIdle()
            assertEquals(1, taps, "the re-added slot takes taps inside its clip")
        }

    /** Every geometry query is `null` before the first layout. */
    @Test
    fun queries_null_before_first_layout() {
        val viewState = VektorViewState()
        assertNull(viewState.templateToScreen, "templateToScreen")
        assertNull(viewState.slotTransform("s"), "slotTransform")
        assertNull(viewState.slotBounds("s"), "slotBounds")
    }

    /**
     * After layout, the slot queries are `null` for an undeclared key and for a slot whose anchor
     * is not in the painted tree (it sits under `display="none"`).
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
                        Slot(key = "hidden", placement = SlotPlacement.Element("hidden")) {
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
     * With a slot declared, after a document change that moves an input target, a tap reaches it
     * at its new position and not at its old one.
     */
    @Test
    fun tap_routes_to_new_tree_with_slots() =
        runComposeUiTest {
            var svg by mutableStateOf(TARGET_LEFT)
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        svg = svg,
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
            assertTapFollowsTarget(changeDocument = { svg = TARGET_RIGHT }, targetTaps = targetTaps)
        }

    /** Without slots, after a document change that moves an input target, a tap reaches its new position. */
    @Test
    fun tap_routes_to_new_tree_without_slots() =
        runComposeUiTest {
            var svg by mutableStateOf(TARGET_LEFT)
            val targetTaps = ArrayList<InputTargetTap>()
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        svg = svg,
                        modifier = Modifier.fillMaxSize(),
                        inputTargets = setOf("t"),
                        onInputTarget = { tap -> targetTaps += tap },
                    )
                }
            }
            assertTapFollowsTarget(changeDocument = { svg = TARGET_RIGHT }, targetTaps = targetTaps)
        }
}

/** Taps the left target, swaps the document with [changeDocument], then taps both positions. */
@OptIn(ExperimentalTestApi::class)
private fun ComposeUiTest.assertTapFollowsTarget(
    changeDocument: () -> Unit,
    targetTaps: List<InputTargetTap>,
) {
    waitForIdle()
    val canvas = onNodeWithTag("canvas")
    canvas.performTouchInput { click(at(20f, 80f)) }
    waitForIdle()
    assertEquals(1, targetTaps.size, "the target at its first position takes the tap")

    changeDocument()
    waitForIdle()
    canvas.performTouchInput { click(at(20f, 80f)) }
    waitForIdle()
    assertEquals(1, targetTaps.size, "the target's old position takes no tap")
    canvas.performTouchInput { click(at(80f, 80f)) }
    waitForIdle()
    assertEquals(2, targetTaps.size, "the target's new position takes the tap")
    assertEquals(80f, targetTaps.last().position.x, 1f, "tap x in template units")
}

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

/** A shown rect, and a rect under a `display="none"` group that is not in the painted tree. */
private const val HIDDEN_ANCHOR: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="shown" x="10" y="10" width="30" height="30" fill="#888888"/>
  <g display="none"><rect id="hidden" x="60" y="60" width="30" height="30" fill="#888888"/></g>
</svg>"""

/** A slot rect at the top and an input-target circle at the bottom left. */
private const val TARGET_LEFT: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="s" x="10" y="10" width="30" height="30" fill="#888888"/>
  <circle id="t" cx="20" cy="80" r="10" fill="#ff0000"/>
</svg>"""

/** [TARGET_LEFT] with the circle moved to the bottom right. */
private const val TARGET_RIGHT: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">
  <rect id="s" x="10" y="10" width="30" height="30" fill="#888888"/>
  <circle id="t" cx="80" cy="80" r="10" fill="#ff0000"/>
</svg>"""
