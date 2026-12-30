package com.parsleyj.vektor.samples

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DraggableToolTest {
    @Test
    fun `drag adds the delta without jumping and clamps the center`() {
        val tool = DraggableTool("circle", ToolShape.Circle(0.2f), Offset(0.25f, 0.5f), program = "")
        assertEquals(Offset(0.375f, 0.25f), moveTool(tool, Offset(0.125f, -0.25f)).center)
        assertEquals(Offset(1f, 0f), moveTool(tool, Offset(2f, -2f)).center)
    }

    @Test
    fun `empty space has no tool`() {
        val tool = DraggableTool("circle", ToolShape.Circle(0.1f), Offset(0.5f, 0.5f), program = "")
        assertNull(hitTool(listOf(tool), Offset.Zero, 1.5f))
    }

    @Test
    fun `rounded rectangle excludes its cut off corner`() {
        val pane = DraggableTool("pane", ToolShape.Rectangle(Offset(0.2f, 0.2f), 0.05f), Offset(0.5f, 0.5f), program = "")
        assertNull(hitTool(listOf(pane), Offset(0.7f, 0.7f), 1f))
        assertEquals(pane, hitTool(listOf(pane), Offset(0.5f, 0.5f), 1f))
    }

    @Test
    fun `topmost overlapping tool wins`() {
        val bottom = DraggableTool("bottom", ToolShape.Circle(0.2f), Offset(0.5f, 0.5f), program = "")
        val top = DraggableTool("top", ToolShape.Circle(0.2f), Offset(0.5f, 0.5f), program = "")

        assertEquals(top, hitTool(listOf(bottom, top), Offset(0.5f, 0.5f), 1.5f))
    }

    @Test
    fun `circle hit accounts for box aspect ratio`() {
        val circle = DraggableTool("circle", ToolShape.Circle(0.2f), Offset(0.5f, 0.5f), program = "")

        assertNull(hitTool(listOf(circle), Offset(0.65f, 0.5f), 1.5f))
        assertEquals(circle, hitTool(listOf(circle), Offset(0.62f, 0.5f), 1.5f))
    }
}
