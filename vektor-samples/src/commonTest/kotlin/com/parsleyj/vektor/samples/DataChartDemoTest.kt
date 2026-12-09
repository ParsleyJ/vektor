package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.get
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
        val geometry = barGeometry(0, CHART_MAX_VALUE)
        assertEquals(FULL_BAR_HEIGHT, geometry.height, TEST_DELTA)
        assertEquals(BASELINE_Y, geometry.y + geometry.height, TEST_DELTA)
    }

    @Test
    fun zero_value_bar_has_no_height() {
        assertEquals(0f, barGeometry(2, 0f).height, TEST_DELTA)
    }

    @Test
    fun one_frame_moves_partway_toward_the_target() {
        val next = approachValue(current = 0f, target = CHART_MAX_VALUE, deltaSeconds = FRAME_SECONDS)
        assertTrue(next > 0f && next < CHART_MAX_VALUE)
    }

    @Test
    fun the_transition_settles_exactly_on_the_target() {
        var value = 0f
        for (frame in 0 until FRAMES_TO_SETTLE) {
            value = approachValue(value, CHART_MAX_VALUE, FRAME_SECONDS)
        }
        assertEquals(CHART_MAX_VALUE, value)
    }

    @Test
    fun random_values_are_deterministic_whole_steps_within_the_range() {
        val values = randomValues(Random(RANDOM_SEED))
        assertEquals(CHART_BAR_COUNT, values.size)
        assertEquals(values, randomValues(Random(RANDOM_SEED)))
        for (value in values) {
            assertTrue(value >= 0f && value <= CHART_MAX_VALUE)
            assertEquals(0f, value % CHART_STEP, TEST_DELTA)
        }
    }

    @Test
    fun stepping_clamps_to_the_chart_range() {
        assertEquals(0f, stepChartValue(0f, -1), TEST_DELTA)
        assertEquals(CHART_MAX_VALUE, stepChartValue(CHART_MAX_VALUE, 1), TEST_DELTA)
    }

    @Test
    fun moving_one_bar_rewrites_only_that_bar() {
        val from = initialChartValues()
        val to = from.stepBar(2, 1)
        val scene = buildChartScene(from)
        val moved = scene.doc.moveBars(scene.barIds, from, to)
        val total = scene.doc.nodeList().size
        // Only the moved bar and the root are rebuilt; the other bars and the axis are reused.
        assertEquals(total - 2, moved.sharedNodeCount(scene.doc))
        assertEquals(barGeometry(2, to[2]).height, moved.get(scene.barIds[2], SvgRect.Height), TEST_DELTA)
    }
}
