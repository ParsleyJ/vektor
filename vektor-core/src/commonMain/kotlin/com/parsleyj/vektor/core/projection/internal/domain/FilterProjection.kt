package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.internal.domain.issueValue
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.internal.domain.SvgInitialValues
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlin.math.abs

/** Gaussian blur extent in standard deviations: the blur reaches three sigma on each side. */
private const val BLUR_EXTENT_SIGMAS: Float = 3f

/**
 * Lower an `feImage` fragment reference to projected
 * renderables: looks [id] up in [scope]'s document, guards recursion through
 * [ProjectionScope.visited] (a repeated id — self-recursive or
 * mutually-recursive `feImage` chains — reports a Warning and returns
 * `null`, disabling the primitive), and projects the referenced element
 * through [ProjectionScope.lower] in its own user space.
 *
 * Relocated from the former `ProjectionScope` fragment-lowering adapter: the fragment
 * lookup+cycle-guard is `feImage`-specific, so it belongs beside the rest of the filter
 * machinery rather than on the shared scope.
 *
 * **Visibility note:** declared `internal` rather than file-private because
 * [imageToSpec] (in `FilterPrimitiveLowering.kt`) is the actual call site —
 * `scope` is threaded through `buildGraph` and `primitiveToSpec` down to it.
 */
internal fun projectFragment(
    scope: ProjectionScope,
    id: String,
): ImmutableList<Renderable>? {
    if (id in scope.visited) {
        scope.onIssue.report(
            SvgIssue(Severity.Warning, "feImage href '#${id.issueValue()}' is recursive; primitive disabled", null),
        )
        return null
    }
    val target = scope.doc.nodeById(id) ?: return null
    val lowered = scope.lower(target, scope.visited + id, ProjectionMode.Rendered) ?: return null
    return persistentListOf(lowered)
}

/**
 * Resolves a [FilterValue] against an [SvgDocument] into a [FilterGraphSpec]
 * consumed by the renderer, or `null` when no filter applies.
 *
 * **Filter lifecycle — the one place the three vocabularies meet:**
 * a filter crosses three layers, each with its own types:
 *
 * 1. **Model** — `model/FilterPrimitives.kt`: [FilterPrimitive] and its
 *    value types, produced by the parser from `fe*` elements. Raw strings
 *    (`in`/`result` names) and unresolved units.
 * 2. **Spec IR** — `projection/FilterSpec.kt`: [FilterGraphSpec] →
 *    [FilterNodeSpec] → [RenderEffectSpec], produced HERE. Names are
 *    resolved to [FilterInputSpec] references and units to user-space
 *    floats; the renderer never sees strings.
 * 3. **Platform effect** — the render module's backends lower each
 *    [RenderEffectSpec] to a platform image filter (Skia `ImageFilter` on
 *    skiko; Android support is partial and documented in the render
 *    module's per-primitive support table).
 *
 * Model → spec naming maps 1:1 ([FilterPrimitive.Blend] →
 * [RenderEffectSpec.Blend], etc.) with two exceptions:
 * [FilterPrimitive.GaussianBlur] → [RenderEffectSpec.Blur], and
 * [FilterPrimitive.Image] → [RenderEffectSpec.ImageRaster] (raster `href`)
 * or [RenderEffectSpec.ImageFragment] (same-document fragment reference).
 *
 * Both [FilterValue] arms are handled: [FilterValue.Ref] resolves via the
 * document's element index; [FilterValue.Inline] uses its inline primitive
 * list directly. Every primitive in the list becomes one [FilterNodeSpec]:
 * `in`/`result` names are resolved here to [FilterInputSpec]
 * references, so the renderer never sees name strings.
 *
 * **Filter-region approximation (documented simplification):** `filterUnits`,
 * `primitiveUnits`, and explicit `x/y/width/height` on `<filter>` are ignored.
 * [outsetBounds] approximates the SVG default filter region (see its KDoc).
 */
