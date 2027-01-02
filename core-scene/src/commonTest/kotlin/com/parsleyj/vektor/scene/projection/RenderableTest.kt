package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RenderableTest {
    private val unitBox = Rect(x = 0f, y = 0f, width = 1f, height = 1f)
    private val emptyPath = PathData(commands = persistentListOf())
    private val blackFill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))

    @Test
    fun `PathLike is a Renderable carrying nodeId and ctm at the interface level`() {
        val id = NodeId.mint()
        val r: Renderable =
            PathLike(
                nodeId = id,
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        assertEquals(expected = id, actual = r.nodeId)
        assertEquals(expected = Affine.identity(), actual = r.ctm)
    }

    @Test
    fun `Renderable Container reaches its children`() {
        val leaf =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        val c =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(leaf),
                bounds = unitBox,
            )
        assertEquals(expected = 1, actual = c.children.size)
        assertEquals(expected = leaf, actual = c.children[0])
    }

    @Test
    fun `Renderable sealed when is exhaustive across known variants`() {
        val sample: Renderable =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        val label =
            when (sample) {
                is PathLike -> "P"
                is Container -> "C"
                is ImageLike -> "I"
                is TextLike -> "T"
                is SlotMarker -> "S"
            }
        assertTrue(actual = label == "P")
    }
}
