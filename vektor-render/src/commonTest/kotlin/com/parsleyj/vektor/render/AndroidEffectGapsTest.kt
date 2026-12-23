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
import com.parsleyj.vektor.render.internal.domain.reportAndroidDroppedFilterPrimitives
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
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
    // -------------------------------------------------------------------------
    // T1 — Single-node graphs Android renders FAITHFULLY report nothing.
    // -------------------------------------------------------------------------

    @Test
    fun `T1a a lone blur is applied on every API level and reports nothing`() {
        val dropped = androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Blur(4f)), apiLevel = 24)
        assertEquals(emptyList(), dropped, "feGaussianBlur has a real Android path on both tiers")
    }

    @Test
    fun `T1b a lone feFlood is applied and reports nothing`() {
        val flood = RenderEffectSpec.Flood(Color.Resolved(1f, 0f, 0f, 1f))
        assertEquals(emptyList(), androidDroppedFilterPrimitives(graphOf(flood), apiLevel = 31))
    }

    @Test
    fun `T1c feColorMatrix is real on API 31 and dropped below it`() {
        val graph = graphOf(colorMatrixSpec())
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graph, apiLevel = 31),
            "createColorFilterEffect covers feColorMatrix from API 31",
        )
        assertEquals(
            listOf("feColorMatrix"),
            androidDroppedFilterPrimitives(graph, apiLevel = 30),
            "pre-S has no software colour-matrix fallback yet",
        )
    }

    // -------------------------------------------------------------------------
    // T2 — Final-node RED stubs are reported by name on every API level.
    // -------------------------------------------------------------------------

    @Test
    fun `T2a feOffset and feComponentTransfer and feConvolveMatrix stubs are reported`() {
        assertEquals(
            listOf("feOffset"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Offset(3f, 4f)), apiLevel = 34),
        )
        assertEquals(
            listOf("feComponentTransfer"),
            androidDroppedFilterPrimitives(graphOf(componentTransferSpec()), apiLevel = 34),
        )
        assertEquals(
            listOf("feConvolveMatrix"),
            androidDroppedFilterPrimitives(graphOf(convolveSpec(disabled = false)), apiLevel = 34),
        )
    }

    @Test
    fun `T2b feMorphology is reported only for positive radii`() {
        val positive = RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 2f, ry = 2f)
        val disabledByRadius = RenderEffectSpec.Morphology(MorphologyOperator.Dilate, rx = 0f, ry = 2f)
        assertEquals(listOf("feMorphology"), androidDroppedFilterPrimitives(graphOf(positive), apiLevel = 34))
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graphOf(disabledByRadius), apiLevel = 34),
            "radius ≤ 0 is SVG's own disable-as-pass-through, identical on both platforms",
        )
    }

    @Test
    fun `T2c the AndroidEffectPlan Unsupported family is reported by name`() {
        assertEquals(
            listOf("feTurbulence"),
            androidDroppedFilterPrimitives(graphOf(turbulenceSpec()), apiLevel = 34),
        )
        assertEquals(
            listOf("feTile"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Tile), apiLevel = 34),
        )
        assertEquals(
            listOf("feMerge"),
            androidDroppedFilterPrimitives(graphOf(RenderEffectSpec.Merge), apiLevel = 34),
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
            androidDroppedFilterPrimitives(graph, apiLevel = 34),
            "only the last node survives the Android collapse",
        )
    }

    @Test
    fun `T3b a spec-disabled non-final node is not reported`() {
        val graph = graphOf(RenderEffectSpec.Blur(0f), RenderEffectSpec.Blur(3f))
        assertEquals(
            emptyList(),
            androidDroppedFilterPrimitives(graph, apiLevel = 34),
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
            androidDroppedFilterPrimitives(graph, apiLevel = 34),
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
            androidDroppedFilterPrimitives(graph, apiLevel = 34),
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
            collectAndroidDroppedFilterPrimitives(tree, apiLevel = 34),
        )
    }

    @Test
    fun `T5b an unfiltered tree collects nothing`() {
        val tree = listOf(container(children = listOf(container())))
        assertEquals(emptyList(), collectAndroidDroppedFilterPrimitives(tree, apiLevel = 24))
    }

    // -------------------------------------------------------------------------
    // T6 — The reporting seam: one Warning per distinct dropped primitive.
    // -------------------------------------------------------------------------

    @Test
    fun `T6a a dropped primitive surfaces one Warning naming it`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(container(effect = graphOf(turbulenceSpec()))),
            apiLevel = 34,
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
            apiLevel = 34,
            onIssue = issues::add,
        )
        assertEquals(listOf(androidDroppedPrimitiveIssue("feOffset")), issues)
    }

    @Test
    fun `T6c a fully supported document reports nothing`() {
        val issues = mutableListOf<SvgIssue>()
        reportAndroidDroppedFilterPrimitives(
            tree = listOf(container(effect = graphOf(RenderEffectSpec.Blur(2f)))),
            apiLevel = 31,
            onIssue = issues::add,
        )
        assertEquals(emptyList(), issues)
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
