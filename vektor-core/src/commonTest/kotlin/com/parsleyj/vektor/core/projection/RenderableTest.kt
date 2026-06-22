package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RenderableTest {
    private val unitBox = Rect(0f, 0f, 1f, 1f)
    private val emptyPath = PathData(persistentListOf())
    private val blackFill = ResolvedPaint.Solid(Color.Resolved(0f, 0f, 0f, 1f))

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
        assertEquals(id, r.nodeId)
        assertEquals(Affine.identity(), r.ctm)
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
        assertEquals(1, c.children.size)
        assertEquals(leaf, c.children[0])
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
        assertTrue(label == "P")
    }
}
