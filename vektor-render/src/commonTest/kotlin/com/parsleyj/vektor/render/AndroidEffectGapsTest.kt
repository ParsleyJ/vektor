package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.render.internal.domain.androidDroppedFilterPrimitives
import com.parsleyj.vektor.render.internal.domain.androidDroppedPrimitiveIssue
import com.parsleyj.vektor.render.internal.domain.collectAndroidDroppedFilterPrimitives
import com.parsleyj.vektor.render.internal.domain.finalNodeReadsSourceAlpha
import com.parsleyj.vektor.render.internal.domain.reportAndroidDroppedFilterPrimitives
import com.parsleyj.vektor.render.internal.domain.withoutShaderSteps
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Android filter-degradation decision table: which primitives
 * `RenderWithEffect.android.kt` silently drops, and the Warning issues the
 * prepare-time reporting seam emits for them.
 *
 * Common (not Android-instrumented) on purpose: everything but the
 * `Build.VERSION.SDK_INT` read is platform-neutral, so the emission itself is
 * provable on every target — [reportAndroidDroppedFilterPrimitives] is the
 * exact body the Android `actual` runs.
 */
class AndroidEffectGapsTest {
    @Test
    fun `the final node reads SourceAlpha directly or through nodes that are switched off`() {
        val direct = FilterNodeSpec(RenderEffectSpec.Blur(4f), persistentListOf(FilterInputSpec.SourceAlpha))
        val switchedOff = FilterNodeSpec(RenderEffectSpec.Blur(0f), persistentListOf(FilterInputSpec.SourceAlpha))
        val next = FilterNodeSpec(RenderEffectSpec.Blur(4f), persistentListOf(FilterInputSpec.Node(0)))
        val leftOut = FilterNodeSpec(RenderEffectSpec.Offset(4f, 0f), persistentListOf(FilterInputSpec.SourceAlpha))

        assertTrue(finalNodeReadsSourceAlpha(FilterGraphSpec(persistentListOf(direct))))
        assertTrue(finalNodeReadsSourceAlpha(FilterGraphSpec(persistentListOf(switchedOff, next))))
        assertFalse(finalNodeReadsSourceAlpha(FilterGraphSpec(persistentListOf(direct, next))), "the first blur is left out")
        assertFalse(finalNodeReadsSourceAlpha(FilterGraphSpec(persistentListOf(leftOut))), "drawn unfiltered")
        assertFalse(finalNodeReadsSourceAlpha(graphOf(RenderEffectSpec.Blur(4f))))
    }

    @Test
    fun `a filter with very many nodes that are switched off does not run out of stack`() {
        val off = RenderEffectSpec.Blur(0f)
        val first = FilterNodeSpec(off, persistentListOf(FilterInputSpec.SourceAlpha))
        val nodes = List(100_000) { FilterNodeSpec(off, persistentListOf(FilterInputSpec.Node(it))) }
        val last = FilterNodeSpec(RenderEffectSpec.Blur(4f), persistentListOf(FilterInputSpec.Node(nodes.size)))

        assertTrue(finalNodeReadsSourceAlpha(FilterGraphSpec((listOf(first) + nodes + last).toPersistentList())))
    }

    // -------------------------------------------------------------------------
    // T1 — Single-node graphs Android renders FAITHFULLY report nothing.
    // -------------------------------------------------------------------------

