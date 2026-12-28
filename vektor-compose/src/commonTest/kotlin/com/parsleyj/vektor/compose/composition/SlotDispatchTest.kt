package com.parsleyj.vektor.compose.composition

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Element slots declared with `Vektor(...) { Slot(...) }`: placement of the content's node,
 * replacement of the element, recomposition skipping, nesting, input and the skew warning.
 *
 * The viewBox is 100×100 over a 100.dp canvas throughout, so one viewBox unit maps to one dp
 * regardless of the test density; pixel tests sample by fraction of the captured bitmap.
 */
@OptIn(ExperimentalTestApi::class)
class SlotDispatchTest {
    /** R1: the content's node is laid out over the element's box. */
    @Test
    fun slot_node_lands_on_the_element_box() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas")) {
                    Vektor(document = oneShapeDoc("target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element("target")) {
                            Box(Modifier.fillMaxSize().testTag("slot"))
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag("canvas").getUnclippedBoundsInRoot()
            val slot = onNodeWithTag("slot").getUnclippedBoundsInRoot()
            assertEquals(20f, (slot.left - canvas.left).value, 2f, "slot left ≈ element x")
            assertEquals(30f, (slot.top - canvas.top).value, 2f, "slot top ≈ element y")
            assertEquals(40f, (slot.right - slot.left).value, 2f, "slot width ≈ element width")
            assertEquals(40f, (slot.bottom - slot.top).value, 2f, "slot height ≈ element height")
        }

    /** R1: without a slot, the element paints its fill. */
    @Test
    fun element_without_a_slot_paints_its_fill() =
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

    /** R1: a slot with empty content still replaces the element: its fill is absent. */
    @Test
    fun empty_slot_replaces_the_element() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(document = oneShapeDoc("target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element("target")) {}
                    }
                }
            }
            waitForIdle()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green > 0.8f && c.blue > 0.8f, "slotted: centre is background, not red; got $c")
        }

    /** R1: a placement naming no element places nothing, and the template still paints. */
    @Test
    fun unknown_element_id_places_nothing() =
        runComposeUiTest {
            setContent {
                Box(Modifier.size(100.dp).testTag("canvas").background(Color.White)) {
                    Vektor(document = oneShapeDoc("target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element("missing")) {
                            Box(Modifier.fillMaxSize().testTag("slot"))
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertIsNotDisplayed()
            val px = onNodeWithTag("canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f, "the template rect still paints; got $c")
        }

    /** R26: mutating an unrelated element re-splices but does not recompose the slot content. */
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
                Vektor(document = docState.value, modifier = Modifier.size(100.dp)) {
                    Slot(key = "slot", placement = SlotPlacement.Element("slot")) {
                        CountingSlot(counter)
                    }
                }
            }
            waitForIdle()
            assertEquals(1, counter.count, "slot composes exactly once at mount")

            repeat(5) { i ->
                docState.value = docState.value.set(otherId, SvgCircle.R, 11f + i)
                waitForIdle()
            }
            assertEquals(1, counter.count, "unrelated element mutation must NOT recompose the slot")
        }

    /** R1: a nested Vektor with its own slot composes inside the outer slot. */
    @Test
    fun nested_vektor_inside_a_slot() =
        runComposeUiTest {
            val inner = oneShapeDoc("inner-target")
            val outer = oneShapeDoc("outer-target")
            setContent {
                Box(Modifier.size(100.dp)) {
                    Vektor(outer, Modifier.fillMaxSize()) {
                        Slot(key = "outer", placement = SlotPlacement.Element("outer-target")) {
                            Vektor(inner, Modifier.fillMaxSize()) {
                                Slot(key = "inner", placement = SlotPlacement.Element("inner-target")) {
                                    Box(Modifier.fillMaxSize().testTag("inner"))
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("inner").assertExists()
        }

    /** R21: pointer input reaches the slot content. */
    @Test
    fun pointer_input_flows_to_the_slot() =
        runComposeUiTest {
            var clicked by mutableStateOf(value = false)
            setContent {
                Vektor(oneShapeDoc("target"), Modifier.size(100.dp)) {
                    Slot(key = "slot", placement = SlotPlacement.Element("target")) {
                        Box(Modifier.fillMaxSize().testTag("btn").clickable { clicked = true })
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("btn").performClick()
            waitForIdle()
            assertTrue(clicked, "clicking the slot fired its onClick")
        }

    /** R1: the slot stays present and singular across a sequence of resizes. */
    @Test
    fun slot_survives_resizes() =
        runComposeUiTest {
            val sizeDp = mutableStateOf(100)
            setContent {
                Box(Modifier.size(sizeDp.value.dp).testTag("canvas")) {
                    Vektor(oneShapeDoc("target"), Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element("target")) {
                            Box(Modifier.fillMaxSize().testTag("slot"))
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
            repeat(5) { i ->
                sizeDp.value = 100 + i + 1
                waitForIdle()
            }
            onNodeWithTag("slot").assertExists()
        }

    /**
     * R11: a slot under a skewed ancestor is still placed, and the skew its input and
     * semantics drop is reported as a Warning.
     */
    @Test
    fun slot_under_skew_emits_a_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val document =
                Build.document {
                    svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                        g(transform = Affine.skewX(0.3f)) {
                            rect(x = 20f, y = 30f, width = 40f, height = 40f, id = "target")
                        }
                    }
                }
            setContent {
                Vektor(document = document, modifier = Modifier.size(100.dp), onIssue = { issues += it }) {
                    Slot(key = "slot", placement = SlotPlacement.Element("target")) {
                        Box(Modifier.fillMaxSize().testTag("slot"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
            assertTrue(
                issues.any { it.severity == Severity.Warning && "skew" in it.message },
                "a slot under a skewed transform must surface a Warning naming the skew; got $issues",
            )
        }

    /** R11: a slot without skew on its ancestor chain emits no skew Warning. */
    @Test
    fun non_skew_slot_emits_no_skew_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(document = oneShapeDoc("target"), modifier = Modifier.size(100.dp), onIssue = { issues += it }) {
                    Slot(key = "slot", placement = SlotPlacement.Element("target")) {
                        Box(Modifier.fillMaxSize().testTag("slot"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("slot").assertExists()
            assertTrue(
                issues.none { it.severity == Severity.Warning && "skew" in it.message },
                "a slot with no skew on its ancestor chain must not emit a skew Warning; got $issues",
            )
        }

    private fun oneShapeDoc(id: String): SvgDocument =
        Build.document {
            svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 20f, y = 30f, width = 40f, height = 40f, style = Style(fill = Paint.Solid(TestColors.RED)), id = id)
            }
        }
}

/** Recomposition tally for a slot; `@Stable` so the slot stays skip-eligible. */
@Stable
private class SlotRecompositionCounter {
    var count: Int = 0
}

/** Slot content that bumps [counter] once per (re)composition. */
@Composable
private fun CountingSlot(counter: SlotRecompositionCounter) {
    SideEffect { counter.count++ }
    BasicText("slot")
}