internal object FilterProjection {
    /**
     * Resolve [filter] against [doc] and return the corresponding
     * [FilterGraphSpec], or `null` when no renderable filter applies.
     *
     * - `null` → `null` (no filter; element renders unfiltered).
     * - [FilterValue.Ref] → look up the named `<filter>` in [doc]'s element
     *   index and lower its primitive list. An unresolvable id emits one
     *   [Severity.Warning] into [onIssue] and returns `null`.
     * - [FilterValue.Inline] → lower [FilterValue.Inline.primitives] directly.
     *
     * An empty primitive list resolves to `null` (nothing to apply).
     *
     * **Name resolution (Filter Effects §9.4):**
     * - unset `in` → previous node's output; [FilterInputSpec.SourceGraphic]
     *   for the first primitive;
     * - `result` names scope last-definition-wins and only reach LATER
     *   primitives (document order is therefore already topological);
     * - an unknown `in` name warns and falls back to the unset-`in` default —
     *   including `BackgroundImage`/`BackgroundAlpha` (removed from Filter
     *   Effects L1; ADR-0017) and the unsupported `FillPaint`/`StrokePaint`,
     *   which get their own Warning text.
     *
     * [currentColor] is the `color` of the filtered element. A primitive takes it
     * for a `currentColor` the cascade has not settled (a document projected
     * without one), as gradient stops do.
     */
    internal fun project(
        scope: ProjectionScope,
        filter: FilterValue?,
        subjectBounds: Rect = Rect(0f, 0f, 0f, 0f),
        currentColor: Color.Resolved = SvgInitialValues.COLOR,
    ): FilterGraphSpec? {
        val doc = scope.doc
        val onIssue = scope.onIssue
        val viewport = scope.rootViewBox
        return when (filter) {
            null -> {
                null
            }

            is FilterValue.Ref -> {
                val svgFilter = doc.filterById(filter.id)
                if (svgFilter == null) {
                    onIssue.report(
                        SvgIssue(
                            Severity.Warning,
                            "filter reference url(#${filter.id.issueValue()}) could not be resolved; element renders unfiltered",
                            null,
                        ),
                    )
                    null
                } else {
                    buildGraph(
                        svgFilter.primitives,
                        onIssue,
                        UnitsContext(
                            bbox = subjectBounds,
                            viewport = viewport,
                            primitiveUnits = svgFilter.primitiveUnits,
                            region = resolveFilterRegion(svgFilter, subjectBounds, viewport),
                            currentColor = currentColor,
                        ),
                        scope,
                        linearRgb = svgFilter.colorInterpolationLinear,
                    )
                }
            }

            is FilterValue.Inline -> {
                // CSS filter functions carry no region/units surface: default
                // region approximation, userSpaceOnUse primitive lengths.
                buildGraph(
                    filter.primitives,
                    onIssue,
                    UnitsContext(
                        bbox = subjectBounds,
                        viewport = viewport,
                        primitiveUnits = FilterUnits.USER_SPACE_ON_USE,
                        region = null,
                        currentColor = currentColor,
                    ),
                    scope,
                    // CSS filter functions are defined in sRGB (Filter Effects
                    // L1 §2): color-interpolation-filters does not apply.
                    linearRgb = false,
                )
            }
        }
    }

