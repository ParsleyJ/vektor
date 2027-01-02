package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.SlotUnderlyingKind
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins that `Renderable.localBounds` collapses the
 * 3-way node-local bbox duplication onto the sealed contract.
 *
 * Each per-variant test pins the rect `localBounds` must return:
 * geometry variants (`PathLike`/`Container`/`SlotMarker`) expose their
 * stored `bounds`, `ImageLike` exposes its `dst`, and `TextLike` returns
 * the generous glyph-less estimate it was constructed with. The final
 * test pins that `localBounds` is reachable through a `Renderable`-typed
 * reference (the contract member, not a per-subtype cast).
 *
 * Characterization note: these lock the byte-for-byte rect contract so
 * the single-computation refactor cannot drift the returned values. The
 * text-estimate *value* and the 3-site collapse are pinned separately by
 * the existing projection bounds tests.
 */
class RenderableBoundsTest {
    private val unitBox = Rect(x = 0f, y = 0f, width = 1f, height = 1f)
    private val emptyPath = PathData(commands = persistentListOf())
    private val blackFill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))

    @Test
    fun `PathLike localBounds returns its stroke-outset bounds`() {
        val r: Renderable =
            PathLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                path = emptyPath,
                fill = blackFill,
                fillRule = FillRule.NonZero,
                stroke = null,
                bounds = unitBox,
            )
        assertEquals(expected = unitBox, actual = r.localBounds)
    }

    @Test
    fun `Container localBounds returns its union bounds`() {
        val r: Renderable =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(),
                bounds = unitBox,
            )
        assertEquals(expected = unitBox, actual = r.localBounds)
    }

    @Test
    fun `ImageLike localBounds returns its dst rect`() {
        val dst = Rect(x = 2f, y = 3f, width = 4f, height = 5f)
        val r: Renderable =
            ImageLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                source = ImageRef.Unresolved(href = "about:blank"),
                dst = dst,
            )
        assertEquals(expected = dst, actual = r.localBounds)
    }

    @Test
    fun `SlotMarker localBounds returns its placement bounds`() {
        val node =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 0f,
                cy = 0f,
                r = 1f,
            )
        val r: Renderable =
            SlotMarker(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                bounds = unitBox,
                node = node,
                underlyingKind = SlotUnderlyingKind.Geometry,
            )
        assertEquals(expected = unitBox, actual = r.localBounds)
    }

    @Test
    fun `TextLike localBounds returns the estimate it was constructed with`() {
        val estimate = Rect(x = -38f, y = -8f, width = 96f, height = 96f)
        val r: Renderable =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                anchor = Point(x = 0f, y = 0f),
                runs = persistentListOf(),
                textAnchor = TextAnchor.START,
                localBounds = estimate,
            )
        assertEquals(expected = estimate, actual = r.localBounds)
    }

    @Test
    fun `localBounds is reachable through the Renderable interface`() {
        val node =
            SvgCircle(
                nodeId = NodeId.mint(),
                cx = 0f,
                cy = 0f,
                r = 1f,
            )
        val textEstimate = Rect(x = -38f, y = -8f, width = 96f, height = 96f)
        val imageDst = Rect(x = 2f, y = 3f, width = 4f, height = 5f)
        val variants: List<Renderable> =
            listOf(
                PathLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    path = emptyPath,
                    fill = blackFill,
                    fillRule = FillRule.NonZero,
                    stroke = null,
                    bounds = unitBox,
                ),
                Container(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    children = persistentListOf(),
                    bounds = unitBox,
                ),
                ImageLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    source = ImageRef.Unresolved(href = "about:blank"),
                    dst = imageDst,
                ),
                TextLike(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    anchor = Point(x = 0f, y = 0f),
                    runs = persistentListOf(),
                    textAnchor = TextAnchor.START,
                    localBounds = textEstimate,
                ),
                SlotMarker(
                    nodeId = NodeId.mint(),
                    ctm = Affine.identity(),
                    bounds = unitBox,
                    node = node,
                    underlyingKind = SlotUnderlyingKind.Geometry,
                ),
            )

        for (r in variants) {
            // Read through the interface reference: `localBounds` is the
            // contract member. The exhaustive `when` (no `else`) pins that
            // the per-variant answer equals the contract read, so a future
            // variant cannot silently route bounds around the contract.
            val expectedFromVariant =
                when (r) {
                    is PathLike -> r.bounds
                    is Container -> r.bounds
                    is ImageLike -> r.dst
                    is TextLike -> r.localBounds
                    is SlotMarker -> r.bounds
                }
            assertEquals(expected = expectedFromVariant, actual = r.localBounds)
        }
    }
}
