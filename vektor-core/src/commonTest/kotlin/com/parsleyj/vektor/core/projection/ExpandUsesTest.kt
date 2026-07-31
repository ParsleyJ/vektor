package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ExpandUses
import com.parsleyj.vektor.core.projection.InliningExpandUses
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.renderTree
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.get
import com.parsleyj.vektor.testsupport.TestColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * [InliningExpandUses] rewrites every `<use>` into an inlined
 * copy of its referent.
 *
 * Contracts under test:
 * - SHAPE targets inline as a bare styled clone carrying the use's
 *   [NodeId] (D16) with `use.transform * translate(x,y) * target.transform`
 *   composed and the use's style folded UNDER the target's own style.
 * - CONTAINER targets (g, symbol) wrap in a `<g>` carrying the use's
 *   NodeId, style, and transform; cloned descendants get FRESH NodeIds.
 * - `<symbol>` applies the viewBox→(width,height) fit.
 * - Cycles report an Error issue and drop the node; unresolved hrefs
 *   report a Warning and drop the node (lenient runtime).
 */
class ExpandUsesTest {
    private val expand = InliningExpandUses()

    private fun red() = Paint.Solid(TestColors.RED)

    private fun expandCollecting(doc: SvgDocument): Pair<SvgDocument, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val out = expand(doc) { issues += it }
        return out to issues
    }

    // ---- shape targets -------------------------------------------------------

    /** @covers SVG11.5.6.01 */
    @Test
    fun `use of a shape inlines a clone carrying the use NodeId`() {
        var useNode: SvgUse? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { circle(cx = 1f, cy = 2f, r = 3f, id = "dot") }
                    useNode = use(href = "#dot", x = 10f, y = 5f)
                }
            }
        val u = useNode.let(::assertNotNull)
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "clean expansion must not report; got $issues")
        val clone = assertIs<SvgCircle>(out.root.children[1])
        assertEquals(u.nodeId, clone.nodeId, "D16: the emitted node carries the use's NodeId")
        assertEquals(1f, clone.cx)
        assertEquals(3f, clone.r)
        assertEquals(Affine.translate(10f, 5f), clone.transform)
        assertIs<SvgDefs>(out.root.children[0], "the definition stays in place")
    }

    /** @covers SVG11.5.6.08 */
    @Test
    fun `use style folds under the target's own style`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        circle(cx = 0f, cy = 0f, r = 1f, id = "dot", style = Style(strokeWidth = 2f))
                    }
                    use(href = "#dot", style = Style(fill = red(), strokeWidth = 9f))
                }
            }
        val (out, _) = expandCollecting(doc)
        val clone = assertIs<SvgCircle>(out.root.children[1])
        assertEquals(red(), clone.style.fill, "use's fill fills the target's unset gap")
        assertEquals(2f, clone.style.strokeWidth, "the target's own value wins over the use's")
    }

    @Test
    fun `use and target opacities multiply`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r", style = Style(opacity = 0.5f))
                    }
                    use(href = "#r", style = Style(opacity = 0.5f))
                }
            }
        val (out, _) = expandCollecting(doc)
        val clone = assertIs<SvgRect>(out.root.children[1])
        assertEquals(0.25f, clone.style.opacity.let(::assertNotNull), absoluteTolerance = 1e-6f)
    }

    @Test
    fun `use transform composes before the x-y translate`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 1f,
                            height = 1f,
                            id = "r",
                            transform = Affine.scale(2f, 2f),
                        )
                    }
                    use(href = "#r", x = 10f, y = 0f, transform = Affine.rotate(90f))
                }
            }
        val (out, _) = expandCollecting(doc)
        val clone = assertIs<SvgRect>(out.root.children[1])
        // SVG2: the x/y translate is APPENDED to the use's own transform
        // list, then the target's own transform applies innermost.
        assertEquals(
            Affine.rotate(90f) * Affine.translate(10f, 0f) * Affine.scale(2f, 2f),
            clone.transform,
        )
    }

    // ---- container targets ---------------------------------------------------

    /** @covers SVG11.5.6.06 */
    @Test
    fun `use of a group wraps the clone in a g carrying the use NodeId`() {
        var useNode: SvgUse? = null
        var targetChild: SvgCircle? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        g(id = "grp") {
                            targetChild = circle(cx = 0f, cy = 0f, r = 1f)
                        }
                    }
                    useNode = use(href = "#grp", x = 4f, y = 0f, style = Style(fill = red()))
                }
            }
        val u = useNode.let(::assertNotNull)
        val original = targetChild.let(::assertNotNull)
        val (out, _) = expandCollecting(doc)
        val wrapper = assertIs<SvgG>(out.root.children[1])
        assertEquals(u.nodeId, wrapper.nodeId, "D16: the wrapper carries the use's NodeId")
        assertEquals(Affine.translate(4f, 0f), wrapper.transform)
        assertEquals(red(), wrapper.style.fill, "the use's style cascades from the wrapper")
        val clonedG = assertIs<SvgG>(wrapper.children.single())
        val clonedChild = assertIs<SvgCircle>(clonedG.children.single())
        assertNotEquals(original.nodeId, clonedChild.nodeId, "descendant clones get fresh NodeIds")
    }

    @Test
    fun `nested use chains expand fully`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        circle(cx = 0f, cy = 0f, r = 1f, id = "leaf")
                        use(href = "#leaf", x = 1f, y = 0f, id = "mid")
                    }
                    use(href = "#mid", x = 10f, y = 0f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "got $issues")
        // outer use -> (mid use -> leaf circle): a circle, doubly translated.
        val clone = assertIs<SvgCircle>(out.root.children[1])
        assertEquals(Affine.translate(10f, 0f) * Affine.translate(1f, 0f), clone.transform)
    }

    // ---- symbol --------------------------------------------------------------

    /** @covers SVG11.5.6.05 */
    @Test
    fun `symbol with viewBox fits into the use's width and height`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    symbol(id = "sym", viewBox = Rect(0f, 0f, 10f, 10f)) {
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    use(href = "#sym", x = 30f, y = 30f, width = 20f, height = 20f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "got $issues")
        val wrapper = assertIs<SvgG>(out.root.children[1])
        assertEquals(Affine.translate(30f, 30f), wrapper.transform)
        // The symbol establishes a viewport: the wrapper holds a
        // synthesized clipPath (the 20×20 box) plus the fitted content,
        // and references the clip from its own style.
        assertEquals(2, wrapper.children.size)
        val clip = assertIs<SvgClipPath>(wrapper.children[0])
        val clipId = clip.id.let(::assertNotNull)
        assertEquals(ClipPathValue.Ref(clipId), wrapper.style.clipPath, "the wrapper references the synthesized clip")
        val clipRect = assertIs<SvgRect>(clip.children.single())
        assertEquals(20f, clipRect.width)
        assertEquals(20f, clipRect.height)
        val inner = assertIs<SvgG>(wrapper.children[1])
        assertEquals(
            viewBoxFit(Rect(0f, 0f, 10f, 10f), Size(20f, 20f), PreserveAspectRatio.DEFAULT),
            inner.transform,
            "symbol viewBox fits the use's declared box",
        )
        assertIs<SvgCircle>(inner.children.single())
    }

    /** @covers SVG11.5.5.01 */
    @Test
    fun `symbols are definitional outside use expansion`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    symbol(id = "sym") { circle(cx = 0f, cy = 0f, r = 1f) }
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val pg = BasicShapesProjectGeometry()
        val root = assertIs<Container>(pg(doc, { false }, null, NoopIssueSink).single())
        assertEquals(1, root.children.size, "only the rect renders; the symbol is definitional")
    }

    // ---- lenient corners -----------------------------------------------------

    @Test
    fun `unresolved href reports a warning and drops the node`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    use(href = "#nope")
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertEquals(1, out.root.children.size, "the unresolved use is dropped")
        assertIs<SvgRect>(out.root.children.single())
        val issue = issues.single()
        assertEquals(Severity.Warning, issue.severity)
        assertTrue("nope" in issue.message, "the message names the missing id; got ${issue.message}")
    }

    @Test
    fun `use cycle reports an error and drops the node`() {
        // a -> b -> a: the repeating edge is dropped with an Error.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        g(id = "a") { use(href = "#b") }
                        g(id = "b") { use(href = "#a") }
                    }
                    use(href = "#a")
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(
            issues.any { it.severity == Severity.Error && "cycle" in it.message },
            "expected a cycle error; got $issues",
        )
        // The expansion terminates and the outer use produced SOME tree
        // (a -> b -> [dropped]); the document itself stays renderable.
        assertEquals(2, out.root.children.size)
    }

    @Test
    fun `use of a non-renderable target reports and drops`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 1f) }
                    use(href = "#c")
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertEquals(1, out.root.children.size, "only the clipPath definition remains")
        assertTrue(issues.any { it.severity == Severity.Warning }, "got $issues")
    }

    // ---- pipeline integration ------------------------------------------------

    @Test
    fun `renderTree expands uses and surfaces issues through onIssue`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { circle(cx = 0f, cy = 0f, r = 5f, id = "dot") }
                    use(href = "#dot")
                    use(href = "#missing")
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val tree = doc.renderTree(onIssue = { issues += it })
        val root = assertIs<Container>(tree.single())
        val leaf = assertIs<PathLike>(root.children.single(), "the resolved use renders as the circle")
        assertNull(leaf.stroke)
        assertEquals(1, issues.size, "the missing href surfaces exactly one issue")
    }

    @Test
    fun `use inside clipPath contributes clip geometry`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { rect(x = 0f, y = 0f, width = 4f, height = 4f, id = "r") }
                    clipPath(id = "c") { use(href = "#r") }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("c")))
                }
            }
        val tree = doc.renderTree()
        val root = assertIs<Container>(tree.single())
        val clipped = assertIs<PathLike>(root.children.single())
        val clip = clipped.clip.let(::assertNotNull)
        assertEquals(1, clip.children.size, "the expanded use is a valid shape clip child")
    }

    // ---- overflow: viewport-clip gate (#183) ---------------------------

    /**
     * `<symbol>` with `style = Style(overflow = Overflow.VISIBLE)` (directly
     * constructed — no parser involvement) must NOT synthesize a viewport clipPath.
     *
     * The gate in ExpandUses.kt (line 250) is `target.style.overflow != Overflow.VISIBLE`:
     * when overflow IS VISIBLE, the `else` branch runs and no clipPath node is emitted.
     *
     * GREEN-AT-SCAFFOLD (directly constructed): the gate reads `target.style.overflow`
     * directly — no parser coercion needed, so VISIBLE directly in Style bypasses the stub.
     * Regression guard that the gate is correctly written (overflow == VISIBLE → no clip).
     */
    @Test
    fun `symbol with overflow visible suppresses the viewport clip`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    symbol(
                        id = "sym",
                        viewBox = Rect(0f, 0f, 10f, 10f),
                        style = Style(overflow = Overflow.VISIBLE),
                    ) {
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "got $issues")
        val wrapper = assertIs<SvgG>(out.root.children[1])
        // With overflow=VISIBLE: the wrapper must have exactly ONE child (the inner <g>
        // carrying the fitted content). NO synthesized clipPath node is emitted.
        assertEquals(
            1,
            wrapper.children.size,
            "overflow:visible must suppress the synthesized viewport clip; " +
                "wrapper must have exactly one child (the content <g>), not a clipPath + content pair; " +
                "got ${wrapper.children.size} children: ${wrapper.children.map { it::class.simpleName }}",
        )
        assertNull(
            wrapper.style.clipPath,
            "overflow:visible: the wrapper must NOT reference a clip path; " +
                "got ${wrapper.style.clipPath}",
        )
        assertIs<SvgG>(
            wrapper.children.single(),
            "overflow:visible: the single wrapper child must be the inner content <g>",
        )
    }

    /**
     * `<symbol>` with `style = Style(overflow = Overflow.AUTO)` must synthesize the
     * viewport clipPath (AUTO clips — only VISIBLE suppresses).
     *
     * GREEN-AT-SCAFFOLD: AUTO != VISIBLE so the clip branch fires regardless of stub.
     * Regression guard for the "non-VISIBLE clips" branch.
     */
    @Test
    fun `symbol with overflow auto still clips the viewport`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    symbol(
                        id = "sym",
                        viewBox = Rect(0f, 0f, 10f, 10f),
                        style = Style(overflow = Overflow.AUTO),
                    ) {
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "got $issues")
        val wrapper = assertIs<SvgG>(out.root.children[1])
        // AUTO != VISIBLE → the clip branch fires: wrapper has clipPath + inner <g>.
        assertEquals(
            2,
            wrapper.children.size,
            "overflow:auto must synthesize a viewport clip; " +
                "wrapper must have two children (clipPath + content <g>); " +
                "got ${wrapper.children.size}",
        )
        assertIs<SvgClipPath>(
            wrapper.children[0],
            "overflow:auto: first wrapper child must be the synthesized clipPath",
        )
        val clipId = assertIs<SvgClipPath>(wrapper.children[0]).id.let(::assertNotNull)
        assertEquals(
            ClipPathValue.Ref(clipId),
            wrapper.style.clipPath,
            "overflow:auto: the wrapper must reference the synthesized clip",
        )
    }

    /**
     * `<symbol>` with no overflow set in its style (null) must synthesize the
     * viewport clipPath by default (null → HIDDEN → clips).
     *
     * GREEN-AT-SCAFFOLD: null != VISIBLE so the clip branch fires.
     * Regression guard for the "default (null) clips" branch.
     */
    @Test
    fun `symbol with unset overflow clips the viewport by default`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 100f, 100f)) {
                    symbol(
                        id = "sym",
                        viewBox = Rect(0f, 0f, 10f, 10f),
                        // style = Style() — no overflow field set
                    ) {
                        circle(cx = 5f, cy = 5f, r = 5f)
                    }
                    use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
                }
            }
        val (out, issues) = expandCollecting(doc)
        assertTrue(issues.isEmpty(), "got $issues")
        val wrapper = assertIs<SvgG>(out.root.children[1])
        // null overflow → null != VISIBLE → the clip branch fires.
        assertEquals(
            2,
            wrapper.children.size,
            "unset overflow must synthesize a viewport clip (default is HIDDEN); " +
                "wrapper must have two children (clipPath + content <g>); " +
                "got ${wrapper.children.size}",
        )
        assertIs<SvgClipPath>(
            wrapper.children[0],
            "unset overflow: first wrapper child must be the synthesized clipPath",
        )
    }
}