    /**
     * Expand [bounds] by the graph's aggregated spread so parent layers and the
     * canvas-fit pass do not clip the rendered output. Used for both
     * [Container.bounds] and the `saveLayer` rect in the renderer.
     *
     * The aggregate is the **sum** of every node's [spreadPadding] — a
     * conservative superset of any actual input chain (a chained
     * blur-then-offset genuinely needs both pads; parallel branches need at
     * most the larger, which the sum covers). For a single-node graph this is
     * exactly the per-effect outset of the single-effect model.
     *
     * `feFlood` is special-cased here: the SVG default filter region is
     * **bbox-relative** (−10%/+10% of [bounds] width and height), so its outset
     * must be computed against the actual bbox dimensions rather than as a
     * content-unit constant. [spreadPadding]'s Flood arm returns `(0, 0)` and is
     * never reached in practice.
     *
     * **Approximation:** 3σ covers >99% of a Gaussian kernel; shadow adds the
     * absolute offset on top. All other filter-region attributes (`x`, `y`,
     * `width`, `height`, `filterUnits`, `primitiveUnits`) are ignored.
     */
    internal fun outsetBounds(
        bounds: Rect,
        graph: FilterGraphSpec,
    ): Rect {
        // An explicit filter region IS the layer rect —
        // resvg clips the filter output to it, and so does the saveLayer the
        // renderer opens over these bounds. The heuristic outset below only
        // approximates the DEFAULT region for filters that author none.
        graph.region?.let { return it }
        var padX = 0f
        var padY = 0f
        for (node in graph.nodes) {
            // feFlood fills the SVG default filter region: bbox outset by 10% on
            // every side (x=-10% y=-10% width=120% height=120%). The outset is
            // proportional to the bbox dimensions — available here but NOT in
            // spreadPadding — so it is special-cased before the generic path.
            val outset =
                when (node.op) {
                    // Region-filling ops: feFlood plus the F4 generators and
                    // lighting primitives all fill the SVG
                    // default filter region — bbox outset by 10% per side —
                    // so their outset is bbox-proportional like Flood's.
                    is RenderEffectSpec.Flood,
                    is RenderEffectSpec.DiffuseLighting,
                    is RenderEffectSpec.SpecularLighting,
                    is RenderEffectSpec.Turbulence,
                    is RenderEffectSpec.ImageRaster,
                    is RenderEffectSpec.ImageFragment,
                    -> Pair(DEFAULT_REGION_OUTSET * bounds.width, DEFAULT_REGION_OUTSET * bounds.height)

                    else -> spreadPadding(node.op)
                }
            padX += outset.first
            padY += outset.second
        }
        return Rect(
            bounds.x - padX,
            bounds.y - padY,
            bounds.width + 2f * padX,
            bounds.height + 2f * padY,
        )
    }

