package com.parsleyj.vektor.compose

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.TextAnchor
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * RED — issue #237: `collectLinks` (`Link.kt`) is the pure, non-Compose
 * unit that walks a projected tree and resolves every activatable `<a>`
 * region — the same role [collectSlots] plays for slot dispatch, minus the
 * subtree replacement (a link's children keep drawing normally).
 *
 * `collectLinks` is currently an unimplemented stub (`TODO()`); every test
 * here fails with that `NotImplementedError` today. GREEN must walk
 * [Container]/[TextLike] (mirroring [accumulateSlots]'s absolute-CTM
 * threading) and produce one [LinkActivation] per [Container.href] and
 * one per distinct [ResolvedTextRun.href] within a [TextLike].
 */
class LinkActivationCollectionTest {
    private fun leafPath(bounds: Rect): PathLike =
        PathLike(
            nodeId = NodeId.mint(),
            ctm = Affine.identity(),
            path = PathData(persistentListOf()),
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
            fill = Color.Resolved(0f, 0f, 0f, 1f),
        )

    @Test
    fun `a container anchor produces one LinkActivation at its own bounds`() {
        val bounds = Rect(10f, 20f, 30f, 40f)
        val anchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(5f, 5f),
                children = persistentListOf(leafPath(Rect(0f, 0f, 30f, 40f))),
                bounds = bounds,
                href = "https://example.com/target",
            )
        val root: List<Renderable> = listOf(anchor)

        val links = root.collectLinks()

        assertEquals(1, links.size, "one Container.href must produce exactly one LinkActivation")
        val link = links.single()
        assertEquals("https://example.com/target", link.href)
        assertEquals(bounds, link.bounds, "the activation region must be the anchor Container's own bounds")
        assertEquals(Affine.translate(5f, 5f), link.ctm, "the activation ctm must be the anchor's absolute ctm")
    }

    @Test
    fun `a non-anchor container contributes no LinkActivation`() {
        val plain =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(leafPath(Rect(0f, 0f, 10f, 10f))),
                bounds = Rect(0f, 0f, 10f, 10f),
            )
        val root: List<Renderable> = listOf(plain)

        assertTrue(root.collectLinks().isEmpty(), "a Container with a null href must contribute no LinkActivation")
    }

    @Test
    fun `an anchor container nested under a transformed ancestor gets the absolute ctm`() {
        val innerBounds = Rect(0f, 0f, 5f, 5f)
        val anchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(2f, 3f),
                children = persistentListOf(leafPath(innerBounds)),
                bounds = innerBounds,
                href = "https://example.com/nested",
            )
        val ancestor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.translate(100f, 0f),
                children = persistentListOf(anchor),
                bounds = Rect(0f, 0f, 5f, 5f),
            )
        val root: List<Renderable> = listOf(ancestor)

        val link = root.collectLinks().single()
        assertEquals(
            Affine.translate(100f, 0f) * Affine.translate(2f, 3f),
            link.ctm,
            "a nested anchor's ctm must compose ancestor ctm with its own node-local ctm",
        )
    }

    @Test
    fun `an anchor container's children still recurse into the walk`() {
        // Unlike a slot, an anchor does NOT prune its subtree: a nested
        // anchor further down the tree must still be found.
        val deepBounds = Rect(1f, 1f, 2f, 2f)
        val deepAnchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(leafPath(deepBounds)),
                bounds = deepBounds,
                href = "https://example.com/deep",
            )
        val outerAnchor =
            Container(
                nodeId = NodeId.mint(),
                ctm = Affine.identity(),
                children = persistentListOf(deepAnchor),
                bounds = Rect(0f, 0f, 5f, 5f),
                href = "https://example.com/outer",
            )
        val root: List<Renderable> = listOf(outerAnchor)

        val links = root.collectLinks()

        assertEquals(2, links.size, "both the outer and the nested anchor must be collected")
        assertEquals(
            setOf("https://example.com/outer", "https://example.com/deep"),
            links.map { it.href }.toSet(),
        )
    }

    @Test
    fun `an inline anchor run produces a LinkActivation at the enclosing text element's bounds`() {
        val textBounds = Rect(0f, 0f, 50f, 20f)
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
                anchor = Point(0f, 0f),
                runs = persistentListOf(linkedRun),
                textAnchor = TextAnchor.START,
                localBounds = textBounds,
            )
        val root: List<Renderable> = listOf(text)

        val links = root.collectLinks()

        assertEquals(1, links.size, "one linked run must produce exactly one LinkActivation")
        val link = links.single()
        assertEquals("https://example.com/inline", link.href)
        assertEquals(
            textBounds,
            link.bounds,
            "text hit-testing is coarse (R5, no glyph measurement in core): the region is the whole " +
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
                anchor = Point(0f, 0f),
                runs = persistentListOf(plainRun),
                textAnchor = TextAnchor.START,
                localBounds = Rect(0f, 0f, 50f, 20f),
            )
        val root: List<Renderable> = listOf(text)

        assertTrue(root.collectLinks().isEmpty(), "a TextLike with every run's href null must contribute no LinkActivation")
    }
}
