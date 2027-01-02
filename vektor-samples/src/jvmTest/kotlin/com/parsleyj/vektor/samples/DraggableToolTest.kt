package com.parsleyj.vektor.samples

import androidx.compose.ui.geometry.Offset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DraggableToolTest {
    @Test
    fun `drag adds the delta without jumping and clamps the center`() {
        val tool =
            DraggableTool(
                effect = "circle",
                shape = ToolShape.Circle(radius = 0.2f),
                center = Offset(x = 0.25f, y = 0.5f),
                program = "",
            )
        assertEquals(
            expected = Offset(x = 0.375f, y = 0.25f),
            actual = moveTool(tool = tool, delta = Offset(x = 0.125f, y = -0.25f)).center,
        )
        assertEquals(
            expected = Offset(x = 1f, y = 0f),
            actual = moveTool(tool = tool, delta = Offset(x = 2f, y = -2f)).center,
        )
    }

    @Test
    fun `empty space has no tool`() {
        val tool =
            DraggableTool(
                effect = "circle",
                shape = ToolShape.Circle(radius = 0.1f),
                center = Offset(x = 0.5f, y = 0.5f),
                program = "",
            )
        assertNull(actual = hitTool(tools = listOf(element = tool), point = Offset.Zero, aspectRatio = 1.5f))
    }

    @Test
    fun `rounded rectangle excludes its cut off corner`() {
        val pane =
            DraggableTool(
                effect = "pane",
                shape = ToolShape.Rectangle(halfSize = Offset(x = 0.2f, y = 0.2f), cornerRadius = 0.05f),
                center = Offset(x = 0.5f, y = 0.5f),
                program = "",
            )
        assertNull(
            actual = hitTool(tools = listOf(element = pane), point = Offset(x = 0.7f, y = 0.7f), aspectRatio = 1f),
        )
        assertEquals(
            expected = pane,
            actual = hitTool(tools = listOf(element = pane), point = Offset(x = 0.5f, y = 0.5f), aspectRatio = 1f),
        )
    }

    @Test
    fun `topmost overlapping tool wins`() {
        val bottom =
            DraggableTool(
                effect = "bottom",
                shape = ToolShape.Circle(radius = 0.2f),
                center = Offset(x = 0.5f, y = 0.5f),
                program = "",
            )
        val top =
            DraggableTool(
                effect = "top",
                shape = ToolShape.Circle(radius = 0.2f),
                center = Offset(x = 0.5f, y = 0.5f),
                program = "",
            )

        assertEquals(
            expected = top,
            actual = hitTool(tools = listOf(bottom, top), point = Offset(x = 0.5f, y = 0.5f), aspectRatio = 1.5f),
        )
    }

    @Test
    fun `circle hit accounts for box aspect ratio`() {
        val circle =
            DraggableTool(
                effect = "circle",
                shape = ToolShape.Circle(radius = 0.2f),
                center = Offset(x = 0.5f, y = 0.5f),
                program = "",
            )

        assertNull(
            actual = hitTool(tools = listOf(element = circle), point = Offset(x = 0.65f, y = 0.5f), aspectRatio = 1.5f),
        )
        assertEquals(
            expected = circle,
            actual = hitTool(tools = listOf(element = circle), point = Offset(x = 0.62f, y = 0.5f), aspectRatio = 1.5f),
        )
    }
}
