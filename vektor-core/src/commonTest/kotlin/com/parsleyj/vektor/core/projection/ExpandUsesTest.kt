package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.svgDoc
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

    /** @covers SVG11.5.6.01 */
    @Test
    fun `use of a shape inlines a clone carrying the use NodeId`() {
        var useNode: SvgUse? = null
        val doc =
            svgDoc {
                defs { circle(cx = 1f, cy = 2f, r = 3f, id = "dot") }
                useNode = use(href = "#dot", x = 10f, y = 5f)
            }
        val u = useNode.let(block = ::assertNotNull)
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "clean expansion must not report; got $issues")
        val clone = assertIs<SvgCircle>(value = out.root.children[1])
        assertEquals(
            expected = u.nodeId,
            actual = clone.nodeId,
            message = "D16: the emitted node carries the use's NodeId",
        )
        assertEquals(expected = 1f, actual = clone.cx)
        assertEquals(expected = 3f, actual = clone.r)
        assertEquals(expected = Affine.translate(tx = 10f, ty = 5f), actual = clone.transform)
        assertIs<SvgDefs>(value = out.root.children[0], message = "the definition stays in place")
    }

    /** @covers SVG11.5.6.08 */
    @Test
    fun `use style folds under the target's own style`() {
        val doc =
            svgDoc {
                defs {
                    circle(cx = 0f, cy = 0f, r = 1f, id = "dot", style = Style(strokeWidth = 2f))
                }
                use(href = "#dot", style = Style(fill = red(), strokeWidth = 9f))
            }
        val (out, _) = expandCollecting(doc = doc)
        val clone = assertIs<SvgCircle>(value = out.root.children[1])
        assertEquals(expected = red(), actual = clone.style.fill, message = "use's fill fills the target's unset gap")
        assertEquals(
            expected = 2f,
            actual = clone.style.strokeWidth,
            message = "the target's own value wins over the use's",
        )
    }

    // ---- shape targets -------------------------------------------------------

    @Test
    fun `use and target opacities multiply`() {
        val doc =
            svgDoc {
                defs {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r", style = Style(opacity = 0.5f))
                }
                use(href = "#r", style = Style(opacity = 0.5f))
            }
        val (out, _) = expandCollecting(doc = doc)
        val clone = assertIs<SvgRect>(value = out.root.children[1])
        assertEquals(
            expected = 0.25f,
            actual = clone.style.opacity.let(block = ::assertNotNull),
            absoluteTolerance = 1e-6f,
        )
    }

    @Test
    fun `use transform composes before the x-y translate`() {
        val doc =
            svgDoc {
                defs {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 1f,
                        height = 1f,
                        id = "r",
                        transform = Affine.scale(sx = 2f, sy = 2f),
                    )
                }
                use(href = "#r", x = 10f, y = 0f, transform = Affine.rotate(radians = 90f))
            }
        val (out, _) = expandCollecting(doc = doc)
        val clone = assertIs<SvgRect>(value = out.root.children[1])
        // SVG2: the x/y translate is APPENDED to the use's own transform
        // list, then the target's own transform applies innermost.
        assertEquals(
            expected =
                Affine.rotate(radians = 90f) * Affine.translate(tx = 10f, ty = 0f) * Affine.scale(sx = 2f, sy = 2f),
            actual = clone.transform,
        )
    }

    /** @covers SVG11.5.6.06 */
    @Test
    fun `use of a group wraps the clone in a g carrying the use NodeId`() {
        var useNode: SvgUse? = null
        var targetChild: SvgCircle? = null
        val doc =
            svgDoc {
                defs {
                    g(id = "grp") {
                        targetChild = circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
                useNode = use(href = "#grp", x = 4f, y = 0f, style = Style(fill = red()))
            }
        val u = useNode.let(block = ::assertNotNull)
        val original = targetChild.let(block = ::assertNotNull)
        val (out, _) = expandCollecting(doc = doc)
        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        assertEquals(
            expected = u.nodeId,
            actual = wrapper.nodeId,
            message = "D16: the wrapper carries the use's NodeId",
        )
        assertEquals(expected = Affine.translate(tx = 4f, ty = 0f), actual = wrapper.transform)
        assertEquals(
            expected = red(),
            actual = wrapper.style.fill,
            message = "the use's style cascades from the wrapper",
        )
        val clonedG = assertIs<SvgG>(value = wrapper.children.single())
        val clonedChild = assertIs<SvgCircle>(value = clonedG.children.single())
        assertNotEquals(
            illegal = original.nodeId,
            actual = clonedChild.nodeId,
            message = "descendant clones get fresh NodeIds",
        )
    }

    @Test
    fun `nested use chains expand fully`() {
        val doc =
            svgDoc {
                defs {
                    circle(cx = 0f, cy = 0f, r = 1f, id = "leaf")
                    use(href = "#leaf", x = 1f, y = 0f, id = "mid")
                }
                use(href = "#mid", x = 10f, y = 0f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        // outer use -> (mid use -> leaf circle): a circle, doubly translated.
        val clone = assertIs<SvgCircle>(value = out.root.children[1])
        assertEquals(
            expected = Affine.translate(tx = 10f, ty = 0f) * Affine.translate(tx = 1f, ty = 0f),
            actual = clone.transform,
        )
    }

    // ---- container targets ---------------------------------------------------

    /** @covers SVG11.5.6.05 */
    @Test
    fun `symbol with viewBox fits into the use's width and height`() {
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                symbol(id = "sym", viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                use(href = "#sym", x = 30f, y = 30f, width = 20f, height = 20f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        assertEquals(expected = Affine.translate(tx = 30f, ty = 30f), actual = wrapper.transform)
        // The symbol establishes a viewport: the wrapper holds a
        // synthesized clipPath (the 20×20 box) plus the fitted content,
        // and references the clip from its own style.
        assertEquals(expected = 2, actual = wrapper.children.size)
        val clip = assertIs<SvgClipPath>(value = wrapper.children[0])
        val clipId = clip.id.let(block = ::assertNotNull)
        assertEquals(
            expected = ClipPathValue.Ref(id = clipId),
            actual = wrapper.style.clipPath,
            message = "the wrapper references the synthesized clip",
        )
        val clipRect = assertIs<SvgRect>(value = clip.children.single())
        assertEquals(expected = 20f, actual = clipRect.width)
        assertEquals(expected = 20f, actual = clipRect.height)
        val inner = assertIs<SvgG>(value = wrapper.children[1])
        assertEquals(
            expected =
                viewBoxFit(
                    viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                    canvas = Size(width = 20f, height = 20f),
                    par = PreserveAspectRatio.DEFAULT,
                ),
            actual = inner.transform,
            message = "symbol viewBox fits the use's declared box",
        )
        assertIs<SvgCircle>(value = inner.children.single())
    }

    /** @covers SVG11.5.5.01 */
    @Test
    fun `symbols are definitional outside use expansion`() {
        val doc =
            svgDoc {
                symbol(id = "sym") { circle(cx = 0f, cy = 0f, r = 1f) }
                rect(x = 0f, y = 0f, width = 1f, height = 1f)
            }
        val pg = BasicShapesProjectGeometry()
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(
            expected = 1,
            actual = root.children.size,
            message = "only the rect renders; the symbol is definitional",
        )
    }

    // ---- symbol --------------------------------------------------------------

    @Test
    fun `unresolved href reports a warning and drops the node`() {
        val doc =
            svgDoc {
                use(href = "#nope")
                rect(x = 0f, y = 0f, width = 1f, height = 1f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertEquals(expected = 1, actual = out.root.children.size, message = "the unresolved use is dropped")
        assertIs<SvgRect>(value = out.root.children.single())
        val issue = issues.single()
        assertEquals(expected = Severity.Warning, actual = issue.severity)
        assertTrue(actual = "nope" in issue.message, message = "the message names the missing id; got ${issue.message}")
    }

    @Test
    fun `use cycle reports an error and drops the node`() {
        // a -> b -> a: the repeating edge is dropped with an Error.
        val doc =
            svgDoc {
                defs {
                    g(id = "a") { use(href = "#b") }
                    g(id = "b") { use(href = "#a") }
                }
                use(href = "#a")
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(
            actual = issues.any { it.severity == Severity.Error && "cycle" in it.message },
            message = "expected a cycle error; got $issues",
        )
        // The expansion terminates and the outer use produced SOME tree
        // (a -> b -> [dropped]); the document itself stays renderable.
        assertEquals(expected = 2, actual = out.root.children.size)
    }

    // ---- lenient corners -----------------------------------------------------

    @Test
    fun `use of a non-renderable target reports and drops`() {
        val doc =
            svgDoc {
                clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 1f) }
                use(href = "#c")
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertEquals(expected = 1, actual = out.root.children.size, message = "only the clipPath definition remains")
        assertTrue(actual = issues.any { it.severity == Severity.Warning }, message = "got $issues")
    }

    @Test
    fun `renderTree expands uses and surfaces issues through onIssue`() {
        val doc =
            svgDoc {
                defs { circle(cx = 0f, cy = 0f, r = 5f, id = "dot") }
                use(href = "#dot")
                use(href = "#missing")
            }
        val issues = mutableListOf<SvgIssue>()
        val tree = VektorPipeline.renderTree(document = doc, onIssue = { issues += it })
        val root = assertIs<Container>(value = tree.single())
        val leaf =
            assertIs<PathLike>(value = root.children.single(), message = "the resolved use renders as the circle")
        assertNull(actual = leaf.stroke)
        assertEquals(expected = 1, actual = issues.size, message = "the missing href surfaces exactly one issue")
    }

    @Test
    fun `use inside clipPath contributes clip geometry`() {
        val doc =
            svgDoc {
                defs { rect(x = 0f, y = 0f, width = 4f, height = 4f, id = "r") }
                clipPath(id = "c") { use(href = "#r") }
                rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref(id = "c")))
            }
        val tree = VektorPipeline.renderTree(document = doc)
        val root = assertIs<Container>(value = tree.single())
        val clipped = assertIs<PathLike>(value = root.children.single())
        val clip = clipped.clip.let(block = ::assertNotNull)
        assertEquals(
            expected = 1,
            actual = clip.children.size,
            message = "the expanded use is a valid shape clip child",
        )
    }

    // ---- pipeline integration ------------------------------------------------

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
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                symbol(
                    id = "sym",
                    viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                    style = Style(overflow = Overflow.VISIBLE),
                ) {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        // With overflow=VISIBLE: the wrapper must have exactly ONE child (the inner <g>
        // carrying the fitted content). NO synthesized clipPath node is emitted.
        assertEquals(
            expected = 1,
            actual = wrapper.children.size,
            message =
                "overflow:visible must suppress the synthesized viewport clip; " +
                    "wrapper must have exactly one child (the content <g>), not a clipPath + content pair; " +
                    "got ${wrapper.children.size} children: ${wrapper.children.map { it::class.simpleName }}",
        )
        assertNull(
            actual = wrapper.style.clipPath,
            message =
                "overflow:visible: the wrapper must NOT reference a clip path; " +
                    "got ${wrapper.style.clipPath}",
        )
        assertIs<SvgG>(
            value = wrapper.children.single(),
            message = "overflow:visible: the single wrapper child must be the inner content <g>",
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
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                symbol(
                    id = "sym",
                    viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                    style = Style(overflow = Overflow.AUTO),
                ) {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        // AUTO != VISIBLE → the clip branch fires: wrapper has clipPath + inner <g>.
        assertEquals(
            expected = 2,
            actual = wrapper.children.size,
            message =
                "overflow:auto must synthesize a viewport clip; " +
                    "wrapper must have two children (clipPath + content <g>); " +
                    "got ${wrapper.children.size}",
        )
        assertIs<SvgClipPath>(
            value = wrapper.children[0],
            message = "overflow:auto: first wrapper child must be the synthesized clipPath",
        )
        val clipId = assertIs<SvgClipPath>(value = wrapper.children[0]).id.let(block = ::assertNotNull)
        assertEquals(
            expected = ClipPathValue.Ref(id = clipId),
            actual = wrapper.style.clipPath,
            message = "overflow:auto: the wrapper must reference the synthesized clip",
        )
    }

    // ---- overflow: viewport-clip gate ---------------------------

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
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                symbol(
                    id = "sym",
                    viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
                    // style = Style() — no overflow field set
                ) {
                    circle(cx = 5f, cy = 5f, r = 5f)
                }
                use(href = "#sym", x = 0f, y = 0f, width = 20f, height = 20f)
            }
        val (out, issues) = expandCollecting(doc = doc)
        assertTrue(actual = issues.isEmpty(), message = "got $issues")
        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        // null overflow → null != VISIBLE → the clip branch fires.
        assertEquals(
            expected = 2,
            actual = wrapper.children.size,
            message =
                "unset overflow must synthesize a viewport clip (default is HIDDEN); " +
                    "wrapper must have two children (clipPath + content <g>); " +
                    "got ${wrapper.children.size}",
        )
        assertIs<SvgClipPath>(
            value = wrapper.children[0],
            message = "unset overflow: first wrapper child must be the synthesized clipPath",
        )
    }

    private fun red() = Paint.Solid(color = TestColors.RED)

    private fun expandCollecting(doc: SvgDocument): Pair<SvgDocument, List<SvgIssue>> {
        val issues = mutableListOf<SvgIssue>()
        val out = expand(doc = doc) { issues += it }
        return out to issues
    }
}
