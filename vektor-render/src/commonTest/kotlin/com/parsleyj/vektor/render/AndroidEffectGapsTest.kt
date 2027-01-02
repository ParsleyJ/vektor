package com.parsleyj.vektor.render

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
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
        val direct =
            FilterNodeSpec(
                op = RenderEffectSpec.Blur(radius = 4f),
                inputs = persistentListOf(FilterInputSpec.SourceAlpha),
            )
        val switchedOff =
            FilterNodeSpec(
                op = RenderEffectSpec.Blur(radius = 0f),
                inputs = persistentListOf(FilterInputSpec.SourceAlpha),
            )
        val next =
            FilterNodeSpec(
                op = RenderEffectSpec.Blur(radius = 4f),
                inputs = persistentListOf(FilterInputSpec.Node(index = 0)),
            )
        val leftOut =
            FilterNodeSpec(
                op = RenderEffectSpec.Offset(dx = 4f, dy = 0f),
                inputs = persistentListOf(FilterInputSpec.SourceAlpha),
            )

        assertTrue(actual = finalNodeReadsSourceAlpha(effect = FilterGraphSpec(nodes = persistentListOf(direct))))
        assertTrue(
            actual = finalNodeReadsSourceAlpha(effect = FilterGraphSpec(nodes = persistentListOf(switchedOff, next))),
        )
        assertFalse(
            actual = finalNodeReadsSourceAlpha(effect = FilterGraphSpec(nodes = persistentListOf(direct, next))),
            message = "the first blur is left out",
        )
        assertFalse(
            actual = finalNodeReadsSourceAlpha(effect = FilterGraphSpec(nodes = persistentListOf(leftOut))),
            message = "drawn unfiltered",
        )
        assertFalse(actual = finalNodeReadsSourceAlpha(effect = graphOf(RenderEffectSpec.Blur(radius = 4f))))
    }

    @Test
    fun `a filter with very many nodes that are switched off does not run out of stack`() {
        val off = RenderEffectSpec.Blur(radius = 0f)
        val first = FilterNodeSpec(op = off, inputs = persistentListOf(FilterInputSpec.SourceAlpha))
        val nodes =
            List(
                size = 100_000,
            ) { FilterNodeSpec(op = off, inputs = persistentListOf(FilterInputSpec.Node(index = it))) }
        val last =
            FilterNodeSpec(
                op = RenderEffectSpec.Blur(radius = 4f),
                inputs = persistentListOf(FilterInputSpec.Node(index = nodes.size)),
            )

        assertTrue(
            actual =
                finalNodeReadsSourceAlpha(
                    effect =
                        FilterGraphSpec(
                            nodes =
                                (
                                    listOf(element = first) + nodes +
                                        last
                                ).toPersistentList(),
                        ),
                ),
        )
    }

    // -------------------------------------------------------------------------
    // T1 — Single-node graphs Android renders FAITHFULLY report nothing.
    // -------------------------------------------------------------------------

    @Test
    fun `T1a a lone blur is applied on every API level and reports nothing`() {
        val dropped = androidDroppedFilterPrimitives(effect = graphOf(RenderEffectSpec.Blur(radius = 4f)))
        assertEquals(
            expected = emptyList(),
            actual = dropped,
            message = "feGaussianBlur has a real Android path on both tiers",
        )
    }

    @Test
    fun `T1b a lone feFlood is applied and reports nothing`() {
        val flood = RenderEffectSpec.Flood(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))
        assertEquals(expected = emptyList(), actual = androidDroppedFilterPrimitives(effect = graphOf(flood)))
    }

    @Test
    fun `T1c feColorMatrix is drawn`() {
        assertEquals(
            expected = emptyList(),
            actual = androidDroppedFilterPrimitives(effect = graphOf(colorMatrixSpec())),
        )
    }

    // -------------------------------------------------------------------------
    // T2 — Final-node RED stubs are reported by name on every API level.
    // -------------------------------------------------------------------------

    @Test
    fun `T2a feOffset and feComponentTransfer and feConvolveMatrix stubs are reported`() {
        assertEquals(
            expected = listOf(element = "feOffset"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(RenderEffectSpec.Offset(dx = 3f, dy = 4f))),
        )
        assertEquals(
            expected = listOf(element = "feComponentTransfer"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(componentTransferSpec())),
        )
        assertEquals(
            expected = listOf(element = "feConvolveMatrix"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(convolveSpec(disabled = false))),
        )
    }

    @Test
    fun `T2b feMorphology is reported only for positive radii`() {
        val positive = RenderEffectSpec.Morphology(operator = MorphologyOperator.Dilate, rx = 2f, ry = 2f)
        val disabledByRadius = RenderEffectSpec.Morphology(operator = MorphologyOperator.Dilate, rx = 0f, ry = 2f)
        assertEquals(
            expected = listOf(element = "feMorphology"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(positive)),
        )
        assertEquals(
            expected = emptyList(),
            actual = androidDroppedFilterPrimitives(effect = graphOf(disabledByRadius)),
            message = "radius ≤ 0 is SVG's own disable-as-pass-through, identical on both platforms",
        )
    }

    @Test
    fun `T2c the AndroidEffectPlan Unsupported family is reported by name`() {
        assertEquals(
            expected = listOf(element = "feTurbulence"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(turbulenceSpec())),
        )
        assertEquals(
            expected = listOf(element = "feTile"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(RenderEffectSpec.Tile)),
        )
        assertEquals(
            expected = listOf(element = "feMerge"),
            actual = androidDroppedFilterPrimitives(effect = graphOf(RenderEffectSpec.Merge)),
        )
    }

    // -------------------------------------------------------------------------
    // T3 — Graph collapse: Android applies only the FINAL node.
    // -------------------------------------------------------------------------

    @Test
    fun `T3a non-final nodes are reported even when the final node is real`() {
        val graph = graphOf(RenderEffectSpec.Offset(dx = 1f, dy = 1f), RenderEffectSpec.Blur(radius = 3f))
        assertEquals(
            expected = listOf(element = "feOffset"),
            actual = androidDroppedFilterPrimitives(effect = graph),
            message = "only the last node survives the Android collapse",
        )
    }

    @Test
    fun `T3b a spec-disabled non-final node is not reported`() {
        val graph = graphOf(RenderEffectSpec.Blur(radius = 0f), RenderEffectSpec.Blur(radius = 3f))
        assertEquals(
            expected = emptyList(),
            actual = androidDroppedFilterPrimitives(effect = graph),
            message = "σ ≤ 0 passes its input through per spec — dropping it loses nothing",
        )
    }

    @Test
    fun `T3c names are distinct and kept in graph order`() {
        val graph =
            graphOf(
                RenderEffectSpec.Offset(dx = 1f, dy = 1f),
                turbulenceSpec(),
                RenderEffectSpec.Offset(dx = 2f, dy = 2f),
                componentTransferSpec(),
            )
        assertEquals(
            expected = listOf("feOffset", "feTurbulence", "feComponentTransfer"),
            actual = androidDroppedFilterPrimitives(effect = graph),
        )
    }

    // -------------------------------------------------------------------------
    // T4 — SVG §15.13 in-error: suppression, not silent degradation.
    // -------------------------------------------------------------------------

    @Test
    fun `T4a a disabled feConvolveMatrix anywhere suppresses the element on both platforms`() {
        val graph = graphOf(turbulenceSpec(), convolveSpec(disabled = true))
        assertEquals(
            expected = emptyList(),
            actual = androidDroppedFilterPrimitives(effect = graph),
            message = "the whole element is transparent on Skiko too — the platforms agree",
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
                effect = graphOf(RenderEffectSpec.Offset(dx = 1f, dy = 1f)),
                mask = maskOf(container(effect = graphOf(componentTransferSpec()))),
            )
        val duplicate = container(effect = graphOf(turbulenceSpec()))
        val tree = listOf(element = container(children = listOf(leaf, masked, duplicate)))
        assertEquals(
            expected = listOf("feTurbulence", "feOffset", "feComponentTransfer"),
            actual = collectAndroidDroppedFilterPrimitives(tree = tree),
        )
    }

    @Test
    fun `T5b an unfiltered tree collects nothing`() {
        val tree = listOf(element = container(children = listOf(element = container())))
        assertEquals(expected = emptyList(), actual = collectAndroidDroppedFilterPrimitives(tree = tree))
    }

    // -------------------------------------------------------------------------
    // T6 — The reporting seam: one Warning per distinct dropped primitive.
    // -------------------------------------------------------------------------

    @Test
    fun `T6a a dropped primitive surfaces one Warning naming it`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(element = container(effect = graphOf(turbulenceSpec()))),
            onIssue = issues::add,
        )
        assertEquals(expected = 1, actual = issues.size, message = "one issue per dropped primitive per document")
        val issue = issues.first()
        assertEquals(
            expected = Severity.Warning,
            actual = issue.severity,
            message = "degradation is recoverable — the element still draws",
        )
        assertTrue(
            actual = issue.message.contains(other = "feTurbulence"),
            message = "the issue must name the primitive; was: ${issue.message}",
        )
        assertEquals(expected = null, actual = issue.source, message = "runtime issues carry no XML source position")
    }

    @Test
    fun `T6b the same primitive used twice reports once`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree =
                listOf(
                    container(effect = graphOf(RenderEffectSpec.Offset(dx = 1f, dy = 1f))),
                    container(effect = graphOf(RenderEffectSpec.Offset(dx = 9f, dy = 9f))),
                ),
            onIssue = issues::add,
        )
        assertEquals(expected = listOf(element = androidDroppedPrimitiveIssue(name = "feOffset")), actual = issues)
    }

    @Test
    fun `T6c a fully supported document reports nothing`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(element = container(effect = graphOf(RenderEffectSpec.Blur(radius = 2f)))),
            onIssue = issues::add,
        )
        assertEquals(expected = emptyList(), actual = issues)
    }

    // -------------------------------------------------------------------------
    // T7 — Shader steps (`vk:effect`, ADR-0037): pass-throughs, stripped
    // before planning so they add no issue and cost the filter nothing.
    // -------------------------------------------------------------------------

    @Test
    fun `T7a an effect-only graph strips to zero nodes and reports nothing`() {
        val graph = graphOf(RenderEffectSpec.Shader(effect = "tint"))
        assertEquals(
            expected = emptyList(),
            actual = graph.withoutShaderSteps().nodes,
            message = "the only node is a trailing shader step",
        )
        assertEquals(
            expected = emptyList(),
            actual = androidDroppedFilterPrimitives(effect = graph),
            message = "the stripped graph triages as Unfiltered, so no nodes.last() reader is ever reached",
        )
    }

    @Test
    fun `T7b a filter followed by a shader step reports exactly what the filter alone reports`() {
        val filterOnly = graphOf(RenderEffectSpec.Offset(dx = 1f, dy = 1f), RenderEffectSpec.Blur(radius = 3f))
        val withStep =
            graphOf(
                RenderEffectSpec.Offset(dx = 1f, dy = 1f),
                RenderEffectSpec.Blur(radius = 3f),
                RenderEffectSpec.Shader(effect = "tint"),
            )
        assertEquals(
            expected = listOf(element = "feOffset"),
            actual = androidDroppedFilterPrimitives(effect = filterOnly),
        )
        assertEquals(
            expected = androidDroppedFilterPrimitives(effect = filterOnly),
            actual = androidDroppedFilterPrimitives(effect = withStep),
            message = "the step is stripped before planning: the filter keeps its route and its report",
        )
    }

    @Test
    fun `T7c only trailing shader steps are stripped`() {
        val middle = graphOf(RenderEffectSpec.Shader(effect = "a"), RenderEffectSpec.Blur(radius = 3f))
        assertEquals(
            expected = 2,
            actual = middle.withoutShaderSteps().nodes.size,
            message = "a middle step stays: dropping it would renumber the Node indices later nodes reference",
        )
        val trailing =
            graphOf(
                RenderEffectSpec.Blur(radius = 3f),
                RenderEffectSpec.Shader(effect = "a"),
                RenderEffectSpec.Shader(effect = "b"),
            )
        assertEquals(expected = 1, actual = trailing.withoutShaderSteps().nodes.size, message = "all trailing steps go")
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
                            FilterInputSpec.Node(index = index - 1)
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
        bounds = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
        effect = effect,
        mask = mask,
    )

/** A luminance [MaskSpec] whose coverage tree is [content]. */
private fun maskOf(vararg content: Renderable): MaskSpec =
    MaskSpec(
        content = content.toList().toPersistentList(),
        region = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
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
    return RenderEffectSpec.ComponentTransfer(tableR = ramp, tableG = ramp, tableB = ramp, tableA = ramp)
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
