package com.parsleyj.vektor.compose

import com.parsleyj.vektor.compose.internal.inbound.collectLinks
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.ResolvedTextRun
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.FontStyle
import com.parsleyj.vektor.document.style.TextAnchor
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RED: `collectLinks` (`internal/inbound/Link.kt`) is the pure, non-Compose
 * unit that walks a projected tree and resolves every activatable `<a>`
 * region; a link's children keep drawing normally.
 *
 * `collectLinks` walks the projected tree via the shared `walk` seam
 * (threading the absolute CTM) and produces one
 * [LinkActivation] per [Container.href] and one per distinct
 * [ResolvedTextRun.href] within a [TextLike].
 */
class LinkActivationCollectionTest {
    @Test
    fun `a container anchor produces one LinkActivation at its own bounds`() {
        val bounds = Rect(x = 10f, y = 20f, width = 30f, height = 40f)
        val anchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(tx = 5f, ty = 5f),
                children = persistentListOf(leafPath(bounds = Rect(x = 0f, y = 0f, width = 30f, height = 40f))),
                bounds = bounds,
                href = "https://example.com/target",
            )
        val root: List<Renderable> = listOf(element = anchor)

        val links = root.collectLinks()

        assertEquals(
            expected = 1,
            actual = links.size,
            message = "one Container.href must produce exactly one LinkActivation",
        )
        val link = links.single()
        assertEquals(expected = "https://example.com/target", actual = link.href)
        assertEquals(
            expected = bounds,
            actual = link.bounds,
            message = "the activation region must be the anchor Container's own bounds",
        )
        assertEquals(
            expected = Affine.translate(tx = 5f, ty = 5f),
            actual = link.ctm,
            message = "the activation ctm must be the anchor's absolute ctm",
        )
    }

    @Test
    fun `a non-anchor container contributes no LinkActivation`() {
        val plain =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(leafPath(bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f))),
                bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            )
        val root: List<Renderable> = listOf(element = plain)

        assertTrue(
            actual = root.collectLinks().isEmpty(),
            message = "a Container with a null href must contribute no LinkActivation",
        )
    }

    @Test
    fun `an anchor container nested under a transformed ancestor gets the absolute ctm`() {
        val innerBounds = Rect(x = 0f, y = 0f, width = 5f, height = 5f)
        val anchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(tx = 2f, ty = 3f),
                children = persistentListOf(leafPath(bounds = innerBounds)),
                bounds = innerBounds,
                href = "https://example.com/nested",
            )
        val ancestor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(tx = 100f, ty = 0f),
                children = persistentListOf(anchor),
                bounds = Rect(x = 0f, y = 0f, width = 5f, height = 5f),
            )
        val root: List<Renderable> = listOf(element = ancestor)

        val link = root.collectLinks().single()
        assertEquals(
            expected = Affine.translate(tx = 100f, ty = 0f) * Affine.translate(tx = 2f, ty = 3f),
            actual = link.ctm,
            message = "a nested anchor's ctm must compose ancestor ctm with its own node-local ctm",
        )
    }

    @Test
    fun `the children of an anchor container still recurse into the walk`() {
        // Unlike a slot, an anchor does NOT prune its subtree: a nested
        // anchor further down the tree must still be found.
        val deepBounds = Rect(x = 1f, y = 1f, width = 2f, height = 2f)
        val deepAnchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(leafPath(bounds = deepBounds)),
                bounds = deepBounds,
                href = "https://example.com/deep",
            )
        val outerAnchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(deepAnchor),
                bounds = Rect(x = 0f, y = 0f, width = 5f, height = 5f),
                href = "https://example.com/outer",
            )
        val root: List<Renderable> = listOf(element = outerAnchor)

        val links = root.collectLinks()

        assertEquals(
            expected = 2,
            actual = links.size,
            message = "both the outer and the nested anchor must be collected",
        )
        assertEquals(
            expected = setOf("https://example.com/outer", "https://example.com/deep"),
            actual = links.map { it.href }.toSet(),
        )
    }

    @Test
    fun `an inline anchor run produces a LinkActivation at the bounds of the enclosing text element`() {
        val textBounds = Rect(x = 0f, y = 0f, width = 50f, height = 20f)
        val linkedRun =
            ResolvedTextRun(
                content = "link",
                style = textStyle(),
                href = "https://example.com/inline",
            )
        val text =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                anchor = Point(x = 0f, y = 0f),
                runs = persistentListOf(linkedRun),
                textAnchor = TextAnchor.START,
                localBounds = textBounds,
            )
        val root: List<Renderable> = listOf(element = text)

        val links = root.collectLinks()

        assertEquals(
            expected = 1,
            actual = links.size,
            message = "one linked run must produce exactly one LinkActivation",
        )
        val link = links.single()
        assertEquals(expected = "https://example.com/inline", actual = link.href)
        assertEquals(
            expected = textBounds,
            actual = link.bounds,
            message =
                "text hit-testing is coarse (no glyph measurement in core): the region is the whole " +
                    "<text> element's bounds, not a per-glyph rect",
        )
    }

    @Test
    fun `a text element with no linked runs contributes no LinkActivation`() {
        val plainRun = ResolvedTextRun(content = "plain text", style = textStyle())
        val text =
            TextLike(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                anchor = Point(x = 0f, y = 0f),
                runs = persistentListOf(plainRun),
                textAnchor = TextAnchor.START,
                localBounds = Rect(x = 0f, y = 0f, width = 50f, height = 20f),
            )
        val root: List<Renderable> = listOf(element = text)

        assertTrue(
            actual = root.collectLinks().isEmpty(),
            message = "a TextLike with every run's href null must contribute no LinkActivation",
        )
    }

    private fun leafPath(bounds: Rect): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            path = PathData(commands = persistentListOf()),
            fill = ResolvedPaint.None,
            fillRule = FillRule.NonZero,
            stroke = null,
            bounds = bounds,
        )

    private fun textStyle(): ResolvedTextStyle =
        ResolvedTextStyle(
            fontFamily = null,
            fontSize = 12f,
            fontWeight = 400,
            fontStyle = FontStyle.NORMAL,
            textAnchor = TextAnchor.START,
            fill = ResolvedPaint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
        )
}
