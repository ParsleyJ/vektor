package com.parsleyj.vektor.render

import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.forEachNode

/** SVG filter primitive element names reported for effects the Android backend cannot draw. */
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

// Android filter-degradation knowledge (issue #294), platform-neutral and
// PURE like its sibling AndroidEffectPlan.kt: which primitives of a lowered
// filter graph the Android seam (RenderWithEffect.android.kt) silently
// renders WITHOUT. Kept in commonMain so the decision table is unit-testable
// on every target; only the reporting actual (EffectDegradation.android.kt)
// touches the Android runtime. Each arm mirrors a dispatch site in
// RenderWithEffect.android.kt and disappears as issues #197–#204 close.

/** `RenderEffect`-capable Android API level (`Build.VERSION_CODES.S`) — mirrors [planAndroidEffect]. */
internal const val RENDER_EFFECT_MIN_API: Int = 31

/**
 * The filter primitives of [effect] that the Android render seam SILENTLY
 * DROPS — the element still draws, but without these primitives' output —
 * given the device [apiLevel] (`Build.VERSION.SDK_INT`).
 *
 * Mirrors `renderWithEffect` in `RenderWithEffect.android.kt` exactly:
 *
 * - **Graph collapse:** Android applies only the graph's FINAL node, so
 *   every non-final node is dropped — except SVG-disabled pass-throughs
 *   (blur σ ≤ 0, morphology radius ≤ 0), whose loss is unobservable.
 * - **Final-node stubs:** `feComponentTransfer` (#198), `feOffset` (#199),
 *   `feMorphology` (#203, positive radii), `feConvolveMatrix` (#204) render
 *   unfiltered on every API level; `feColorMatrix` (#197) only below
 *   API 31 (no software fallback yet). The two/N-input and generator ops of
 *   [AndroidEffectPlan.Unsupported] render unfiltered everywhere.
 * - **Not degradation:** an in-error `feConvolveMatrix` anywhere suppresses
 *   the whole element on BOTH platforms (SVG §15.18), and the σ/radius ≤ 0
 *   disable guards pass the source through per spec — neither is reported.
 *
 * Returns distinct primitive names (`FE_TURBULENCE`, …) in graph order.
 * Pure: no Android runtime types in or out.
 */
internal fun androidDroppedFilterPrimitives(
    effect: FilterGraphSpec,
    apiLevel: Int,
): List<String> {
    val nodes = effect.nodes
    if (nodes.isEmpty()) {
        return emptyList()
    }
    // SVG §15.18 in-error: the whole element is suppressed on both platforms —
    // consistent output, nothing silently dropped.
    if (nodes.any { (it.op as? RenderEffectSpec.ConvolveMatrix)?.disabled == true }) {
        return emptyList()
    }
    val dropped = LinkedHashSet<String>()
    // Non-final nodes: dropped wholesale by the final-node-only collapse.
    for (node in nodes.dropLast(1)) {
        if (!isSpecDisabledPassThrough(node.op)) {
            dropped += primitiveName(node.op)
        }
    }
    val lastOp = nodes.last().op
    if (finalNodeRendersUnfiltered(lastOp, apiLevel)) {
        dropped += primitiveName(lastOp)
    }
    return dropped.toList()
}

/**
 * Walk a projected [tree] and collect [androidDroppedFilterPrimitives] over
 * every [Container.effect] — including containers nested in children and in
 * mask content — deduplicated across the whole document.
 *
 * This is the "once per dropped primitive per DOCUMENT" aggregation the
 * prepare-time reporting seam ([reportDroppedEffectPrimitives]) emits from;
 * pure and common so it is testable without an Android runtime.
 */
internal fun collectAndroidDroppedFilterPrimitives(
    tree: List<Renderable>,
    apiLevel: Int,
): List<String> {
    val dropped = LinkedHashSet<String>()
    tree.forEachNode(descendMaskContent = true) { node ->
        when (node) {
            is Container -> {
                node.effect?.let { dropped += androidDroppedFilterPrimitives(it, apiLevel) }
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
 * SVG disable semantics (mirrors `isDisabledPassThrough` in
 * `RenderWithEffect.skiko.kt` and the Android early-out guards): the op
 * passes its input through unchanged on BOTH platforms, so dropping it
 * loses no output.
 */
private fun isSpecDisabledPassThrough(op: RenderEffectSpec): Boolean =
    when (op) {
        is RenderEffectSpec.Blur -> op.radius <= 0f

        is RenderEffectSpec.Morphology -> op.rx <= 0f || op.ry <= 0f

        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        is RenderEffectSpec.ColorMatrix,
        is RenderEffectSpec.ComponentTransfer,
        is RenderEffectSpec.Offset,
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
 * Whether the Android seam renders the graph's FINAL node as an unfiltered
 * pass-through — one arm per `renderVia*` path in `RenderWithEffect.android.kt`
 * (`true` = that path is a RED stub or [AndroidEffectPlan.Unsupported]).
 */
private fun finalNodeRendersUnfiltered(
    op: RenderEffectSpec,
    apiLevel: Int,
): Boolean =
    when (op) {
        // Real on both tiers: RenderNode blur / offscreen stack-blur, the
        // drop-shadow composites, and the feFlood filled rect.
        is RenderEffectSpec.Blur,
        is RenderEffectSpec.DropShadow,
        is RenderEffectSpec.Flood,
        -> false

        // Real via RenderEffect.createColorFilterEffect on API ≥ 31; the
        // pre-S software fallback is still a stub (TODO(GREEN #197)).
        is RenderEffectSpec.ColorMatrix -> apiLevel < RENDER_EFFECT_MIN_API

        // RED stubs (TODO(GREEN #198/#199/#203/#204)): pass-through on every
        // API level. Non-positive morphology radii are the spec's own
        // disable-as-pass-through, not a degradation.
        is RenderEffectSpec.ComponentTransfer -> true

        is RenderEffectSpec.Offset -> true

        is RenderEffectSpec.Morphology -> op.rx > 0f && op.ry > 0f

        is RenderEffectSpec.ConvolveMatrix -> true

        // AndroidEffectPlan.Unsupported (#207/#208/#209/#211/#212/#213/#214/#215):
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
        -> error("planned op routed to unsupportedPrimitiveName: ${op::class}")
    }
