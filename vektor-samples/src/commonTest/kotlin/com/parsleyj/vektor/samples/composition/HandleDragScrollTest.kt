package com.parsleyj.vektor.samples.composition

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.documentToCanvas
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.samples.HandleGesture
import com.parsleyj.vektor.samples.HandleKind
import com.parsleyj.vektor.samples.HandlesCanvas
import com.parsleyj.vektor.samples.ResizeGesture
import com.parsleyj.vektor.samples.RotateGesture
import com.parsleyj.vektor.samples.TranslateGesture
import com.parsleyj.vektor.samples.boundsOf
import com.parsleyj.vektor.samples.buildTransformState
import com.parsleyj.vektor.samples.handleLocalPoint
import com.parsleyj.vektor.samples.reduceTransform
import com.parsleyj.vektor.samples.select
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * A handle pressed over empty space reports no hit, so Vektor leaves its moves unconsumed; the handles
 * canvas must consume them itself, or the enclosing vertical scroll steals the drag.
 */
@OptIn(ExperimentalTestApi::class)
class HandleDragScrollTest {
    @Test
    fun dragging_a_handle_from_empty_space_does_not_scroll_the_parent() =
        runComposeUiTest {
            val initial = buildTransformState()
            val rect = initial.shapes.first().nodeId
            var state by mutableStateOf(value = initial.select(next = rect))
            lateinit var scroll: ScrollState
            setContent {
                scroll = rememberScrollState()
                Column(modifier = Modifier.verticalScroll(state = scroll)) {
                    Column(modifier = Modifier.width(width = CANVAS_WIDTH_DP.dp).testTag(tag = CANVAS_TAG)) {
                        HandlesCanvas(
                            doc = state.edited.current,
                            transform = state,
                            isDragging = { state.gesture != null },
                            onPointerEvent = { event, view ->
                                state =
                                    reduceTransform(state = state, event = event, view = view)
                            },
                        )
                    }
                    Spacer(modifier = Modifier.height(height = FILLER_HEIGHT_DP.dp))
                }
            }
            waitForIdle()
            onNodeWithTag(testTag = CANVAS_TAG).performTouchInput {
                val toScreen =
                    documentToCanvas(
                        viewBox = state.edited.current.root.viewBox,
                        canvasSize = Size(width = width.toFloat(), height = height.toFloat()),
                    )
                val north =
                    toScreen.apply(
                        p = handleLocalPoint(bounds = boundsOf(state = state, nodeId = rect), kind = HandleKind.North),
                    )
                // Just above the North handle: inside its slop, outside the rect, so the hit is empty space.
                val press = Point(x = north.x, y = north.y - ABOVE_PX)
                down(position = Offset(x = press.x, y = press.y))
                repeat(times = MOVE_STEPS) { moveBy(delta = Offset(x = 0f, y = -STEP_PX)) }
            }
            waitForIdle()
            assertResizing(gesture = state.gesture)
            assertEquals(expected = 0, actual = scroll.value)
            onNodeWithTag(testTag = CANVAS_TAG).performTouchInput { up() }
        }

    private fun assertResizing(gesture: HandleGesture?) {
        when (gesture) {
            is ResizeGesture -> Unit

            is TranslateGesture,
            is RotateGesture,
            null,
            -> fail(message = "expected a handle resize but was $gesture")
        }
    }

    private companion object {
        const val CANVAS_TAG: String = "handles-canvas"
        const val CANVAS_WIDTH_DP: Int = 300
        const val FILLER_HEIGHT_DP: Int = 2000
        const val ABOVE_PX: Float = 4f
        const val MOVE_STEPS: Int = 10
        const val STEP_PX: Float = 20f
    }
}
