package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.get
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val TEST_DELTA = 0.001f
private const val FRAME_SECONDS = 1f / 60f
private const val FRAMES_TO_SETTLE = 240
private const val FULL_BAR_HEIGHT = 150f
private const val BASELINE_Y = 180f
private const val RANDOM_SEED = 42

/** Unit tests for the data-driven chart's geometry, easing, random values and per-bar updates. */
class DataChartDemoTest {
    @Test
    fun full_value_bar_reaches_the_maximum_height_and_stands_on_the_baseline() {
        val geometry = barGeometry(index = 0, value = CHART_MAX_VALUE)
        assertEquals(expected = FULL_BAR_HEIGHT, actual = geometry.height, absoluteTolerance = TEST_DELTA)
        assertEquals(expected = BASELINE_Y, actual = geometry.y + geometry.height, absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun zero_value_bar_has_no_height() {
        assertEquals(expected = 0f, actual = barGeometry(index = 2, value = 0f).height, absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun one_frame_moves_partway_toward_the_target() {
        val next = approachValue(current = 0f, target = CHART_MAX_VALUE, deltaSeconds = FRAME_SECONDS)
        assertTrue(actual = next > 0f && next < CHART_MAX_VALUE)
    }

    @Test
    fun the_transition_settles_exactly_on_the_target() {
        var value = 0f
        for (frame in 0 until FRAMES_TO_SETTLE) {
            value = approachValue(current = value, target = CHART_MAX_VALUE, deltaSeconds = FRAME_SECONDS)
        }
        assertEquals(expected = CHART_MAX_VALUE, actual = value)
    }

    @Test
    fun random_values_are_deterministic_whole_steps_within_the_range() {
        val values = randomValues(random = Random(seed = RANDOM_SEED))
        assertEquals(expected = CHART_BAR_COUNT, actual = values.size)
        assertEquals(expected = values, actual = randomValues(random = Random(seed = RANDOM_SEED)))
        for (value in values) {
            assertTrue(actual = value >= 0f && value <= CHART_MAX_VALUE)
            assertEquals(expected = 0f, actual = value % CHART_STEP, absoluteTolerance = TEST_DELTA)
        }
    }

    @Test
    fun stepping_clamps_to_the_chart_range() {
        assertEquals(expected = 0f, actual = stepChartValue(value = 0f, steps = -1), absoluteTolerance = TEST_DELTA)
        assertEquals(
            expected = CHART_MAX_VALUE,
            actual = stepChartValue(value = CHART_MAX_VALUE, steps = 1),
            absoluteTolerance = TEST_DELTA,
        )
    }

    @Test
    fun moving_one_bar_rewrites_only_that_bar() {
        val from = initialChartValues()
        val to = from.stepBar(index = 2, steps = 1)
        val scene = buildChartScene(values = from)
        val moved = scene.doc.moveBars(barIds = scene.barIds, from = from, to = to)
        val total = scene.doc.nodeList().size
        // Only the moved bar and the root are rebuilt; the other bars and the axis are reused.
        assertEquals(expected = total - 2, actual = moved.sharedNodeCount(previous = scene.doc))
        assertEquals(
            expected = barGeometry(index = 2, value = to[2]).height,
            actual = moved.get(id = scene.barIds[2], attr = SvgRect.Height),
            absoluteTolerance = TEST_DELTA,
        )
    }
}
