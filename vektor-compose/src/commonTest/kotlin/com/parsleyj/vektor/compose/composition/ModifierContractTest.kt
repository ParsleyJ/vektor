package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.document.paint.Color as VektorColor
import com.parsleyj.vektor.build.document

/**
 * The modifier-attachment contract across `Vektor`'s fast
 * (no-slot) and overlay (slotted) paths.
 *
 * `Vektor` selects its node tree on the INTERNAL, data-dependent
 * `hasSlots` flag: before the fix the caller `modifier` attached to a
 * bare `Canvas` on the no-slot path but to a `BoxWithConstraints` on the
 * slot path. Same inputs + same modifier therefore yielded two different
 * layout/measurement behaviours, picked by a detail the caller cannot
 * see. The fix wraps both in a single outer `Box(modifier)` so the
 * caller modifier always attaches to the same node.
 *
 * The discriminator used by [caller_modifier_attaches_to_same_node_regardless_of_hasSlots]
 * is `wrapContentSize()`: a bare `Canvas` reports ZERO intrinsic content
 * size, so `wrapContentSize` collapses the no-slot node to 0×0; a
 * `BoxWithConstraints` reports its (filling) content's size, so the slot
 * node measures to the parent's 200dp. Measured in a throwaway worktree
 * on both the pre-fix code and the planned Shape-A unify:
 *   • pre-fix : no-slot wrap = 0×0,     slot wrap = 200×200  (DIVERGE → RED)
 *   • unified : no-slot wrap = 200×200,  slot wrap = 200×200  (MATCH  → GREEN)
 * A pure `.size(120.dp).padding(20.dp)` bounds assertion does NOT diverge
 * (both report 120×120), so it cannot be the RED driver — `wrapContentSize`
 * is the load-bearing choice.
 *
 * The characterizations pin behaviour that must survive the refactor
 * (all GREEN before and after): both paths still render, and the no-slot
 * path adds no spurious recomposition at a stable mount. The stronger
 * no-recompose-ON-RESIZE guard is intentionally omitted: a resize- or
 * mutation-then-waitForIdle step is the documented Skiko never-idle hang
 * on this module (shared with SlotDispatchTest test 13) — calibration
 * confirmed even a single such step wedges the worker here. See the
 * note on [no_slot_path_adds_no_spurious_recomposition_at_mount].
 */
@OptIn(ExperimentalTestApi::class)
class ModifierContractTest {
    private val red = VektorColor.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)

    // The caller modifier attaches to the SAME node regardless of
    // `hasSlots`. With `wrapContentSize()` the tagged node measures to its
    // intrinsic content size; a bare Canvas (no-slot) has none (0×0) while
    // a BoxWithConstraints (slotted) fills the 200dp parent (200×200).
    // After the Box unify both wrap the same `fillMaxSize` content and
    // measure identically. The test asserts the no-slot bounds equal the
    // slotted bounds (both 200×200).
    @Test
    fun caller_modifier_attaches_to_same_node_regardless_of_hasSlots() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 200.dp)) {
                    Vektor(
                        document = oneShapeDoc(id = "target"),
                        modifier = Modifier.testTag(tag = "vektor").wrapContentSize(),
                    )
                }
            }
            waitForIdle()
            // The caller modifier attaches to a node that measures to the
            // parent's 200dp — identical to the slotted case below.
            onNodeWithTag(testTag = "vektor")
                .assertWidthIsEqualTo(expectedWidth = 200.dp)
                .assertHeightIsEqualTo(expectedHeight = 200.dp)
        }

    @Test
    fun caller_modifier_attaches_to_same_node_with_slots() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 200.dp)) {
                    Vektor(
                        document = oneShapeDoc(id = "target"),
                        modifier = Modifier.testTag(tag = "vektor").wrapContentSize(),
                    ) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                            Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                        }
                    }
                }
            }
            waitForIdle()
            // The slotted path measures to 200dp; this is the fixed
            // reference the no-slot case must match.
            onNodeWithTag(testTag = "vektor")
                .assertWidthIsEqualTo(expectedWidth = 200.dp)
                .assertHeightIsEqualTo(expectedHeight = 200.dp)
        }

    // Characterization (stay GREEN): both paths still RENDER. The no-slot
    // path paints the shape (centre pixel red); the slotted path overlays
    // its slot composable (testTag present). Pins the rendered output
    // across the refactor.
    @Test
    fun no_slot_path_still_paints_the_shape() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas").background(color = Color.White)) {
                    Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.fillMaxSize())
                }
            }
            waitForIdle()
            val px = onNodeWithTag(testTag = "canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(
                actual = c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f,
                message = "no-slot path paints the red rect at centre; got $c",
            )
        }

    @Test
    fun slot_path_still_overlays_its_content() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(
                        document = oneShapeDoc(id = "target"),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                            Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "slot").assertExists()
        }

    // Characterization (stay GREEN): the no-slot path adds no spurious
    // recomposition at a stable mount — a sibling composed alongside the
    // no-slot Vektor runs its body exactly once. This is the
    // guard against the unify accidentally wrapping the common no-slot path
    // in machinery that re-runs the surrounding content during the initial
    // layout/measure pass. The @Stable SideEffect counter must be 1.
    //
    // NOTE ON SCOPE: this asserts the STABLE-MOUNT invariant only, with no
    // post-mount state change. The stronger "no recompose on RESIZE" guard
    // (which would most directly reject an "always BoxWithConstraints" /
    // Shape-B unify) is intentionally NOT driven here: a resize- or
    // mutation-then-waitForIdle step is the documented Skiko never-idle
    // hang on this module (the spinner shared with SlotDispatchTest test 13) —
    // calibration in a worktree confirmed even a single such step wedges,
    // and the established-green VektorComposeTest mutation test wedges in
    // the same degraded worker. Choosing Shape A over Shape B for the
    // resize profile is the plan's GREEN responsibility (the plan mandates
    // Shape A and rejects Shape B explicitly); this test pins only what can
    // be asserted without the hang.
    @Test
    fun no_slot_path_adds_no_spurious_recomposition_at_mount() =
        runComposeUiTest {
            val sibling = ContractRecompositionCounter()
            setContent {
                Column {
                    Vektor(
                        document = oneShapeDoc(id = "target"),
                        modifier = Modifier.size(size = 100.dp),
                    )
                    ContractSibling(counter = sibling)
                }
            }
            waitForIdle()
            assertEquals(
                expected = 1,
                actual = sibling.count,
                message = "a stable no-slot mount composes the sibling exactly once; got ${sibling.count}",
            )
        }

    private fun oneShapeDoc(id: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(
                    x = 20f,
                    y = 30f,
                    width = 40f,
                    height = 40f,
                    style = Style(fill = Paint.Solid(color = red)),
                    id = id,
                )
            }
        }
}

/** Recomposition tally; `@Stable` so the holder stays skip-eligible. */
@Stable
private class ContractRecompositionCounter {
    var count: Int = 0
}

@Composable
private fun ContractSibling(counter: ContractRecompositionCounter) {
    SideEffect { counter.count++ }
    BasicText(text = "sibling")
}
