package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import kotlinx.collections.immutable.toPersistentList

// SVG element names used when reporting filter primitives dropped by the Android backend.
private const val FE_TURBULENCE: String = "feTurbulence"
private const val FE_GAUSSIAN_BLUR: String = "feGaussianBlur"
private const val FE_DROP_SHADOW: String = "feDropShadow"
private const val FE_FLOOD: String = "feFlood"
private const val FE_COLOR_MATRIX: String = "feColorMatrix"
private const val FE_COMPONENT_TRANSFER: String = "feComponentTransfer"
private const val FE_OFFSET: String = "feOffset"
private const val FE_MORPHOLOGY: String = "feMorphology"
private const val FE_CONVOLVE_MATRIX: String = "feConvolveMatrix"
private const val FE_BLEND: String = "feBlend"
private const val FE_COMPOSITE: String = "feComposite"
private const val FE_MERGE: String = "feMerge"
private const val FE_DISPLACEMENT_MAP: String = "feDisplacementMap"
private const val FE_TILE: String = "feTile"
private const val FE_DIFFUSE_LIGHTING: String = "feDiffuseLighting"
private const val FE_SPECULAR_LIGHTING: String = "feSpecularLighting"
private const val FE_IMAGE: String = "feImage"
private const val VK_EFFECT_STEP: String = "vk:effect"

// Android filter-degradation knowledge, platform-neutral and
// PURE like its sibling AndroidEffectPlan.kt: which primitives of a lowered
// filter graph the Android seam (RenderWithEffect.android.kt) silently
// renders WITHOUT. Kept in commonMain so the decision table is unit-testable
// on every target; only the reporting actual (EffectDegradation.android.kt)
// touches the Android runtime. Each arm mirrors a dispatch site in
// RenderWithEffect.android.kt and disappears as the matching Android effects are
// implemented.

/** First Android API level with `RenderEffect` (`Build.VERSION_CODES.S`). */
internal const val RENDER_EFFECT_MIN_API: Int = 31

/**
 * [this] graph without its trailing shader steps (`vk:effect`, ADR-0037).
 *
 * Every platform lowers a shader step as a pass-through of its input until
 * the effect registry lands, so the Android seam plans and reports the graph
 * as if the step were absent: the filter before it keeps its existing route
 * and its existing degradation report, and an effect-only graph draws
 * unfiltered with no issue. Only TRAILING steps are dropped — the projection
 * appends the step last, and dropping a middle node would renumber the
 * [FilterInputSpec.Node] indices the remaining nodes reference.
 */
internal fun FilterGraphSpec.withoutShaderSteps(): FilterGraphSpec {
    val kept = nodes.dropLastWhile { node -> isShaderStep(node.op) }
    return if (kept.size == nodes.size) {
        this
    } else {
        copy(nodes = kept.toPersistentList())
    }
}

/**
 * Whether [op] is a shader step (`vk:effect`). An exhaustive `when` with no
 * `else`, so a new [RenderEffectSpec] subtype forces a decision here
 * instead of silently counting as a filter primitive.
 */
private fun isShaderStep(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Shader -> true

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> false
    }

/**
 * The filter primitives of [effect] that the Android render seam SILENTLY
 * DROPS — the element still draws, but without these primitives' output.
 *
 * Mirrors `renderWithEffect` in `RenderWithEffect.android.kt` exactly:
 *
 * - **Graph collapse:** Android applies only the graph's FINAL node, so
 *   every non-final node is dropped — except SVG-disabled pass-throughs
 *   (blur σ ≤ 0, morphology radius ≤ 0), whose loss is unobservable.
 * - **Final-node stubs:** `feComponentTransfer`, `feOffset`,
 *   `feMorphology` (positive radii), `feConvolveMatrix` render
 *   unfiltered on every API level. The two/N-input and generator ops of
 *   [AndroidEffectPlan.Unsupported] render unfiltered everywhere.
 * - **Not degradation:** an in-error `feConvolveMatrix` anywhere suppresses
 *   the whole element on BOTH platforms (SVG §15.18), and the σ/radius ≤ 0
 *   disable guards pass the source through per spec — neither is reported.
 *
 * Returns distinct SVG element names (`feTurbulence`, …) in graph order.
 * Pure: no Android runtime types in or out.
 */
