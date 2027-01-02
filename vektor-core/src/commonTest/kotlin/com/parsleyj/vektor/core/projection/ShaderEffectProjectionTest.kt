package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.symbol
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.Expansion
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.OriginComponent
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.TransformOrigin
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import com.parsleyj.vektor.build.document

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
        val outer =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(expected = 0.5f, actual = outer.opacity)
        assertNull(actual = outer.effect)
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(
            expected = "a",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = inner.effect).nodes.single().op,
                ).effect,
        )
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
        val outer =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "a",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = outer.effect).nodes.single().op,
                ).effect,
        )
        val inner = assertIs<PathLike>(value = outer.children.single())
        assertEquals(expected = 0.5f, actual = assertIs<ResolvedPaint.Solid>(value = inner.fill).color.a)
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
        val wrapper =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "tint",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = wrapper.effect).nodes.single().op,
                ).effect,
        )
        assertNull(actual = assertIs<Container>(value = wrapper.children.single()).effect)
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
        val wrapper =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "tint",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = wrapper.effect).nodes.single().op,
                ).effect,
        )
        assertIs<PathLike>(value = wrapper.children.single())
    }

    @Test
    fun `a use of a symbol applies its effect outside its viewport clip`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    symbol(id = "target", viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                    use(href = "target", width = 10f, height = 10f, effect = "tint")
                }
            }
        val wrapper =
            assertIs<Container>(
                value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).single(),
            )
        assertEquals(
            expected = "tint",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = wrapper.effect).nodes.single().op,
                ).effect,
        )
        assertNull(actual = wrapper.clip)
        val symbol = assertIs<Container>(value = wrapper.children.single())
        val clipped = assertIs<Container>(value = symbol.children.single())
        assertNotNull(actual = clipped.clip)
    }

    @Test
    fun `a symbol applies its own effect outside its viewport clip`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    symbol(id = "target", viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f), effect = "tint") {
                        rect(x = 0f, y = 0f, width = 10f, height = 10f)
                    }
                    use(href = "target", width = 10f, height = 10f)
                }
            }
        val wrapper =
            assertIs<Container>(
                value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).single(),
            )
        val symbol = assertIs<Container>(value = wrapper.children.single())
        assertEquals(
            expected = "tint",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = symbol.effect).nodes.single().op,
                ).effect,
        )
        assertNull(actual = symbol.clip)
        assertNotNull(actual = assertIs<Container>(value = symbol.children.single()).clip)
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
        val outer =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "b",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = outer.effect).nodes.single().op,
                ).effect,
        )
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(
            expected = "a",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = inner.effect).nodes.single().op,
                ).effect,
        )
        assertIs<PathLike>(value = inner.children.single())
    }

    @Test
    fun `a use effect keeps its own transform and opacity on the outer layer`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target", effect = "a")
                    use(
                        href = "target",
                        effect = "b",
                        transform = Affine.translate(tx = 7f, ty = 4f),
                        style = Style(opacity = 0.5f),
                    )
                }
            }
        val outer =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(expected = Affine.translate(tx = 7f, ty = 4f), actual = outer.ctm)
        assertEquals(expected = 0.5f, actual = outer.opacity)
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(expected = 1f, actual = inner.opacity)
    }

    @Test
    fun `a shape with two effects resolves context stroke from the use`() {
        val color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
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
                    use(href = "target", effect = "b", style = Style(stroke = Paint.Solid(color = color)))
                }
            }
        val root = assertIs<Container>(value = VektorPipeline.renderTree(document = doc).single())
        val use = assertIs<Container>(value = root.children.single())
        val shapeEffect = assertIs<Container>(value = use.children.single())
        val shape = assertIs<PathLike>(value = shapeEffect.children.single())
        assertEquals(expected = ResolvedPaint.Solid(color = color), actual = shape.fill)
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
                    rect(
                        x = 0f,
                        y = 0f,
                        width = 10f,
                        height = 10f,
                        style = Style(clipPath = ClipPathValue.Ref(id = "clip")),
                    )
                }
            }
        val root = assertIs<Container>(value = VektorPipeline.renderTree(document = doc).single())
        val clipped = assertIs<PathLike>(value = root.children.single())
        assertEquals(expected = 1, actual = assertNotNull(actual = clipped.clip).children.size)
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
        val expanded =
            InliningExpandUses().expand(
                expansion =
                    Expansion(
                        doc = doc,
                        onIssue = NoopIssueSink,
                        budget = CreationBudget(maxCreatedElements = 1),
                    ),
            )
        val clip = assertIs<SvgClipPath>(value = expanded.root.children.last())
        assertIs<SvgRect>(value = clip.children.single())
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
        val issues = mutableListOf<com.parsleyj.vektor.document.SvgIssue>()
        val tree =
            VektorPipeline.renderTree(
                document = doc,
                maxCreatedElements = 1,
                onIssue = { issues.add(element = it) },
            )
        assertEquals(expected = 0, actual = assertIs<Container>(value = tree.single()).children.size)
        assertEquals(expected = 1, actual = issues.size)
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
                            style =
                                Style(
                                    transformOrigin =
                                        TransformOrigin(
                                            x = OriginComponent.Percent(fraction = 0.5f),
                                            y = OriginComponent.Percent(fraction = 0.5f),
                                        ),
                                ),
                        )
                        use(href = "target", id = "inner")
                    }
                    use(href = "inner", effect = "b")
                }
            }
        val expanded =
            InliningExpandUses().expand(
                expansion =
                    Expansion(
                        doc = doc,
                        onIssue = NoopIssueSink,
                        budget = CreationBudget(maxCreatedElements = 3),
                    ),
            )
        assertEquals(expected = 1, actual = expanded.root.children.size)
        val fitting =
            InliningExpandUses().expand(
                expansion =
                    Expansion(
                        doc = doc,
                        onIssue = NoopIssueSink,
                        budget = CreationBudget(maxCreatedElements = 4),
                    ),
            )
        assertEquals(expected = 2, actual = fitting.root.children.size)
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
        val wrapper =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "a",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = wrapper.effect).nodes.single().op,
                ).effect,
        )
        assertIs<PathLike>(value = wrapper.children.single())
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
                        style =
                            Style(
                                transformOrigin =
                                    TransformOrigin(
                                        x = OriginComponent.Percent(fraction = 0.5f),
                                        y = OriginComponent.Percent(fraction = 0.5f),
                                    ),
                            ),
                        effect = "a",
                    )
                    use(href = "target", id = "inner")
                    use(href = "inner", effect = "b")
                }
            }
        val outer =
            assertIs<Container>(value = children(doc = InliningExpandUses()(doc = doc, onIssue = NoopIssueSink)).last())
        assertEquals(
            expected = "b",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = outer.effect).nodes.single().op,
                ).effect,
        )
        val inner = assertIs<Container>(value = outer.children.single())
        assertEquals(
            expected = "a",
            actual =
                assertIs<RenderEffectSpec.Shader>(
                    value = assertNotNull(actual = inner.effect).nodes.single().op,
                ).effect,
        )
    }

    @Test
    fun `a leaf with an effect wraps in a Container carrying a one-step Shader graph on SourceGraphic`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 10f, height = 10f, effect = "tint")
                }
            }
        val wrapper = assertIs<Container>(value = children(doc = doc).single())
        val graph =
            assertNotNull(actual = wrapper.effect, message = "an effect alone must put the leaf in a wrapper Container")
        assertEquals(
            expected = 1,
            actual = graph.nodes.size,
            message = "an effect without a filter is a one-step graph",
        )
        val step = graph.nodes.single()
        assertEquals(expected = "tint", actual = assertIs<RenderEffectSpec.Shader>(value = step.op).effect)
        assertEquals(expected = persistentListOf(FilterInputSpec.SourceGraphic), actual = step.inputs)
        assertNull(actual = graph.region, message = "an effect-only graph has no filter region")
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            actual = wrapper.bounds,
            message = "the shader step outsets nothing",
        )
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
                        style = Style(filter = FilterValue.Ref(id = "f")),
                        effect = "tint",
                    )
                }
            }
        val wrapper = assertIs<Container>(value = children(doc = doc).single())
        val graph = assertNotNull(actual = wrapper.effect)
        assertEquals(
            expected = 2,
            actual = graph.nodes.size,
            message = "the filter's node plus the appended shader step",
        )
        assertIs<RenderEffectSpec.Blur>(value = graph.nodes[0].op)
        val step = graph.nodes[1]
        assertEquals(expected = "tint", actual = assertIs<RenderEffectSpec.Shader>(value = step.op).effect)
        assertEquals(
            expected = persistentListOf(FilterInputSpec.Node(index = 0)),
            actual = step.inputs,
            message = "the step reads the filter's last node, not SourceGraphic",
        )
        assertNotNull(actual = graph.region, message = "the filter's region bounds the combined graph")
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
        val group = assertIs<Container>(value = children(doc = doc).single())
        val graph = assertNotNull(actual = group.effect)
        val step = graph.nodes.single()
        assertEquals(expected = "ripple", actual = assertIs<RenderEffectSpec.Shader>(value = step.op).effect)
        assertEquals(expected = persistentListOf(FilterInputSpec.SourceGraphic), actual = step.inputs)
    }

    @Test
    fun `a container with an effect and a filter appends the step after the filter's last node`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    filter(id = "f", primitives = persistentListOf(FilterPrimitive.GaussianBlur(stdDeviation = 3f)))
                    g(style = Style(filter = FilterValue.Ref(id = "f")), effect = "ripple") {
                        circle(cx = 10f, cy = 10f, r = 5f)
                    }
                }
            }
        val group = assertIs<Container>(value = children(doc = doc).single())
        val graph = assertNotNull(actual = group.effect)
        assertEquals(expected = 2, actual = graph.nodes.size)
        assertIs<RenderEffectSpec.Blur>(value = graph.nodes[0].op)
        val step = graph.nodes[1]
        assertEquals(expected = "ripple", actual = assertIs<RenderEffectSpec.Shader>(value = step.op).effect)
        assertEquals(expected = persistentListOf(FilterInputSpec.Node(index = 0)), actual = step.inputs)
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
        val kids = children(doc = doc)
        assertIs<PathLike>(value = kids[0], message = "no effect and no filter: the leaf stays a bare PathLike")
        assertNull(
            actual = assertIs<Container>(value = kids[1]).effect,
            message = "a plain group carries no effect graph",
        )
    }

    /** Project [doc] and return the single root [Container]'s direct children. */
    private fun children(doc: SvgDocument): List<Renderable> {
        val root = assertIs<Container>(value = pg.projectUnculled(doc = doc, onIssue = NoopIssueSink).single())
        return root.children
    }
}

/** Convenience: run [pg] with no viewport (no cull). */
private fun BasicShapesProjectGeometry.projectUnculled(
    doc: SvgDocument,
    onIssue: IssueSink,
): List<Renderable> = this(doc = doc, viewport = null, onIssue = onIssue)
