package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.LightSource
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.core.projection.internal.domain.FilterProjection
import com.parsleyj.vektor.core.projection.internal.domain.projectionTestScope
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit contracts for the filter-graph name resolution in
 * [FilterProjection.project] (the scope-taking
 * overload): `in`/`result` wiring, Filter Effects
 * §9.4 defaults, unknown-name fallback, the ADR-0017 transparent-black
 * inputs, and the aggregated [FilterProjection.outsetBounds].
 *
 * All tests drive [FilterProjection.project] with a test-built
 * [com.parsleyj.vektor.core.projection.internal.domain.ProjectionScope] over a
 * [FilterValue.Inline] (no document lookup involved) — the Ref arm shares the
 * same [buildGraph] lowering, covered by the projection tests that parse a
 * `<filter>` element. None of these scenarios reference `feImage`, so the
 * default fail-on-invoke `NodeLowering` stub from `projectionTestScope` is
 * safe throughout — the fragment-lowering seam is never consulted.
 */
class FilterGraphResolutionTest {
    /** Collects every issue reported to it. */
    private class CollectingIssueSink {
        val issues: MutableList<SvgIssue> = mutableListOf()

        fun asIssueSink() = IssueSink { issues.add(element = it) }
    }

    @Test
    fun `empty inline primitive list resolves to null`() {
        val scope = projectionTestScope(doc = emptyDoc())
        assertNull(
            actual =
                FilterProjection.project(
                    scope = scope,
                    filter = FilterValue.Inline(primitives = persistentListOf()),
                ),
            message = "an empty primitive list must resolve to no graph at all",
        )
    }