internal fun androidDroppedFilterPrimitives(effect: FilterGraphSpec): List<String> {
    // Shader steps are pass-throughs for now: plan and report the graph as
    // if they were absent, so they add no issue and cost the filter before
    // them nothing.
    val planned = effect.withoutShaderSteps()
    when (triageEffect(planned)) {
        // SVG §15.18 in-error: the whole element is suppressed on both platforms —
        // consistent output, nothing silently dropped.
        EffectTriage.Unfiltered,
        EffectTriage.Suppressed,
        -> {
            return emptyList()
        }

        EffectTriage.Filtered -> {
            Unit
        }
    }
    val nodes = planned.nodes
    val dropped = LinkedHashSet<String>()
    // Non-final nodes: dropped wholesale by the final-node-only collapse.
    for (node in nodes.dropLast(1)) {
        if (!isDisabledPassThrough(node.op)) {
            dropped += primitiveName(node.op)
        }
    }
    val lastOp = nodes.last().op
    if (finalNodeRendersUnfiltered(lastOp)) {
        dropped += primitiveName(lastOp)
    }
    return dropped.toList()
}

/**
 * Walk a projected [tree] and collect [androidDroppedFilterPrimitives] over
 * every [Container.effect] — including containers nested in children, in
 * mask content and in pattern tiles — deduplicated across the whole document.
 *
 * This is the "once per dropped primitive per DOCUMENT" aggregation the
 * prepare-time reporting seam
 * ([com.parsleyj.vektor.render.internal.outbound.reportDroppedEffectPrimitives]) emits from;
 * pure and common so it is testable without an Android runtime.
 */
internal fun collectAndroidDroppedFilterPrimitives(tree: List<Renderable>): List<String> {
    val dropped = LinkedHashSet<String>()
    tree.forEachDrawnNode { node ->
        when (node) {
            is Container -> {
                node.effect?.let { dropped += androidDroppedFilterPrimitives(it) }
                Unit
            }

            // Leaves carry no filter graph of their own — a filtered leaf is
            // wrapped by projection in a synthetic Container that does.
            is PathLike,
            is ImageLike,
            is TextLike,
            is SlotMarker,
            -> {
                Unit
            }
        }
    }
    return dropped.toList()
}

/**
 * Whether the Android seam renders the graph's FINAL node as an unfiltered
 * pass-through — one arm per `renderVia*` path in `RenderWithEffect.android.kt`
 * (`true` = that path is a RED stub or [AndroidEffectPlan.Unsupported]).
 */
internal fun finalNodeRendersUnfiltered(op: RenderEffectSpec): Boolean =
    when (op) {
        // Drawn on every API level.
        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        -> false

        // RED stubs (TODO): pass-through on every
        // API level. Non-positive morphology radii are the spec's own
        // disable-as-pass-through, not a degradation.
        is RenderEffectSpec.ComponentTransfer -> true

        is RenderEffectSpec.Offset -> true

        is RenderEffectSpec.Morphology -> op.rx > 0f && op.ry > 0f

        is RenderEffectSpec.ConvolveMatrix -> true

        // AndroidEffectPlan.Unsupported:
        // documented degraded output — children render unfiltered.
        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> true

        // A pass-through for now (no registry yet); trailing steps are
        // stripped before this is consulted, so this arm is defensive.
        is RenderEffectSpec.Shader -> true
    }

/**
 * Whether the FINAL node of [effect], which must have one, draws the element's alpha (`in="SourceAlpha"`) and not
 * its colours. A node that renders unfiltered keeps the colours.
 */
internal fun finalNodeReadsSourceAlpha(effect: FilterGraphSpec): Boolean {
    val last = effect.nodes.last()
    return !finalNodeRendersUnfiltered(last.op) && readsSourceAlpha(effect, last)
}

