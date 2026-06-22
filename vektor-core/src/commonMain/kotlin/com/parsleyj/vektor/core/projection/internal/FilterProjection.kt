package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import kotlin.math.abs

/**
 * Resolves a `filter="url(#id)"` reference in [SvgDocument] into a
 * [RenderEffectSpec] (or `null` on failure/unresolved).
 *
 * Issue #70 subset: only the FIRST supported [FilterPrimitive] is mapped;
 * every additional primitive in the same `<filter>` is silently dropped (the
 * subset models a single-primitive filter per element). Unsupported primitives
 * produce an Info issue at PARSE time (see [parseFilterPrimitives]) and never
 * reach this resolver.
 *
 * **Filter-region approximation (documented simplification):** `filterUnits`,
 * `primitiveUnits`, `x/y/width/height` on `<filter>` are ignored. The outset
 * used by the renderer (3σ for blur; abs(dx)+3σ / abs(dy)+3σ for drop-shadow)
 * is sufficient for the spec's default `-10%…+20%` region on typical content.
 */
internal object FilterProjection {
    /**
     * Resolve `filter` (a bare SVG id, or null) against [doc] and return
     * the corresponding [RenderEffectSpec], or `null` if the reference is
     * absent, unresolvable, or the filter contains no supported primitive.
     *
     * An unresolvable (non-null) reference reports one [Severity.Warning]
     * into [onIssue].
     */
    fun resolve(
        doc: SvgDocument,
        filterId: String?,
        onIssue: IssueSink,
    ): RenderEffectSpec? {
        filterId ?: return null
        val filter = doc.filterById(filterId)
        if (filter == null) {
            onIssue.report(
                SvgIssue(
                    Severity.Warning,
                    "filter reference url(#$filterId) could not be resolved; element renders unfiltered",
                    null,
                ),
            )
            return null
        }
        val primitive = filter.primitives.firstOrNull() ?: return null
        return primitiveToSpec(primitive)
    }

    /**
     * Map a [FilterPrimitive] to a [RenderEffectSpec].
     * - [FilterPrimitive.GaussianBlur] → [RenderEffectSpec.Blur]: radius = stdDeviation (σ).
     * - [FilterPrimitive.DropShadow] → [RenderEffectSpec.DropShadow]: color is
     *   flood-color pre-multiplied by flood-opacity.
     */
    private fun primitiveToSpec(primitive: FilterPrimitive): RenderEffectSpec =
        when (primitive) {
            is FilterPrimitive.GaussianBlur -> {
                RenderEffectSpec.Blur(radius = primitive.stdDeviation)
            }

            is FilterPrimitive.DropShadow -> {
                // Pre-multiply flood-color by flood-opacity into the alpha channel.
                val c = primitive.floodColor
                val alpha = c.a * primitive.floodOpacity
                RenderEffectSpec.DropShadow(
                    dx = primitive.dx,
                    dy = primitive.dy,
                    radius = primitive.stdDeviation,
                    color = Color.Resolved(c.r, c.g, c.b, alpha),
                )
            }
        }

    /**
     * Outset [bounds] to give the blur/shadow room to spread without
     * being clipped by the layer rect. Used both for [Container.bounds]
     * (so parent layers and canvas-fit don't clip the halo) and for the
     * `saveLayer` rect in the renderer.
     *
     * **Approximation:** 3σ covers >99% of a Gaussian kernel; shadow adds
     * the absolute offset on top. The spec's filter-region attributes are
     * ignored in this subset.
     */
    fun outsetBounds(
        bounds: Rect,
        spec: RenderEffectSpec,
    ): Rect {
        val (padX, padY) = spreadPadding(spec)
        return Rect(
            bounds.x - padX,
            bounds.y - padY,
            bounds.width + 2f * padX,
            bounds.height + 2f * padY,
        )
    }

    /**
     * Per-axis spread padding for [spec]: the number of pixels the
     * effect can bleed beyond the child bounds in each direction.
     *
     * For blur: 3σ covers >99% of the Gaussian kernel.
     * For drop-shadow: 3σ for the blur halo PLUS the absolute offset
     * so the shadow centre is never clipped.
     */
    private fun spreadPadding(spec: RenderEffectSpec): Pair<Float, Float> =
        when (spec) {
            is RenderEffectSpec.Blur -> Pair(3f * spec.radius, 3f * spec.radius)
            is RenderEffectSpec.DropShadow -> Pair(abs(spec.dx) + 3f * spec.radius, abs(spec.dy) + 3f * spec.radius)
        }
}
