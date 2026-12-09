package com.parsleyj.vektor.samples

import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.get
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
        assertEquals(55f, x.read(after), TEST_DELTA)
        assertEquals(1, after.sharedNodeCount(before))
    }

    @Test
    fun circle_radius_field_reads_the_circle_not_the_rect() {
        val radius = inspectedShapes().first { it.label == "circle" }.fields.first { it.label == "r" }
        assertEquals(35f, radius.read(buildInspectorDocument()), TEST_DELTA)
    }

    @Test
    fun opacity_field_writes_the_element_opacity() {
        val opacity = inspectedShapes().first { it.label == "circle" }.fields.first { it.label == "opacity" }
        val after = opacity.write(buildInspectorDocument(), 0.25f)
        assertEquals(0.25f, opacity.read(after), TEST_DELTA)
        assertEquals(0.25f, after.get(CIRCLE_ID, Attributes.Style).opacity ?: -1f, TEST_DELTA)
    }
}
