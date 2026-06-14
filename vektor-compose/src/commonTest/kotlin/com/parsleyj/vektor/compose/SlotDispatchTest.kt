package com.parsleyj.vektor.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.core.Color as VektorColor

/**
 * Compose UI verification for slot dispatch. Each test mounts
 * `Vektor` with a `slotResolver` and asserts on the live composition —
 * placement, replacement, the recomposition-skip hard gate, SlotInfo
 * correctness, nesting, pointer input, and clip-to-bounds.
 *
 * The viewBox is 100×100 over a 100.dp canvas throughout, so one viewBox
 * unit maps to one dp regardless of the test density (the viewBox→pixel
 * fit and the dp→pixel density cancel) — position assertions are in dp.
 * Pixel tests capture the canvas tag and sample by fraction of the
 * captured bitmap, so they too are density-agnostic. Desktop/JVM is the
 * hard gate; the same sources compile and run on the other Compose MP
 * targets where a UI-test runner exists.
 */
@OptIn(ExperimentalTestApi::class)
class SlotDispatchTest {
    private val red = VektorColor.Resolved(1f, 0f, 0f, 1f)

    private fun oneShapeDoc(id: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f, style = Style(fill = Paint.Solid(red)), id = id)
            }
        }

    // 1 — the slot lands where its source node sits.
    @Test
    fun slot_renders_at_matched_node_position() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = remember { tagSlot("target", "slot") },
                    )
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas").getUnclippedBoundsInRoot()
            val slot = onNodeWithTag("slot").getUnclippedBoundsInRoot()
            assertEquals(20f, (slot.left - canvas.left).value, 2f, "slot left ≈ node x")
            assertEquals(30f, (slot.top - canvas.top).value, 2f, "slot top ≈ node y")
            assertEquals(40f, (slot.right - slot.left).value, 2f, "slot width ≈ node width")
            assertEquals(40f, (slot.bottom - slot.top).value, 2f, "slot height ≈ node height")
        }

    // 2 — a null resolver leaves the node on the canvas; no slot composes.
    @Test
    fun null_resolver_emits_no_slot() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = { null },
                    )
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertDoesNotExist()
        }

    // 3 — the slot REPLACES the node (the underlying shape is not drawn).
    @Test
    fun slot_replaces_the_underlying_shape() {
        // Baseline: with no slot the red rect paints at the centre.
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize())
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f, "baseline: rect paints red; got $c")
        }
        // With an EMPTY slot the same centre is background — the rect was replaced.
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(
                        document = oneShapeDoc("target"),
                        modifier = Modifier.fillMaxSize(),
                        slotResolver = remember { emptySlot("target") },
                    )
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green > 0.8f && c.blue > 0.8f, "slotted: centre is background, not red; got $c")
        }
    }

    // 4 — HARD GATE: mutating an unrelated sibling does not recompose the slot.
    @Test
    fun unrelated_mutation_does_not_recompose_the_slot() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val otherId = doc.root.children[1].nodeId
            val docState = mutableStateOf(doc)
            val counter = SlotRecompositionCounter()

            setContent {
                val resolver = remember { countingSlot("slot", counter) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, counter.count, "slot composes exactly once at mount")

            repeat(5) { i ->
                docState.value = docState.value.set(otherId, SvgCircle.R, 11f + i)
                waitForIdle()
            }
            assertEquals(1, counter.count, "unrelated sibling mutation must NOT recompose the slot")
        }

    // 5 — mutating the slot's OWN node does recompose it.
    @Test
    fun own_node_mutation_recomposes_the_slot() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val slottedId = doc.root.children[0].nodeId
            val docState = mutableStateOf(doc)
            val counter = SlotRecompositionCounter()

            setContent {
                val resolver = remember { countingSlot("slot", counter) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, counter.count, "slot composes once at mount")

            docState.value = docState.value.set(slottedId, SvgCircle.R, 15f)
            waitForIdle()
            assertTrue(counter.count > 1, "mutating the slot's own node recomposes it; got ${counter.count}")
        }

    // 6 — the slot composable receives the node's bounds in its SlotInfo.
    @Test
    fun slot_receives_correct_bounds() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        rect(x = 10f, y = 10f, width = 40f, height = 30f, id = "target")
                    }
                }
            setContent {
                Vektor(
                    document = doc,
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { boundsLabelSlot("target") },
                )
            }
            waitForIdle()
            onNodeWithText("40x30").assertExists()
        }

    // 7 — a nested Vektor (with its own slot) composes inside the outer slot.
    @Test
    fun nested_vektor_inside_a_slot() =
        runComposeUiTest {
            val inner = oneShapeDoc("inner-target")
            val outer = oneShapeDoc("outer-target")
            setContent {
                val innerResolver = remember { tagSlot("inner-target", "inner") }
                val outerResolver =
                    remember {
                        resolverFor("outer-target") { _ ->
                            Vektor(inner, Modifier.fillMaxSize(), slotResolver = innerResolver)
                        }
                    }
                Box(Modifier.size(100.dp)) {
                    Vektor(outer, Modifier.fillMaxSize(), slotResolver = outerResolver)
                }
            }
            waitForIdle()
            onNodeWithTag("inner").assertExists()
        }

    // 8 — pointer input reaches the slot composable.
    @Test
    fun pointer_input_flows_to_the_slot() =
        runComposeUiTest {
            var clicked by mutableStateOf(false)
            setContent {
                val resolver =
                    remember {
                        resolverFor("target") { _ ->
                            Box(Modifier.fillMaxSize().testTag("btn").clickable { clicked = true })
                        }
                    }
                Vektor(oneShapeDoc("target"), Modifier.size(100.dp), slotResolver = resolver)
            }
            waitForIdle()
            onNodeWithTag("btn").performClick()
            waitForIdle()
            assertTrue(clicked, "clicking the slot fired its onClick")
        }

    // 10 — SINGLE RESOLUTION (issue #45, acceptance #1/#2): at a stable
    // mount the resolver's returned content composes exactly ONCE per slot.
    // Characterization pin for the "resolve once / no dual lookup" structure
    // — the content is materialized a single time, not twice (once for the
    // projection match and again in the overlay loop). It must stay true
    // after content moves into the collectSlots walk.
    @Test
    fun slot_content_materialized_once_at_mount() =
        runComposeUiTest {
            val compositions = SlotRecompositionCounter()
            setContent {
                Vektor(
                    document = oneShapeDoc("target"),
                    modifier = Modifier.size(100.dp),
                    slotResolver = remember { countingSlot("target", compositions) },
                )
            }
            waitForIdle()
            assertEquals(1, compositions.count, "slot content composes exactly once at a stable mount")
        }

    // 11 — SINGLE RESOLUTION, NO DOUBLE MATERIALIZATION across an unrelated
    // mutation (issue #45, acceptance #1/#2 + the #4 skip contract): when an
    // unrelated sibling re-projects (new canvasTree), the slot's content is
    // still materialized exactly once — the overlay loop only PLACES the
    // single resolved content, it does not compose it twice. Pairs with #4:
    // #4 pins "no recompose on unrelated mutation"; this pins that even when
    // a re-projection DOES occur the content is not double-materialized.
    @Test
    fun slot_content_not_double_materialized_across_unrelated_mutation() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val otherId = doc.root.children[1].nodeId
            val docState = mutableStateOf(doc)
            val compositions = SlotRecompositionCounter()
            setContent {
                val resolver = remember { countingSlot("slot", compositions) }
                Vektor(
                    document = docState.value,
                    modifier = Modifier.size(100.dp),
                    slotResolver = resolver,
                )
            }
            waitForIdle()
            assertEquals(1, compositions.count, "slot content materializes once at mount")

            docState.value = docState.value.set(otherId, SvgCircle.R, 15f)
            waitForIdle()
            assertEquals(
                1,
                compositions.count,
                "an unrelated mutation must not re-materialize (double-resolve) the slot's content",
            )
        }

    // 9 — the slot clips to the node bounds by default.
    @Test
    fun slot_clips_to_bounds_by_default() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        rect(x = 40f, y = 40f, width = 20f, height = 20f, id = "target")
                    }
                }
            setContent {
                val resolver =
                    remember {
                        resolverFor("target") { _ ->
                            Box(Modifier.requiredSize(1000.dp).background(Color.Red))
                        }
                    }
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(doc, Modifier.fillMaxSize(), slotResolver = resolver)
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            // Inside the node bounds (centre) the oversized red box shows; far
            // outside (a corner) it must be clipped away, leaving background.
            val centre = px[px.width / 2, px.height / 2]
            val corner = px[px.width / 20, px.height / 20]
            assertTrue(centre.red > 0.8f && centre.green < 0.3f, "slot content fills its bounds; got $centre")
            assertTrue(
                corner.red > 0.8f && corner.green > 0.8f && corner.blue > 0.8f,
                "oversized content is clipped to bounds; corner is background, got $corner",
            )
        }
}

