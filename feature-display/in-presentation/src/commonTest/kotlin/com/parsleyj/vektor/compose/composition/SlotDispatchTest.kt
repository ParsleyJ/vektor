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
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * Element slots declared with `Vektor(...) { Slot(...) }`: placement of the content's node,
 * replacement of the element, recomposition skipping, nesting, input and the skew warning.
 *
 * The viewBox is 100×100 over a 100.dp canvas throughout, so one viewBox unit maps to one dp
 * regardless of the test density; pixel tests sample by fraction of the captured bitmap.
 */
@OptIn(ExperimentalTestApi::class)
class SlotDispatchTest {
    /** The content's node is laid out over the element's box. */
    @Test
    fun slot_node_lands_on_the_element_box() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas")) {
                    Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                            Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                        }
                    }
                }
            }
            waitForIdle()
            val canvas = onNodeWithTag(testTag = "canvas").getUnclippedBoundsInRoot()
            val slot = onNodeWithTag(testTag = "slot").getUnclippedBoundsInRoot()
            assertEquals(
                expected = 20f,
                actual = (slot.left - canvas.left).value,
                absoluteTolerance = 2f,
                message = "slot left ≈ element x",
            )
            assertEquals(
                expected = 30f,
                actual = (slot.top - canvas.top).value,
                absoluteTolerance = 2f,
                message = "slot top ≈ element y",
            )
            assertEquals(
                expected = 40f,
                actual = (slot.right - slot.left).value,
                absoluteTolerance = 2f,
                message = "slot width ≈ element width",
            )
            assertEquals(
                expected = 40f,
                actual = (slot.bottom - slot.top).value,
                absoluteTolerance = 2f,
                message = "slot height ≈ element height",
            )
        }

    /** Without a slot, the element paints its fill. */
    @Test
    fun element_without_a_slot_paints_its_fill() =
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
                message = "baseline: rect paints red; got $c",
            )
        }

    /** A slot with empty content still replaces the element: its fill is absent. */
    @Test
    fun empty_slot_replaces_the_element() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas").background(color = Color.White)) {
                    Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {}
                    }
                }
            }
            waitForIdle()
            val px = onNodeWithTag(testTag = "canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(
                actual = c.red > 0.8f && c.green > 0.8f && c.blue > 0.8f,
                message = "slotted: centre is background, not red; got $c",
            )
        }

    /** A placement naming no element places nothing, and the template still paints. */
    @Test
    fun unknown_element_id_places_nothing() =
        runComposeUiTest {
            setContent {
                Box(modifier = Modifier.size(size = 100.dp).testTag(tag = "canvas").background(color = Color.White)) {
                    Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "missing")) {
                            Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "slot").assertIsNotDisplayed()
            val px = onNodeWithTag(testTag = "canvas").captureToImage().toPixelMap()
            val c = px[px.width / 2, px.height / 2]
            assertTrue(
                actual = c.red > 0.8f && c.green < 0.3f && c.blue < 0.3f,
                message = "the template rect still paints; got $c",
            )
        }

    /** Mutating an unrelated element re-splices but does not recompose the slot content. */
    @Test
    fun unrelated_mutation_does_not_recompose_the_slot() =
        runComposeUiTest {
            val doc =
                Build.document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                        circle(cx = 25f, cy = 25f, r = 10f, id = "slot")
                        circle(cx = 75f, cy = 75f, r = 10f, id = "other")
                    }
                }
            val otherId = doc.root.children[1].nodeId
            val docState = mutableStateOf(value = doc)
            val counter = SlotRecompositionCounter()

            setContent {
                Vektor(document = docState.value, modifier = Modifier.size(size = 100.dp)) {
                    Slot(key = "slot", placement = SlotPlacement.Element(id = "slot")) {
                        CountingSlot(counter = counter)
                    }
                }
            }
            waitForIdle()
            assertEquals(expected = 1, actual = counter.count, message = "slot composes exactly once at mount")

            repeat(times = 5) { i ->
                docState.value = docState.value.set(id = otherId, attr = SvgCircle.R, value = 11f + i)
                waitForIdle()
            }
            assertEquals(
                expected = 1,
                actual = counter.count,
                message = "unrelated element mutation must NOT recompose the slot",
            )
        }

    /** A nested Vektor with its own slot composes inside the outer slot. */
    @Test
    fun nested_vektor_inside_a_slot() =
        runComposeUiTest {
            val inner = oneShapeDoc(id = "inner-target")
            val outer = oneShapeDoc(id = "outer-target")
            setContent {
                Box(modifier = Modifier.size(size = 100.dp)) {
                    Vektor(document = outer, modifier = Modifier.fillMaxSize()) {
                        Slot(key = "outer", placement = SlotPlacement.Element(id = "outer-target")) {
                            Vektor(document = inner, modifier = Modifier.fillMaxSize()) {
                                Slot(key = "inner", placement = SlotPlacement.Element(id = "inner-target")) {
                                    Box(modifier = Modifier.fillMaxSize().testTag(tag = "inner"))
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "inner").assertExists()
        }

    /** Pointer input reaches the slot content. */
    @Test
    fun pointer_input_flows_to_the_slot() =
        runComposeUiTest {
            var clicked by mutableStateOf(value = false)
            setContent {
                Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.size(size = 100.dp)) {
                    Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                        Box(modifier = Modifier.fillMaxSize().testTag(tag = "btn").clickable { clicked = true })
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "btn").performClick()
            waitForIdle()
            assertTrue(actual = clicked, message = "clicking the slot fired its onClick")
        }

    /** The slot stays present and singular across a sequence of resizes. */
    @Test
    fun slot_survives_resizes() =
        runComposeUiTest {
            val sizeDp = mutableStateOf(value = 100)
            setContent {
                Box(modifier = Modifier.size(size = sizeDp.value.dp).testTag(tag = "canvas")) {
                    Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.fillMaxSize()) {
                        Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                            Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "slot").assertExists()
            repeat(times = 5) { i ->
                sizeDp.value = 100 + i + 1
                waitForIdle()
            }
            onNodeWithTag(testTag = "slot").assertExists()
        }

    /**
     * A slot under a skewed ancestor is still placed, and the skew its input and
     * semantics drop is reported as a Warning.
     */
    @Test
    fun slot_under_skew_emits_a_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            val document =
                Build.document {
                    svg(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                        g(transform = Affine.skewX(radians = 0.3f)) {
                            rect(x = 20f, y = 30f, width = 40f, height = 40f, id = "target")
                        }
                    }
                }
            setContent {
                Vektor(document = document, modifier = Modifier.size(size = 100.dp), onIssue = { issues += it }) {
                    Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                        Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "slot").assertExists()
            assertTrue(
                actual = issues.any { it.severity == Severity.Warning && "skew" in it.message },
                message = "a slot under a skewed transform must surface a Warning naming the skew; got $issues",
            )
        }

    /** A slot without skew on its ancestor chain emits no skew Warning. */
    @Test
    fun non_skew_slot_emits_no_skew_warning() =
        runComposeUiTest {
            val issues = mutableListOf<SvgIssue>()
            setContent {
                Vektor(document = oneShapeDoc(id = "target"), modifier = Modifier.size(size = 100.dp), onIssue = {
                    issues +=
                        it
                }) {
                    Slot(key = "slot", placement = SlotPlacement.Element(id = "target")) {
                        Box(modifier = Modifier.fillMaxSize().testTag(tag = "slot"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = "slot").assertExists()
            assertTrue(
                actual = issues.none { it.severity == Severity.Warning && "skew" in it.message },
                message = "a slot with no skew on its ancestor chain must not emit a skew Warning; got $issues",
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
                    style = Style(fill = Paint.Solid(color = TestColors.RED)),
                    id = id,
                )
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
    BasicText(text = "slot")
}