    @Test
    fun `T1a a lone blur is applied on every API level and reports nothing`() {
        val dropped = androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Blur(4f)))
        assertEquals(emptyList(), dropped, "feGaussianBlur has a real Android path on both tiers")
    }

    @Test
    fun `T1b a lone feFlood is applied and reports nothing`() {
        val flood = RenderEffectSpec.Flood(Color.Resolved(1f, 0f, 0f, 1f))
        assertEquals(emptyList(), androidDroppedFilterPrimitives(graphOf(flood)))
    }

    @Test
    fun `T1c feColorMatrix is drawn`() {
        assertEquals(emptyList(), androidDroppedFilterPrimitives(graphOf(colorMatrixSpec())))
    }

    // -------------------------------------------------------------------------
    // T2 — Final-node RED stubs are reported by name on every API level.
    // -------------------------------------------------------------------------

    @Test
    fun `T2a feOffset and feComponentTransfer and feConvolveMatrix stubs are reported`() {
        assertEquals(
            listOf("feOffset"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Offset(3f, 4f))),
        )
        assertEquals(
            listOf("feComponentTransfer"),
            androidDroppedFilterPrimitives(graphOf(componentTransferSpec())),
        )
        assertEquals(
            listOf("feConvolveMatrix"),
            androidDroppedFilterPrimitives(graphOf(convolveSpec(disabled = false))),
        )
    }

    @Test
    fun `T2b feMorphology is reported only for positive radii`() {
        val positive = RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 2f, ry = 2f)
        val disabledByRadius = RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 0f, ry = 2f)
        assertEquals(listOf("feMorphology"), androidDroppedFilterPrimitives(graphOf(positive)))
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graphOf(disabledByRadius)),
            "radius ≤ 0 is SVG's own disable-as-pass-through, identical on both platforms",
        )
    }

    @Test
    fun `T2c the AndroidEffectPlan Unsupported family is reported by name`() {
        assertEquals(
            listOf("feTurbulence"),
            androidDroppedFilterPrimitives(graphOf(turbulenceSpec())),
        )
        assertEquals(
            listOf("feTile"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Tile)),
        )
        assertEquals(
            listOf("feMerge"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Merge)),
        )
    }

    // -------------------------------------------------------------------------
    // T3 — Graph collapse: Android applies only the FINAL node.
    // -------------------------------------------------------------------------

    @Test
    fun `T3a non-final nodes are reported even when the final node is real`() {
        val graph = graphOf(RenderEffectSpec.Offset(1f, 1f), RenderEffectSpec.Blur(3f))
        assertEquals(
            listOf("feOffset"),
            androidDroppedFilterPrimitives(graph),
            "only the last node survives the Android collapse",
        )
    }

    @Test
    fun `T3b a spec-disabled non-final node is not reported`() {
        val graph = graphOf(RenderEffectSpec.Blur(0f), RenderEffectSpec.Blur(3f))
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graph),
            "σ ≤ 0 passes its input through per spec — dropping it loses nothing",
        )
    }

    @Test
    fun `T3c names are distinct and kept in graph order`() {
        val graph =
            graphOf(
                RenderEffectSpec.Offset(1f, 1f),
                turbulenceSpec(),
                RenderEffectSpec.Offset(2f, 2f),
                componentTransferSpec(),
            )
        assertEquals(
            listOf("feOffset", "feTurbulence", "feComponentTransfer"),
            androidDroppedFilterPrimitives(graph),
        )
    }

    // -------------------------------------------------------------------------
    // T4 — SVG §15.18 in-error: suppression, not silent degradation.
    // -------------------------------------------------------------------------

    @Test
    fun `T4a a disabled feConvolveMatrix anywhere suppresses the element on both platforms`() {
        val graph = graphOf(turbulenceSpec(), convolveSpec(disabled = true))
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graph),
            "the whole element is transparent on Skiko too — the platforms agree",
        )
    }

    // -------------------------------------------------------------------------
    // T5 — Document walk: nested children and mask content, deduplicated.
    // -------------------------------------------------------------------------

    @Test
    fun `T5a the walk covers nested containers and mask content and dedups`() {
        val leaf = container(effect = graphOf(turbulenceSpec()))
        val masked =
            container(
                effect = graphOf(RenderEffectSpec.Offset(1f, 1f)),
                mask = maskOf(container(effect = graphOf(componentTransferSpec()))),
            )
        val duplicate = container(effect = graphOf(turbulenceSpec()))
        val tree = listOf(container(children = listOf(leaf, masked, duplicate)))
        assertEquals(
            listOf("feTurbulence", "feOffset", "feComponentTransfer"),
            collectAndroidDroppedFilterPrimitives(tree),
        )
    }

    @Test
    fun `T5b an unfiltered tree collects nothing`() {
        val tree = listOf(container(children = listOf(container())))
        assertEquals(emptyList(), collectAndroidDroppedFilterPrimitives(tree))
    }

    // -------------------------------------------------------------------------
    // T6 — The reporting seam: one Warning per distinct dropped primitive.
    // -------------------------------------------------------------------------

    @Test
    fun `T6a a dropped primitive surfaces one Warning naming it`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(container(effect = graphOf(turbulenceSpec()))),
            onIssue = issues::add,
        )
        assertEquals(1, issues.size, "one issue per dropped primitive per document")
        val issue = issues.first()
        assertEquals(Severity.Warning, issue.severity, "degradation is recoverable — the element still draws")
        assertTrue(
            issue.message.contains("feTurbulence"),
            "the issue must name the primitive; was: ${issue.message}",
        )
        assertEquals(null, issue.source, "runtime issues carry no XML source position")
    }

    @Test
    fun `T6b the same primitive used twice reports once`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree =
                listOf(
                    container(effect = graphOf(RenderEffectSpec.Offset(1f, 1f))),
                    container(effect = graphOf(RenderEffectSpec.Offset(9f, 9f))),
                ),
            onIssue = issues::add,
        )
        assertEquals(listOf(androidDroppedPrimitiveIssue("feOffset")), issues)
    }

    @Test
    fun `T6c a fully supported document reports nothing`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(container(effect = graphOf(RenderEffectSpec.Blur(2f)))),
            onIssue = issues::add,
        )
        assertEquals(emptyList(), issues)
    }

    // -------------------------------------------------------------------------
    // T7 — Shader steps (`vk:effect`, ADR-0037): pass-throughs, stripped
    // before planning so they add no issue and cost the filter nothing.
    // -------------------------------------------------------------------------

    @Test
    fun `T7a an effect-only graph strips to zero nodes and reports nothing`() {
        val graph = graphOf(RenderEffectSpec.Shader("tint"))
        assertEquals(emptyList(), graph.withoutShaderSteps().nodes, "the only node is a trailing shader step")
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graph),
            "the stripped graph triages as Unfiltered, so no nodes.last() reader is ever reached",
        )
    }

    @Test
    fun `T7b a filter followed by a shader step reports exactly what the filter alone reports`() {
        val filterOnly = graphOf(RenderEffectSpec.Offset(1f, 1f), RenderEffectSpec.Blur(3f))
        val withStep =
            graphOf(RenderEffectSpec.Offset(1f, 1f), RenderEffectSpec.Blur(3f), RenderEffectSpec.Shader("tint"))
        assertEquals(listOf("feOffset"), androidDroppedFilterPrimitives(filterOnly))
        assertEquals(
            androidDroppedFilterPrimitives(filterOnly),
            androidDroppedFilterPrimitives(withStep),
            "the step is stripped before planning: the filter keeps its route and its report",
        )
    }

    @Test
    fun `T7c only trailing shader steps are stripped`() {
        val middle = graphOf(RenderEffectSpec.Shader("a"), RenderEffectSpec.Blur(3f))
        assertEquals(
            2,
            middle.withoutShaderSteps().nodes.size,
            "a middle step stays: dropping it would renumber the Node indices later nodes reference",
        )
        val trailing =
            graphOf(RenderEffectSpec.Blur(3f), RenderEffectSpec.Shader("a"), RenderEffectSpec.Shader("b"))
        assertEquals(1, trailing.withoutShaderSteps().nodes.size, "all trailing steps go")
    }
}

