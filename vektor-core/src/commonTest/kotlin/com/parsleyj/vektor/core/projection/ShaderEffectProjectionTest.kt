package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.CreationBudget
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.Expansion
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Projection contracts for `vk:effect` (ADR-0037): an element that names an
 * app-registered effect lowers to a one-step filter graph whose single node
 * is [RenderEffectSpec.Shader] reading [FilterInputSpec.SourceGraphic]; on an
 * element that also has `filter`, the step is appended after the filter's
 * last node and reads that node's output. The step's region is the element's
 * rendered bounds, so it outsets nothing.
 *
 * Fixtures use the [Build.document] DSL — the same `effect` attribute the
 * parser reads from `vk:effect` — and projection runs via
 * [BasicShapesProjectGeometry] (headless, no Koin), as in
 * [FilterProjectionTest].
 */
class ShaderEffectProjectionTest {
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `use opacity wraps target shader`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", effect = "a")
                    use(href = "target", style = Style(opacity = 0.5f))
                }
            }
        val outer = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals(0.5f, outer.opacity)
        assertNull(outer.effect)
        val inner = assertIs<Container>(outer.children.single())
        assertEquals("a", assertIs<RenderEffectSpec.Shader>(assertNotNull(inner.effect).nodes.single().op).effect)
    }

    @Test
    fun `use shader wraps target opacity`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", style = Style(opacity = 0.5f))
                    use(href = "target", effect = "a")
                }
            }
        val outer = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("a", assertIs<RenderEffectSpec.Shader>(assertNotNull(outer.effect).nodes.single().op).effect)
        val inner = assertIs<PathLike>(outer.children.single())
        assertEquals(0.5f, assertIs<ResolvedPaint.Solid>(inner.fill).color.a)
    }

    @Test
    fun `a use of a group applies its effect to the group content`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(id = "target") { rect(x = 0f, y = 0f, width = 10f, height = 10f) }
                    use(href = "target", effect = "tint")
                }
            }
        val wrapper = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(assertNotNull(wrapper.effect).nodes.single().op).effect)
        assertNull(assertIs<Container>(wrapper.children.single()).effect)
    }

    @Test
    fun `a use of a shape applies its effect once`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target")
                    use(href = "target", effect = "tint")
                }
            }
        val wrapper = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(assertNotNull(wrapper.effect).nodes.single().op).effect)
        assertIs<PathLike>(wrapper.children.single())
    }

    @Test
    fun `a use of a symbol applies its effect outside its viewport clip`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    symbol(id = "target", viewBox = Rect(0f, 0f, 10f, 10f)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                    use(href = "target", width = 10f, height = 10f, effect = "tint")
                }
            }
        val wrapper = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).single())
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(assertNotNull(wrapper.effect).nodes.single().op).effect)
        assertNull(wrapper.clip)
        val symbol = assertIs<Container>(wrapper.children.single())
        val clipped = assertIs<Container>(symbol.children.single())
        assertNotNull(clipped.clip)
    }

    @Test
    fun `a symbol applies its own effect outside its viewport clip`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    symbol(id = "target", viewBox = Rect(0f, 0f, 10f, 10f), effect = "tint") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                    use(href = "target", width = 10f, height = 10f)
                }
            }
        val wrapper = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).single())
        val symbol = assertIs<Container>(wrapper.children.single())
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(assertNotNull(symbol.effect).nodes.single().op).effect)
        assertNull(symbol.clip)
        assertNotNull(assertIs<Container>(symbol.children.single()).clip)
    }

    @Test
    fun `a use and its shape retain both effects in order`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", effect = "a")
                    use(href = "target", effect = "b")
                }
            }
        val outer = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("b", assertIs<RenderEffectSpec.Shader>(assertNotNull(outer.effect).nodes.single().op).effect)
        val inner = assertIs<Container>(outer.children.single())
        assertEquals("a", assertIs<RenderEffectSpec.Shader>(assertNotNull(inner.effect).nodes.single().op).effect)
        assertIs<PathLike>(inner.children.single())
    }

    @Test
    fun `a use effect keeps its own transform and opacity on the outer layer`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", effect = "a")
                    use(href = "target", effect = "b", transform = Affine.translate(7f, 4f), style = Style(opacity = 0.5f))
                }
            }
        val outer = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals(Affine.translate(7f, 4f), outer.ctm)
        assertEquals(0.5f, outer.opacity)
        val inner = assertIs<Container>(outer.children.single())
        assertEquals(1f, inner.opacity)
    }

    @Test
    fun `a shape with two effects resolves context stroke from the use`() {
        val color = Color.Resolved(1f, 0f, 0f, 1f)
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 10f,
                            height = 10f,
                            id = "target",
                            effect = "a",
                            style = Style(fill = Paint.ContextStroke),
                        )
                    }
                    use(href = "target", effect = "b", style = Style(stroke = Paint.Solid(color)))
                }
            }
        val root = assertIs<Container>(VektorPipeline.renderTree(doc).single())
        val use = assertIs<Container>(root.children.single())
        val shapeEffect = assertIs<Container>(use.children.single())
        val shape = assertIs<PathLike>(shapeEffect.children.single())
        assertEquals(ResolvedPaint.Solid(color), shape.fill)
    }

    @Test
    fun `effects on a clip path use and its target do not erase the clip silhouette`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        rect(x = 0f, y = 0f, width = 5f, height = 5f, id = "target", effect = "a")
                        clipPath(id = "clip") { use(href = "target", effect = "b") }
                    }
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, style = Style(clipPath = ClipPathValue.Ref("clip")))
                }
            }
        val root = assertIs<Container>(VektorPipeline.renderTree(doc).single())
        val clipped = assertIs<PathLike>(root.children.single())
        assertEquals(1, assertNotNull(clipped.clip).children.size)
    }

    @Test
    fun `a clip path shape with two effects fits a one element expansion budget`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 5f, height = 5f, id = "target", effect = "a")
                    clipPath(id = "clip") { use(href = "target", effect = "b") }
                }
            }
        val expanded = InliningExpandUses().expand(Expansion(doc, NoopIssueSink, CreationBudget(1)))
        val clip = assertIs<SvgClipPath>(expanded.root.children.last())
        assertIs<SvgRect>(clip.children.single())
    }

    @Test
    fun `a shape use with two effects charges its wrapper to the creation budget`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { rect(x = 0f, y = 0f, width = 5f, height = 5f, id = "target", effect = "a") }
                    use(href = "target", effect = "b")
                }
            }
        val issues = mutableListOf<com.parsleyj.vektor.core.SvgIssue>()
        val tree = VektorPipeline.renderTree(doc, maxCreatedElements = 1, onIssue = { issues.add(it) })
        assertEquals(0, assertIs<Container>(tree.single()).children.size)
        assertEquals(1, issues.size)
    }

    @Test
    fun `a chained use with an effect charges its extra wrapper to the creation budget`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        rect(
                            x = 0f,
                            y = 0f,
                            width = 5f,
                            height = 5f,
                            id = "target",
                            style = Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f))),
                        )
                        use(href = "target", id = "inner")
                    }
                    use(href = "inner", effect = "b")
                }
            }
        val expanded = InliningExpandUses().expand(Expansion(doc, NoopIssueSink, CreationBudget(3)))
        assertEquals(1, expanded.root.children.size)
        val fitting = InliningExpandUses().expand(Expansion(doc, NoopIssueSink, CreationBudget(4)))
        assertEquals(2, fitting.root.children.size)
    }

    @Test
    fun `a use without an effect retains its shape target effect`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", effect = "a")
                    use(href = "target")
                }
            }
        val wrapper = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("a", assertIs<RenderEffectSpec.Shader>(assertNotNull(wrapper.effect).nodes.single().op).effect)
        assertIs<PathLike>(wrapper.children.single())
    }

    @Test
    fun `a chain of uses retains effects around a shape with a transform origin`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        id = "target",
                        style = Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f))),
                        effect = "a",
                    )
                    use(href = "target", id = "inner")
                    use(href = "inner", effect = "b")
                }
            }
        val outer = assertIs<Container>(children(InliningExpandUses()(doc, NoopIssueSink)).last())
        assertEquals("b", assertIs<RenderEffectSpec.Shader>(assertNotNull(outer.effect).nodes.single().op).effect)
        val inner = assertIs<Container>(outer.children.single())
        assertEquals("a", assertIs<RenderEffectSpec.Shader>(assertNotNull(inner.effect).nodes.single().op).effect)
    }

    @Test
    fun `a leaf with an effect wraps in a Container carrying a one-step Shader graph on SourceGraphic`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                }
            }
        val wrapper = assertIs<Container>(children(doc).single())
        val graph = assertNotNull(wrapper.effect, "an effect alone must put the leaf in a wrapper Container")
        assertEquals(1, graph.nodes.size, "an effect without a filter is a one-step graph")
        val step = graph.nodes.single()
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(step.op).effect)
        assertEquals(persistentListOf(FilterInputSpec.SourceGraphic), step.inputs)
        assertNull(graph.region, "an effect-only graph has no filter region")
        assertEquals(Rect(0f, 0f, 10f, 10f), wrapper.bounds, "the shader step outsets nothing")
    }

    @Test
    fun `a leaf with an effect and a filter appends the Shader step after the filter's last node`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 5f)))
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(filter = FilterValue.Ref("f")),
                        effect = "tint",
                    )
                }
            }
        val wrapper = assertIs<Container>(children(doc).single())
        val graph = assertNotNull(wrapper.effect)
        assertEquals(2, graph.nodes.size, "the filter's node plus the appended shader step")
        assertIs<RenderEffectSpec.Blur>(graph.nodes[0].op)
        val step = graph.nodes[1]
        assertEquals("tint", assertIs<RenderEffectSpec.Shader>(step.op).effect)
        assertEquals(
            persistentListOf(FilterInputSpec.Node(0)),
            step.inputs,
            "the step reads the filter's last node, not SourceGraphic",
        )
        assertNotNull(graph.region, "the filter's region bounds the combined graph")
    }

    @Test
    fun `a container with an effect carries the one-step Shader graph on SourceGraphic`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(effect = "ripple") {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val group = assertIs<Container>(children(doc).single())
        val graph = assertNotNull(group.effect)
        val step = graph.nodes.single()
        assertEquals("ripple", assertIs<RenderEffectSpec.Shader>(step.op).effect)
        assertEquals(persistentListOf(FilterInputSpec.SourceGraphic), step.inputs)
    }

    @Test
    fun `a container with an effect and a filter appends the step after the filter's last node`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)))
                    g(style = Style(filter = FilterValue.Ref("f")), effect = "ripple") {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val group = assertIs<Container>(children(doc).single())
        val graph = assertNotNull(group.effect)
        assertEquals(2, graph.nodes.size)
        assertIs<RenderEffectSpec.Blur>(graph.nodes[0].op)
        val step = graph.nodes[1]
        assertEquals("ripple", assertIs<RenderEffectSpec.Shader>(step.op).effect)
        assertEquals(persistentListOf(FilterInputSpec.Node(0)), step.inputs)
    }

    @Test
    fun `an element without an effect projects exactly as before`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    g {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val kids = children(doc)
        assertIs<PathLike>(kids[0], "no effect and no filter: the leaf stays a bare PathLike")
        assertNull(assertIs<Container>(kids[1]).effect, "a plain group carries no effect graph")
    }

    /** Project [doc] and return the single root [Container]'s direct children. */
    private fun children(doc: SvgDocument): List<Renderable> {
        val root = assertIs<Container>(pg.projectUnculled(doc, NoopIssueSink).single())
        return root.children
    }
}

/** Convenience: run [pg] with no viewport (no cull). */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: IssueSink,
): List<Renderable> = this(doc, null, onIssue)