    /**
     * Per-axis symmetric outset (in each direction) by which [outsetBounds]
     * expands [Container.bounds] so the effect is not clipped by the layer rect.
     *
     * - [RenderEffectSpec.Blur]: `3σ` covers >99% of the Gaussian kernel.
     * - [RenderEffectSpec.DropShadow]: `3σ + abs(dx)`/`abs(dy)` — the blur
     *   halo PLUS the absolute offset so the shadow centre is not clipped
     *   regardless of the sign of dx/dy.
     * - [RenderEffectSpec.Flood]: `(0, 0)` — kept for exhaustiveness only; this arm
     *   is NEVER reached for Flood in practice. The actual outset is the SVG default
     *   filter region (10% of each bbox dimension), computed in [outsetBounds] where
     *   the bbox is available.
     * - [RenderEffectSpec.ColorMatrix] / [RenderEffectSpec.ComponentTransfer]:
     *   `0` — per-pixel colour ops; source geometry is unchanged.
     * - [RenderEffectSpec.Offset]: `abs(dx)` × `abs(dy)` symmetric pad. A
     *   symmetric superset is safe regardless of sign, mirroring the DropShadow
     *   offset term.
     * - [RenderEffectSpec.Morphology]: `max(rx, 0)` × `max(ry, 0)`. Dilate
     *   grows content outward; erode shrinks inward and needs no outset, so
     *   negative/zero radii clamp to zero. The actual disable-guard for ≤ 0
     *   radii (SVG §15.21) lives in the skiko/Android `renderWithEffect` call
     *   site, mirroring the Blur σ ≤ 0 guard.
     * - [RenderEffectSpec.ConvolveMatrix]: `orderX` × `orderY` (the kernel cell
     *   extent), or `0` × `0` when [RenderEffectSpec.ConvolveMatrix.disabled].
     *   The convolution samples across the full kernel neighbourhood, so the
     *   layer rect must be large enough to include the border-adjacent samples.
     *   The in-error disable-guard lives in the skiko/Android `renderWithEffect`
     *   call site.
     */
    private fun spreadPadding(spec: RenderEffectSpec): Pair<Float, Float> =
        when (spec) {
            is RenderEffectSpec.Blur -> {
                Pair(BLUR_EXTENT_SIGMAS * spec.radius, BLUR_EXTENT_SIGMAS * spec.radius)
            }

            is RenderEffectSpec.DropShadow -> {
                Pair(abs(spec.dx) + BLUR_EXTENT_SIGMAS * spec.radius, abs(spec.dy) + BLUR_EXTENT_SIGMAS * spec.radius)
            }

            // Generator (feFlood): fills the SVG default filter
            // region (-10%/+10% of the bbox). The outset is bbox-relative, so
            // it is computed in outsetBounds (where the bbox is available);
            // this (0,0) arm is kept for exhaustiveness but is never reached.
            is RenderEffectSpec.Flood -> {
                Pair(0f, 0f)
            }

            // Per-pixel colour ops: no geometric outset.
            is RenderEffectSpec.ColorMatrix -> {
                Pair(0f, 0f)
            }

            // Per-pixel, per-channel op: no geometric outset.
            is RenderEffectSpec.ComponentTransfer -> {
                Pair(0f, 0f)
            }

            // Geometric shift: symmetric abs outset so the displaced content is
            // not clipped regardless of the sign of dx/dy.
            is RenderEffectSpec.Offset -> {
                Pair(abs(spec.dx), abs(spec.dy))
            }

            // Outset by the kernel radius so dilate's fattened content is not
            // clipped by the layer rect. Erode shrinks inward; no outset needed,
            // so negative radii are clamped to zero.
            is RenderEffectSpec.Morphology -> {
                Pair(maxOf(spec.rx, 0f), maxOf(spec.ry, 0f))
            }

            // Outset by the kernel cell extent so the convolution's neighbourhood
            // sampling is not clipped by the layer rect. A disabled (in-error)
            // primitive applies no effect, so it needs no outset.
            is RenderEffectSpec.ConvolveMatrix -> {
                convolutionPadding(spec)
            }

            // Compositing ops combine inputs in place; each input's own spread
            // is already summed into the chain aggregate.
            is RenderEffectSpec.Blend -> {
                Pair(0f, 0f)
            }

            is RenderEffectSpec.Composite -> {
                Pair(0f, 0f)
            }

            RenderEffectSpec.Merge -> {
                Pair(0f, 0f)
            }

            // Lighting reads a 3x3 neighbourhood for the surface normal —
            // no meaningful geometric outset.
            is RenderEffectSpec.DiffuseLighting -> {
                Pair(0f, 0f)
            }

            is RenderEffectSpec.SpecularLighting -> {
                Pair(0f, 0f)
            }

            // Generators fill their region in place.
            is RenderEffectSpec.Turbulence -> {
                Pair(0f, 0f)
            }

            is RenderEffectSpec.ImageRaster -> {
                Pair(0f, 0f)
            }

            is RenderEffectSpec.ImageFragment -> {
                Pair(0f, 0f)
            }

            // The maximum displacement per axis is scale/2 in either direction
            // (channel value 0 or 1 vs the 0.5 zero point, SVG §15.15).
            is RenderEffectSpec.DisplacementMap -> {
                Pair(abs(spec.scale) / 2f, abs(spec.scale) / 2f)
            }

            // feTile fills its own subregion; the explicit region (which every
            // tile fixture authors) bounds the graph, so no extra outset.
            RenderEffectSpec.Tile -> {
                Pair(0f, 0f)
            }
        }

    private fun convolutionPadding(spec: RenderEffectSpec.ConvolveMatrix): Pair<Float, Float> =
        if (spec.disabled) {
            Pair(0f, 0f)
        } else {
            Pair(spec.orderX.toFloat(), spec.orderY.toFloat())
        }
}