// ---- fixtures ---------------------------------------------------------------

/** A lowered graph of [ops] in document order, each reading the previous node's output. */
private fun graphOf(vararg ops: RenderEffectSpec): FilterGraphSpec =
    FilterGraphSpec(
        nodes =
            ops
                .mapIndexed { index, op ->
                    val input =
                        if (index == 0) {
                            FilterInputSpec.SourceGraphic
                        } else {
                            FilterInputSpec.Node(index - 1)
                        }
                    FilterNodeSpec(op = op, inputs = persistentListOf(input))
                }.toPersistentList(),
    )

/** A minimal filtered/masked [Container] — only the fields the degradation walk reads matter. */
private fun container(
    children: List<Renderable> = emptyList(),
    effect: FilterGraphSpec? = null,
    mask: MaskSpec? = null,
): Container =
    Container(
        nodeId = NodeId.mint(),
        ctm = Affine.identity(),
        children = children.toPersistentList(),
        bounds = Rect(0f, 0f, 10f, 10f),
        effect = effect,
        mask = mask,
    )

/** A luminance [MaskSpec] whose coverage tree is [content]. */
private fun maskOf(vararg content: Renderable): MaskSpec =
    MaskSpec(
        content = content.toList().toPersistentList(),
        region = Rect(0f, 0f, 10f, 10f),
        maskType = MaskType.LUMINANCE,
    )

/** An identity `feColorMatrix` payload (the coefficients are irrelevant to the gap table). */
private fun colorMatrixSpec(): RenderEffectSpec.ColorMatrix =
    RenderEffectSpec.ColorMatrix(
        matrix =
            persistentListOf(
                1f,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
                0f,
                0f,
                0f,
                0f,
                1f,
                0f,
            ),
    )

/** An identity `feComponentTransfer` payload (four 256-entry ramps). */
private fun componentTransferSpec(): RenderEffectSpec.ComponentTransfer {
    val ramp = (0..255).toPersistentList()
    return RenderEffectSpec.ComponentTransfer(ramp, ramp, ramp, ramp)
}

/** A 1×1 `feConvolveMatrix` payload, in-error when [disabled]. */
private fun convolveSpec(disabled: Boolean): RenderEffectSpec.ConvolveMatrix =
    RenderEffectSpec.ConvolveMatrix(
        orderX = 1,
        orderY = 1,
        kernel = persistentListOf(1f),
        divisor = 1f,
        bias = 0f,
        targetX = 0,
        targetY = 0,
        edgeMode = ConvolveEdgeMode.Duplicate,
        preserveAlpha = false,
        disabled = disabled,
    )

/** A plain `feTurbulence` payload — one of the primitives Android never applies. */
private fun turbulenceSpec(): RenderEffectSpec.Turbulence =
    RenderEffectSpec.Turbulence(
        baseFrequencyX = 0.05f,
        baseFrequencyY = 0.05f,
        numOctaves = 2,
        seed = 0f,
        stitchTiles = false,
        fractalNoise = false,
    )
