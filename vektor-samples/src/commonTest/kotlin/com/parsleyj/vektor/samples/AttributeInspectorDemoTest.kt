package com.parsleyj.vektor.samples

import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.get
import kotlin.test.Test
import kotlin.test.assertEquals

private const val TEST_DELTA = 0.001f
private const val CIRCLE_ID = "inspectCircle"

/** Unit tests for the attribute inspector's field reads and writes. */
class AttributeInspectorDemoTest {
    @Test
    fun rect_field_write_updates_the_value_read_back_and_keeps_the_circle_instance() {
        val before = buildInspectorDocument()
        val x = inspectedShapes().first { it.label == "rect" }.fields.first { it.label == "x" }
        val after = x.write(before, 55f)
        assertEquals(expected = 55f, actual = x.read(after), absoluteTolerance = TEST_DELTA)
        assertEquals(expected = 1, actual = after.sharedNodeCount(previous = before))
    }

    @Test
    fun circle_radius_field_reads_the_circle_not_the_rect() {
        val radius = inspectedShapes().first { it.label == "circle" }.fields.first { it.label == "r" }
        assertEquals(expected = 35f, actual = radius.read(buildInspectorDocument()), absoluteTolerance = TEST_DELTA)
    }

    @Test
    fun opacity_field_writes_the_element_opacity() {
        val opacity = inspectedShapes().first { it.label == "circle" }.fields.first { it.label == "opacity" }
        val after = opacity.write(buildInspectorDocument(), 0.25f)
        assertEquals(expected = 0.25f, actual = opacity.read(after), absoluteTolerance = TEST_DELTA)
        assertEquals(
            expected = 0.25f,
            actual = after.get(svgId = CIRCLE_ID, attr = Attributes.Style).opacity ?: -1f,
            absoluteTolerance = TEST_DELTA,
        )
    }
}