/** Android skips the earlier nodes, so an input of [node] counts through those that would change nothing. */
private tailrec fun readsSourceAlpha(
    effect: FilterGraphSpec,
    node: FilterNodeSpec,
): Boolean =
    when (val input = node.inputs.firstOrNull()) {
        FilterInputSpec.SourceAlpha -> {
            true
        }

        is FilterInputSpec.Node -> {
            val earlier = effect.nodes[input.index]
            if (isDisabledPassThrough(earlier.op)) {
                readsSourceAlpha(effect, earlier)
            } else {
                false
            }
        }

        FilterInputSpec.SourceGraphic,
        null,
        -> {
            false
        }
    }

/**
 * The SVG source-element name of a lowered filter op.
 *
 * Split along the same seam [planAndroidEffect] splits on — ops that get a
 * dedicated [AndroidEffectPlan] arm ([plannedPrimitiveName]) vs the
 * [AndroidEffectPlan.Unsupported] family ([unsupportedPrimitiveName]) — so
 * each `when` stays a readable table instead of one 18-arm block.
 */
private fun primitiveName(op: RenderEffectSpec): String =
    when (op) {
        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.ConvolveMatrix,
        -> plannedPrimitiveName(op)

        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> unsupportedPrimitiveName(op)

        // Unreachable: trailing shader steps are stripped before drop
        // reporting, and a non-final one is a disabled pass-through, which
        // the reporting loop skips. Named honestly if that ever changes.
        is RenderEffectSpec.Shader -> VK_EFFECT_STEP
    }

/** Name of an op that [planAndroidEffect] maps to a dedicated [AndroidEffectPlan] arm. */
private fun plannedPrimitiveName(op: RenderEffectSpec): String =
    when (op) {
        is RenderEffectSpec.Blur -> FE_GAUSSIAN_BLUR

        is RenderEffectSpec.DropShadow -> FE_DROP_SHADOW

        is RenderEffectSpec.Flood -> FE_FLOOD

        is RenderEffectSpec.ColorMatrix -> FE_COLOR_MATRIX

        is RenderEffectSpec.ComponentTransfer -> FE_COMPONENT_TRANSFER

        is RenderEffectSpec.Offset -> FE_OFFSET

        is RenderEffectSpec.Morphology -> FE_MORPHOLOGY

        is RenderEffectSpec.ConvolveMatrix -> FE_CONVOLVE_MATRIX

        is RenderEffectSpec.Blend,
        is RenderEffectSpec.Composite,
        RenderEffectSpec.Merge,
        is RenderEffectSpec.DisplacementMap,
        RenderEffectSpec.Tile,
        is RenderEffectSpec.DiffuseLighting,
        is RenderEffectSpec.SpecularLighting,
        is RenderEffectSpec.Turbulence,
        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        is RenderEffectSpec.Shader,
        -> error("unplanned op routed to plannedPrimitiveName: ${op::class}")
    }

/** Name of an op that [planAndroidEffect] maps to [AndroidEffectPlan.Unsupported] (both `feImage` forms share one name). */
private fun unsupportedPrimitiveName(op: RenderEffectSpec): String =
    when (op) {
        is RenderEffectSpec.Blend -> FE_BLEND

        is RenderEffectSpec.Composite -> FE_COMPOSITE

        RenderEffectSpec.Merge -> FE_MERGE

        is RenderEffectSpec.DisplacementMap -> FE_DISPLACEMENT_MAP

        RenderEffectSpec.Tile -> FE_TILE

        is RenderEffectSpec.DiffuseLighting -> FE_DIFFUSE_LIGHTING

        is RenderEffectSpec.SpecularLighting -> FE_SPECULAR_LIGHTING

        is RenderEffectSpec.Turbulence -> FE_TURBULENCE

        is RenderEffectSpec.ImageRaster,
        is RenderEffectSpec.ImageFragment,
        -> FE_IMAGE

        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
        is RenderEffectSpec.Morphology,
        is RenderEffectSpec.ConvolveMatrix,
        is RenderEffectSpec.Shader,
        -> error("planned op routed to unsupportedPrimitiveName: ${op::class}")
    }