    /** @covers SVG11.15.7.02.01 */
    @Test
    fun `unset in defaults to SourceGraphic for the first node and previous node after`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Offset(dx = 3f, dy = 4f),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f),
            )
        assertEquals(expected = 3, actual = graph.nodes.size)
        assertEquals(expected = FilterInputSpec.SourceGraphic, actual = graph.nodes[0].inputs.single())
        assertEquals(expected = FilterInputSpec.Node(index = 0), actual = graph.nodes[1].inputs.single())
        assertEquals(expected = FilterInputSpec.Node(index = 1), actual = graph.nodes[2].inputs.single())
    }

    /** @covers SVG11.15.7.02.02 */
    @Test
    fun `named result is consumed by a later in reference`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "blurred"),
                FilterPrimitive.Offset(dx = 3f, dy = 4f),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f, input = "blurred"),
            )
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = graph.nodes[2].inputs.single(),
            message = "in=\"blurred\" must resolve to node 0, skipping the intermediate offset",
        )
    }

    /** @covers SVG11.15.7.02.03 */
    @Test
    fun `duplicate result names resolve last-definition-wins`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "x"),
                FilterPrimitive.Offset(dx = 3f, dy = 4f, result = "x"),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f, input = "x"),
            )
        assertEquals(
            expected = FilterInputSpec.Node(index = 1),
            actual = graph.nodes[2].inputs.single(),
            message = "in=\"x\" must resolve to the LATEST earlier definition (node 1, not node 0)",
        )
    }

    /** @covers SVG11.15.7.02.04 */
    @Test
    fun `a result name is not visible to the primitive that declares it or earlier ones`() {
        // The first primitive references "later", declared only by the second:
        // forward references are invalid → default input (SourceGraphic) + warning.
        val sink = CollectingIssueSink()
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, input = "later"),
                FilterPrimitive.Offset(dx = 3f, dy = 4f, result = "later"),
                onIssue = sink.asIssueSink(),
            )
        assertEquals(
            expected = FilterInputSpec.SourceGraphic,
            actual = graph.nodes[0].inputs.single(),
            message = "a forward reference must fall back to the first-primitive default (SourceGraphic)",
        )
        assertTrue(actual = sink.issues.isNotEmpty(), message = "a forward/unknown in reference must record a Warning")
    }

    @Test
    fun `SourceGraphic and SourceAlpha keywords resolve to their input specs`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, input = "SourceAlpha"),
                FilterPrimitive.Offset(dx = 1f, dy = 1f, input = "SourceGraphic"),
            )
        assertEquals(expected = FilterInputSpec.SourceAlpha, actual = graph.nodes[0].inputs.single())
        assertEquals(expected = FilterInputSpec.SourceGraphic, actual = graph.nodes[1].inputs.single())
    }

    @Test
    fun `background inputs warn and fall back to the default input chain per ADR-0017`() {
        // Filter Effects L1 removed BackgroundImage/BackgroundAlpha, so per
        // §9.4 the reference is non-existent → treated as if `in` were
        // unspecified. Pinned by the resvg oracle
        // (filters/enable-background/filter-on-shape.svg: the feOffset applies
        // to the source, not to transparent black).
        val sink = CollectingIssueSink()
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, input = "BackgroundImage"),
                FilterPrimitive.Offset(dx = 1f, dy = 1f, input = "BackgroundAlpha"),
                onIssue = sink.asIssueSink(),
            )
        assertEquals(
            expected = FilterInputSpec.SourceGraphic,
            actual = graph.nodes[0].inputs.single(),
            message = "BackgroundImage on the first primitive must fall back to SourceGraphic",
        )
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = graph.nodes[1].inputs.single(),
            message = "BackgroundAlpha on a later primitive must fall back to the previous node",
        )
        assertEquals(
            expected = 2,
            actual = sink.issues.size,
            message = "each background input must record its own Warning",
        )
    }

    @Test
    fun `unknown in name warns and falls back to the previous node`() {
        val sink = CollectingIssueSink()
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Offset(dx = 1f, dy = 1f, input = "no-such-result"),
                onIssue = sink.asIssueSink(),
            )
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = graph.nodes[1].inputs.single(),
            message = "an unknown name on a non-first primitive must fall back to the previous node",
        )
        assertTrue(actual = sink.issues.isNotEmpty(), message = "an unknown in name must record a Warning")
    }

    /** @covers SVG11.15.9.02 */
    @Test
    fun `two-input primitives resolve in and in2 independently`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "blurred"),
                FilterPrimitive.Blend(
                    mode = com.parsleyj.vektor.document.style.BlendMode.Multiply,
                    input = "SourceGraphic",
                    input2 = "blurred",
                ),
            )
        val blend = graph.nodes[1]
        assertEquals(
            expected = 2,
            actual = blend.inputs.size,
            message = "a two-input primitive must carry two resolved inputs",
        )
        assertEquals(expected = FilterInputSpec.SourceGraphic, actual = blend.inputs[0], message = "in resolves first")
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = blend.inputs[1],
            message = "in2 resolves the named result",
        )
    }

    @Test
    fun `unset in2 follows the same default rules as in`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Composite(operator = com.parsleyj.vektor.document.model.CompositeOperator.Over),
            )
        val composite = graph.nodes[1]
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = composite.inputs[0],
            message = "unset in defaults to the previous node",
        )
        assertEquals(
            expected = FilterInputSpec.Node(index = 0),
            actual = composite.inputs[1],
            message = "unset in2 follows the same §9.6 default",
        )
    }

    /** @covers SVG11.15.19.01 */
    @Test
    fun `feMerge resolves one input per merge node in document order`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "a"),
                FilterPrimitive.Offset(dx = 1f, dy = 1f, result = "b"),
                FilterPrimitive.Merge(
                    nodeInputs = persistentListOf("a", "b", "SourceGraphic"),
                ),
            )
        val merge = graph.nodes[2]
        assertEquals(expected = 3, actual = merge.inputs.size)
        assertEquals(expected = FilterInputSpec.Node(index = 0), actual = merge.inputs[0])
        assertEquals(expected = FilterInputSpec.Node(index = 1), actual = merge.inputs[1])
        assertEquals(expected = FilterInputSpec.SourceGraphic, actual = merge.inputs[2])
        assertIs<RenderEffectSpec.Merge>(value = merge.op)
    }

    @Test
    fun `displacement map pads the outset by half its scale`() {
        val graph =
            resolve(
                FilterPrimitive.DisplacementMap(
                    scale = 20f,
                    xChannelSelector = com.parsleyj.vektor.document.model.DisplacementChannel.R,
                    yChannelSelector = com.parsleyj.vektor.document.model.DisplacementChannel.G,
                ),
            )
        val outset =
            FilterProjection.outsetBounds(
                bounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                graph = graph,
            )
        assertEquals(
            expected = Rect(x = -10f, y = -10f, width = 120f, height = 120f),
            actual = outset,
            message = "max displacement is scale/2 per axis",
        )
    }

    /** @covers SVG11.15.5.01, SVG11.15.5.02, SVG11.15.5.03 */
    @Test
    fun `explicit OBB filter region resolves against the subject bbox`() {
        val filter =
            com.parsleyj.vektor.document.Build.filter(
                id = "f",
                primitives =
                    persistentListOf<FilterPrimitive>(FilterPrimitive.GaussianBlur(stdDeviation = 2f)),
                x =
                    com.parsleyj.vektor.document.geometry
                        .Length(value = -0.2f, unit = com.parsleyj.vektor.document.geometry.LengthUnit.USER),
                width =
                    com.parsleyj.vektor.document.geometry
                        .Length(value = 140f, unit = com.parsleyj.vektor.document.geometry.LengthUnit.PERCENT),
            )
        val doc =
            com.parsleyj.vektor.document.Build.document(
                root =
                    com.parsleyj.vektor.document.Build
                        .svg(viewBox = null, children = persistentListOf(filter)),
            )
        val scope = projectionTestScope(doc = doc)
        val graph =
            FilterProjection
                .project(
                    scope = scope,
                    filter =
                        com.parsleyj.vektor.document.style.FilterValue
                            .Ref(id = "f"),
                    subjectBounds = Rect(x = 10f, y = 20f, width = 100f, height = 50f),
                ).let(block = ::assertNotNull)
        val region = graph.region.let(block = ::assertNotNull)
        assertEquals(
            expected = 10f + -0.2f * 100f,
            actual = region.x,
            message = "OBB x is a bbox fraction offset from bbox.x",
        )
        assertEquals(expected = 1.4f * 100f, actual = region.width, message = "OBB width %: 140% of bbox width")
        assertEquals(expected = 20f - 0.1f * 50f, actual = region.y, message = "unset y takes the −10% default")
        assertEquals(expected = 1.2f * 50f, actual = region.height, message = "unset height takes the 120% default")
    }

    @Test
    fun `a huge filter region keeps its right edge beyond the element`() {
        val start = Length(value = -5e37f, unit = LengthUnit.USER)
        val size = Length(value = 1e38f, unit = LengthUnit.USER)
        val filter =
            Build.filter(
                id = "f",
                primitives = persistentListOf<FilterPrimitive>(FilterPrimitive.GaussianBlur(stdDeviation = 2f)),
                x = start,
                y = start,
                width = size,
                height = size,
                filterUnits = FilterUnits.USER_SPACE_ON_USE,
            )
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(filter)))
        val graph =
            FilterProjection
                .project(
                    scope = projectionTestScope(doc = doc),
                    filter = FilterValue.Ref(id = "f"),
                    subjectBounds = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                ).let(block = ::assertNotNull)
        assertEquals(expected = Rect(x = -1e18f, y = -1e18f, width = 2e18f, height = 2e18f), actual = graph.region)
    }

    /** @covers SVG11.15.3.01, SVG11.15.3.02 */
    @Test
    fun `primitiveUnits objectBoundingBox scales offset lengths by the bbox`() {
        val filter =
            com.parsleyj.vektor.document.Build.filter(
                id = "f",
                primitives = persistentListOf<FilterPrimitive>(FilterPrimitive.Offset(dx = 0.25f, dy = 0.5f)),
                primitiveUnits = com.parsleyj.vektor.document.model.FilterUnits.OBJECT_BOUNDING_BOX,
            )
        val doc =
            com.parsleyj.vektor.document.Build.document(
                root =
                    com.parsleyj.vektor.document.Build
                        .svg(viewBox = null, children = persistentListOf(filter)),
            )
        val scope = projectionTestScope(doc = doc)
        val graph =
            FilterProjection
                .project(
                    scope = scope,
                    filter =
                        com.parsleyj.vektor.document.style.FilterValue
                            .Ref(id = "f"),
                    subjectBounds = Rect(x = 0f, y = 0f, width = 200f, height = 100f),
                ).let(block = ::assertNotNull)
        val offset = assertIs<RenderEffectSpec.Offset>(value = graph.nodes.single().op)
        assertEquals(expected = 50f, actual = offset.dx, message = "dx scales by bbox width (0.25 × 200)")
        assertEquals(expected = 50f, actual = offset.dy, message = "dy scales by bbox height (0.5 × 100)")
    }

    /** @covers SVG11.15.3.02 */
    @Test
    fun `primitiveUnits objectBoundingBox measures a light from the corner of the bbox`() {
        val point = LightSource.Point(x = 0.5f, y = 0.25f, z = 0.1f)
        val spot =
            LightSource.Spot(
                x = 0.5f,
                y = 0f,
                z = 0.1f,
                pointsAtX = 1f,
                pointsAtY = 0.5f,
                pointsAtZ = 0f,
                specularExponent = 1f,
                limitingConeAngle = null,
            )
        val filter =
            Build.filter(
                id = "f",
                primitives =
                    persistentListOf<FilterPrimitive>(
                        FilterPrimitive.DiffuseLighting(
                            surfaceScale = 1f,
                            diffuseConstant = 1f,
                            lightingColor = WHITE,
                            light = point,
                        ),
                        FilterPrimitive.SpecularLighting(
                            surfaceScale = 1f,
                            specularConstant = 1f,
                            specularExponent = 1f,
                            lightingColor = WHITE,
                            light = spot,
                        ),
                    ),
                primitiveUnits = FilterUnits.OBJECT_BOUNDING_BOX,
            )
        val doc = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(filter)))

        val graph =
            FilterProjection
                .project(
                    scope = projectionTestScope(doc = doc),
                    filter = FilterValue.Ref(id = "f"),
                    subjectBounds = Rect(x = 30f, y = 40f, width = 100f, height = 100f),
                ).let(block = ::assertNotNull)

        assertEquals(
            expected = LightSource.Point(x = 80f, y = 65f, z = 10f),
            actual = assertIs<RenderEffectSpec.DiffuseLighting>(value = graph.nodes[0].op).light,
        )
        assertEquals(
            expected = spot.copy(x = 80f, y = 40f, z = 10f, pointsAtX = 130f, pointsAtY = 90f, pointsAtZ = 0f),
            actual = assertIs<RenderEffectSpec.SpecularLighting>(value = graph.nodes[1].op).light,
        )
    }

    /** @covers SVG11.15.7.03.01 */
    @Test
    fun `generator subregion default is the whole region not the chained input`() {
        val red =
            com.parsleyj.vektor.document.paint.Color
                .Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
        val filter =
            com.parsleyj.vektor.document.Build.filter(
                id = "f",
                primitives =
                    persistentListOf<FilterPrimitive>(
                        FilterPrimitive.Flood(
                            floodColor = red,
                            floodOpacity = 1f,
                            subregion =
                                com.parsleyj.vektor.document.model.FilterSubregion(
                                    x =
                                        com.parsleyj.vektor.document.geometry
                                            .Length(
                                                value = 50f,
                                                unit = com.parsleyj.vektor.document.geometry.LengthUnit.USER,
                                            ),
                                    y =
                                        com.parsleyj.vektor.document.geometry
                                            .Length(
                                                value = 50f,
                                                unit = com.parsleyj.vektor.document.geometry.LengthUnit.USER,
                                            ),
                                    width =
                                        com.parsleyj.vektor.document.geometry.Length(
                                            value = 10f,
                                            unit = com.parsleyj.vektor.document.geometry.LengthUnit.USER,
                                        ),
                                    height =
                                        com.parsleyj.vektor.document.geometry.Length(
                                            value = 10f,
                                            unit = com.parsleyj.vektor.document.geometry.LengthUnit.USER,
                                        ),
                                ),
                        ),
                        FilterPrimitive.Flood(floodColor = red, floodOpacity = 1f),
                        FilterPrimitive.Offset(dx = 1f, dy = 1f),
                    ),
            )
        val doc =
            com.parsleyj.vektor.document.Build.document(
                root =
                    com.parsleyj.vektor.document.Build
                        .svg(viewBox = null, children = persistentListOf(filter)),
            )
        val scope = projectionTestScope(doc = doc)
        val graph =
            FilterProjection
                .project(
                    scope = scope,
                    filter =
                        com.parsleyj.vektor.document.style.FilterValue
                            .Ref(id = "f"),
                    subjectBounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                ).let(block = ::assertNotNull)
        assertEquals(
            expected = Rect(x = 50f, y = 50f, width = 10f, height = 10f),
            actual = graph.nodes[0].subregion,
            message = "authored subregion resolves",
        )
        assertNull(
            actual = graph.nodes[1].subregion,
            message = "a generator's default subregion is the whole region (no crop)",
        )
        assertNull(
            actual = graph.nodes[2].subregion,
            message = "the offset chains from the second flood, whose effective subregion is the whole region → no crop",
        )
    }

    @Test
    fun `singleOp unwraps a one-node graph and is null for chains`() {
        val single = resolve(FilterPrimitive.GaussianBlur(stdDeviation = 2f))
        assertIs<RenderEffectSpec.Blur>(value = single.singleOp)
        val chain =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Offset(dx = 1f, dy = 1f),
            )
        assertNull(actual = chain.singleOp, message = "singleOp must be null for a multi-node graph")
    }

    @Test
    fun `outsetBounds sums the spread of every node in the chain`() {
        // blur σ=5 pads 3σ=15 per axis; offset (10, 0) pads (10, 0).
        // The aggregate is the sum: (25, 15) each side.
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 5f),
                FilterPrimitive.Offset(dx = 10f, dy = 0f),
            )
        val bounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
        val outset = FilterProjection.outsetBounds(bounds = bounds, graph = graph)
        assertEquals(expected = -25f, actual = outset.x, message = "x must be outset by 15 (blur) + 10 (offset)")
        assertEquals(expected = -15f, actual = outset.y, message = "y must be outset by 15 (blur) + 0 (offset)")
        assertEquals(expected = 150f, actual = outset.width, message = "width must grow by 2×25")
        assertEquals(expected = 130f, actual = outset.height, message = "height must grow by 2×15")
    }

    @Test
    fun `outsetBounds for a single node matches the pre-graph per-effect outset`() {
        val graph = resolve(FilterPrimitive.GaussianBlur(stdDeviation = 5f))
        val outset =
            FilterProjection.outsetBounds(
                bounds = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                graph = graph,
            )
        assertEquals(
            expected = Rect(x = -15f, y = -15f, width = 130f, height = 130f),
            actual = outset,
            message = "single blur must outset by exactly 3σ per side",
        )
    }

    private fun resolve(
        vararg primitives: FilterPrimitive,
        onIssue: IssueSink = NoopIssueSink,
    ): FilterGraphSpec {
        val scope = projectionTestScope(doc = emptyDoc(), onIssue = onIssue)
        return FilterProjection
            .project(
                scope = scope,
                filter = FilterValue.Inline(primitives = persistentListOf(*primitives)),
            ).let(block = ::assertNotNull)
    }
}

private val WHITE: Color.Resolved = Color.Resolved(r = 1f, g = 1f, b = 1f, a = 1f)

/** A minimal empty document for Inline resolution (no index lookups involved). */
private fun emptyDoc() =
    com.parsleyj.vektor.document.Build
        .document(
            root =
                com.parsleyj.vektor.document.Build
                    .svg(viewBox = null, children = persistentListOf()),
        )