/** Recomposition tally for a slot; `@Stable` so the slot stays skip-eligible. */
@Stable
private class SlotRecompositionCounter {
    var count: Int = 0
}

/**
 * A slot whose body bumps [counter] once per (re)composition. It takes
 * [info] so its skippability is tied to the slot's SlotInfo: an
 * unrelated mutation re-projects to an equal info and the enclosing
 * SlotBox skips this body (count unchanged); a mutation to the slot's
 * OWN node changes info and re-runs it (count bumps). A counter-only
 * slot would be independently skip-eligible and never observe the
 * SlotBox recomposing.
 */
@Composable
private fun CountingSlot(
    counter: SlotRecompositionCounter,
    info: SlotInfo,
) {
    SideEffect { counter.count++ }
    BasicText("slot ${info.node.id}")
}

/**
 * Build a [SlotResolver] matching the node whose `id` is [matchId],
 * returning [content]. Defined as a file-level factory so the resolver
 * and its content lambda have stable identity once `remember`ed.
 */
private fun resolverFor(
    matchId: String,
    content: @Composable (SlotInfo) -> Unit,
): SlotResolver = { node -> if (node.id == matchId) content else null }

private fun tagSlot(
    matchId: String,
    tag: String,
): SlotResolver = resolverFor(matchId) { _ -> Box(Modifier.fillMaxSize().testTag(tag)) }

private fun emptySlot(matchId: String): SlotResolver = resolverFor(matchId) { _ -> }

private fun countingSlot(
    matchId: String,
    counter: SlotRecompositionCounter,
): SlotResolver = resolverFor(matchId) { info -> CountingSlot(counter, info) }

private fun boundsLabelSlot(matchId: String): SlotResolver =
    resolverFor(matchId) { info ->
        BasicText("${info.bounds.width.toInt()}x${info.bounds.height.toInt()}", Modifier.testTag("info"))
    }
