package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.projection.internal.FilterProjection
import com.parsleyj.vektor.core.style.FilterValue
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Unit contracts for the filter-graph name resolution in
 * [FilterProjection.resolve] (issue #196, FLT-1): `in`/`result` wiring,
 * Filter Effects §9.4 defaults, unknown-name fallback, the ADR-0017
 * transparent-black inputs, and the aggregated [FilterProjection.outsetBounds].
 *
 * All tests drive [FilterProjection.resolve] directly with a
 * [FilterValue.Inline] (no document lookup involved) — the Ref arm shares the
 * same [buildGraph] lowering, covered by the projection tests that parse a
 * `<filter>` element.
 */
class FilterGraphResolutionTest {
    /** Collects every issue reported to it. */
    private class CollectingIssueSink {
        val issues: MutableList<SvgIssue> = mutableListOf()

        fun asIssueSink() = IssueSink { issues.add(it) }
    }

    private fun resolve(
        vararg primitives: FilterPrimitive,
        onIssue: IssueSink = NoopIssueSink,
    ): FilterGraphSpec =
        FilterProjection
            .resolve(
                doc = emptyDoc(),
                filter = FilterValue.Inline(persistentListOf(*primitives)),
                onIssue = onIssue,
            ).let(::assertNotNull)

    @Test
    fun `empty inline primitive list resolves to null`() {
        assertNull(
            FilterProjection.resolve(emptyDoc(), FilterValue.Inline(persistentListOf()), NoopIssueSink),
            "an empty primitive list must resolve to no graph at all",
        )
    }

    @Test
    fun `unset in defaults to SourceGraphic for the first node and previous node after`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Offset(dx = 3f, dy = 4f),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f),
            )
        assertEquals(3, graph.nodes.size)
        assertEquals(FilterInputSpec.SourceGraphic, graph.nodes[0].inputs.single())
        assertEquals(FilterInputSpec.Node(0), graph.nodes[1].inputs.single())
        assertEquals(FilterInputSpec.Node(1), graph.nodes[2].inputs.single())
    }

    @Test
    fun `named result is consumed by a later in reference`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "blurred"),
                FilterPrimitive.Offset(dx = 3f, dy = 4f),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f, input = "blurred"),
            )
        assertEquals(
            FilterInputSpec.Node(0),
            graph.nodes[2].inputs.single(),
            "in=\"blurred\" must resolve to node 0, skipping the intermediate offset",
        )
    }

    @Test
    fun `duplicate result names resolve last-definition-wins`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "x"),
                FilterPrimitive.Offset(dx = 3f, dy = 4f, result = "x"),
                FilterPrimitive.GaussianBlur(stdDeviation = 1f, input = "x"),
            )
        assertEquals(
            FilterInputSpec.Node(1),
            graph.nodes[2].inputs.single(),
            "in=\"x\" must resolve to the LATEST earlier definition (node 1, not node 0)",
        )
    }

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
            FilterInputSpec.SourceGraphic,
            graph.nodes[0].inputs.single(),
            "a forward reference must fall back to the first-primitive default (SourceGraphic)",
        )
        assertTrue(sink.issues.isNotEmpty(), "a forward/unknown in reference must record a Warning")
    }

    @Test
    fun `SourceGraphic and SourceAlpha keywords resolve to their input specs`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, input = "SourceAlpha"),
                FilterPrimitive.Offset(dx = 1f, dy = 1f, input = "SourceGraphic"),
            )
        assertEquals(FilterInputSpec.SourceAlpha, graph.nodes[0].inputs.single())
        assertEquals(FilterInputSpec.SourceGraphic, graph.nodes[1].inputs.single())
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
            FilterInputSpec.SourceGraphic,
            graph.nodes[0].inputs.single(),
            "BackgroundImage on the first primitive must fall back to SourceGraphic",
        )
        assertEquals(
            FilterInputSpec.Node(0),
            graph.nodes[1].inputs.single(),
            "BackgroundAlpha on a later primitive must fall back to the previous node",
        )
        assertEquals(2, sink.issues.size, "each background input must record its own Warning")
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
            FilterInputSpec.Node(0),
            graph.nodes[1].inputs.single(),
            "an unknown name on a non-first primitive must fall back to the previous node",
        )
        assertTrue(sink.issues.isNotEmpty(), "an unknown in name must record a Warning")
    }

    @Test
    fun `two-input primitives resolve in and in2 independently`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f, result = "blurred"),
                FilterPrimitive.Blend(
                    mode = com.parsleyj.vektor.core.style.BlendMode.Multiply,
                    input = "SourceGraphic",
                    input2 = "blurred",
                ),
            )
        val blend = graph.nodes[1]
        assertEquals(2, blend.inputs.size, "a two-input primitive must carry two resolved inputs")
        assertEquals(FilterInputSpec.SourceGraphic, blend.inputs[0], "in resolves first")
        assertEquals(FilterInputSpec.Node(0), blend.inputs[1], "in2 resolves the named result")
    }

    @Test
    fun `unset in2 follows the same default rules as in`() {
        val graph =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Composite(operator = com.parsleyj.vektor.core.model.CompositeOperator.Over),
            )
        val composite = graph.nodes[1]
        assertEquals(FilterInputSpec.Node(0), composite.inputs[0], "unset in defaults to the previous node")
        assertEquals(FilterInputSpec.Node(0), composite.inputs[1], "unset in2 follows the same §9.6 default")
    }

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
        assertEquals(3, merge.inputs.size)
        assertEquals(FilterInputSpec.Node(0), merge.inputs[0])
        assertEquals(FilterInputSpec.Node(1), merge.inputs[1])
        assertEquals(FilterInputSpec.SourceGraphic, merge.inputs[2])
        assertIs<RenderEffectSpec.Merge>(merge.op)
    }

    @Test
    fun `displacement map pads the outset by half its scale`() {
        val graph =
            resolve(
                FilterPrimitive.DisplacementMap(
                    scale = 20f,
                    xChannelSelector = com.parsleyj.vektor.core.model.DisplacementChannel.R,
                    yChannelSelector = com.parsleyj.vektor.core.model.DisplacementChannel.G,
                ),
            )
        val outset = FilterProjection.outsetBounds(Rect(0f, 0f, 100f, 100f), graph)
        assertEquals(Rect(-10f, -10f, 120f, 120f), outset, "max displacement is scale/2 per axis")
    }

    @Test
    fun `singleOp unwraps a one-node graph and is null for chains`() {
        val single = resolve(FilterPrimitive.GaussianBlur(stdDeviation = 2f))
        assertIs<RenderEffectSpec.Blur>(single.singleOp)
        val chain =
            resolve(
                FilterPrimitive.GaussianBlur(stdDeviation = 2f),
                FilterPrimitive.Offset(dx = 1f, dy = 1f),
            )
        assertNull(chain.singleOp, "singleOp must be null for a multi-node graph")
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
        val bounds = Rect(0f, 0f, 100f, 100f)
        val outset = FilterProjection.outsetBounds(bounds, graph)
        assertEquals(-25f, outset.x, "x must be outset by 15 (blur) + 10 (offset)")
        assertEquals(-15f, outset.y, "y must be outset by 15 (blur) + 0 (offset)")
        assertEquals(150f, outset.width, "width must grow by 2×25")
        assertEquals(130f, outset.height, "height must grow by 2×15")
    }

    @Test
    fun `outsetBounds for a single node matches the pre-graph per-effect outset`() {
        val graph = resolve(FilterPrimitive.GaussianBlur(stdDeviation = 5f))
        val outset = FilterProjection.outsetBounds(Rect(0f, 0f, 100f, 100f), graph)
        assertEquals(Rect(-15f, -15f, 130f, 130f), outset, "single blur must outset by exactly 3σ per side")
    }
}

/** A minimal empty document for Inline resolution (no index lookups involved). */
private fun emptyDoc() =
    com.parsleyj.vektor.Build
        .document(
            com.parsleyj.vektor.Build
                .svg(viewBox = null, children = persistentListOf()),
        )
