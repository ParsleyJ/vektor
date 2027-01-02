package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.scene.projection.FilterGraphSpec
import com.parsleyj.vektor.scene.projection.FilterInputSpec
import com.parsleyj.vektor.scene.projection.FilterNodeSpec
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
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
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "feImage href '#${id.issueValue()}' is recursive; primitive disabled",
                    source = null,
                ),
        )
        return null
    }
    val target = scope.doc.nodeById(svgId = id) ?: return null
    val content = scope.inside(viewport = scope.ctx.viewportLookup.around(nodeId = target.nodeId))
    val lowered =
        content.lower(node = target, visited = scope.visited + id, mode = ProjectionMode.Rendered) ?: return null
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
 * **Filter region:** a `<filter>` always has one ([resolveFilterRegion]), and
 * the renderer draws nothing of its result outside. The CSS filter functions
 * have none: [outsetBounds] makes room for what they draw.
 *
 * **Colour space:** each primitive can have its own; the others use that of the
 * `<filter>`. CSS filter functions stay in sRGB.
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
        subjectBounds: Rect = Rect(x = 0f, y = 0f, width = 0f, height = 0f),
        currentColor: Color.Resolved = SvgInitialValues.COLOR,
    ): FilterGraphSpec? {
        val doc = scope.doc
        val onIssue = scope.onIssue
        val viewport =
            scope.viewport?.let { size -> Rect(x = 0f, y = 0f, width = size.width, height = size.height) }
                ?: subjectBounds
        return when (filter) {
            null -> {
                null
            }

            is FilterValue.Ref -> {
                val svgFilter = doc.filterById(svgId = filter.id)
                if (svgFilter == null) {
                    onIssue.report(
                        issue =
                            SvgIssue(
                                severity = Severity.Warning,
                                message = "filter reference url(#${filter.id.issueValue()}) could not be resolved; element renders unfiltered",
                                source = null,
                            ),
                    )
                    null
                } else {
                    val region = resolveFilterRegion(filter = svgFilter, bbox = subjectBounds, viewport = viewport)
                    buildGraph(
                        primitives = svgFilter.primitives,
                        onIssue = onIssue,
                        ctx =
                            UnitsContext(
                                bbox = subjectBounds,
                                viewport = viewport,
                                primitiveUnits = svgFilter.primitiveUnits,
                                region = region,
                                currentColor = currentColor,
                            ),
                        scope = scope,
                        linearRgb = svgFilter.colorInterpolationLinear,
                    )?.also {
                        reportEmptyRegion(
                            id = filter.id,
                            region = region,
                            bbox = subjectBounds,
                            onIssue = onIssue,
                        )
                    }
                }
            }

            is FilterValue.Inline -> {
                // CSS filter functions have no region, and their lengths are in user space.
                buildGraph(
                    primitives = filter.primitives,
                    onIssue = onIssue,
                    ctx =
                        UnitsContext(
                            bbox = subjectBounds,
                            viewport = viewport,
                            primitiveUnits = FilterUnits.USER_SPACE_ON_USE,
                            region = null,
                            currentColor = currentColor,
                        ),
                    scope = scope,
                    // CSS filter functions are defined in sRGB (Filter Effects
                    // L1 §2): color-interpolation-filters does not apply.
                    linearRgb = false,
                    allowColorSpaceOverrides = false,
                )
            }
        }
    }

    /**
     * Append the shader step of an element that names an effect (`vk:effect`,
     * ADR-0037) to [graph]: a one-step graph reading
     * [FilterInputSpec.SourceGraphic] when the element has no `filter`, or
     * one more node reading the filter's last node when it does. Returns
     * [graph] unchanged when [effect] is `null`.
     *
     * The step's region is the element's rendered bounds: the graph keeps
     * the filter's region when there is one and stays region-less (like the
     * CSS filter functions) otherwise, so [outsetBounds] leaves the bounds
     * alone — [spreadPadding] of [RenderEffectSpec.Shader] is zero.
     */
    internal fun appendShaderStep(
        graph: FilterGraphSpec?,
        effect: String?,
    ): FilterGraphSpec? {
        if (effect == null) {
            return graph
        }
        val input =
            if (graph == null) {
                FilterInputSpec.SourceGraphic
            } else {
                FilterInputSpec.Node(index = graph.nodes.lastIndex)
            }
        val step =
            FilterNodeSpec(
                op = RenderEffectSpec.Shader(effect = effect),
                inputs = persistentListOf(input),
            )
        return if (graph == null) {
            FilterGraphSpec(nodes = persistentListOf(step))
        } else {
            graph.copy(nodes = (graph.nodes + step).toPersistentList())
        }
    }

    /**
     * The bounds of an element with [bounds] once [graph] has filtered it, for
     * [Container.bounds] and the layer the renderer draws the filter in.
     *
     * For a `<filter>` that is its region. It cuts the source as well, so a
     * primitive reads nothing from outside: the reference pictures show that,
     * while Chrome lets an `feOffset` move the source in. A list of CSS filter functions has
     * no region: [bounds] grow by the **sum** of every node's [spreadPadding], a
     * conservative superset of any input chain (a chained blur-then-offset
     * needs both pads; parallel branches need at most the larger).
     *
     * An op that fills its region gets the default one, 10% of [bounds] more on
     * each side.
     */
    internal fun outsetBounds(
        bounds: Rect,
        graph: FilterGraphSpec,
    ): Rect {
        // The filter region is the layer rect. The outset below is for the CSS
        // filter functions, which have no region.
        graph.region?.let { return it }
        var padX = 0f
        var padY = 0f
        for (node in graph.nodes) {
            val outset =
                when (node.op) {
                    // These fill their region.
                    is RenderEffectSpec.Flood,
                    is RenderEffectSpec.DiffuseLighting,
                    is RenderEffectSpec.SpecularLighting,
                    is RenderEffectSpec.Turbulence,
                    is RenderEffectSpec.ImageRaster,
                    is RenderEffectSpec.ImageFragment,
                    ->
                        Pair(
                            first = DEFAULT_REGION_OUTSET * bounds.width,
                            second = DEFAULT_REGION_OUTSET * bounds.height,
                        )

                    else -> spreadPadding(spec = node.op)
                }
            padX += outset.first
            padY += outset.second
        }
        return Rect(
            x = bounds.x - padX,
            y = bounds.y - padY,
            width = bounds.width + 2f * padX,
            height = bounds.height + 2f * padY,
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
     * - [RenderEffectSpec.Flood]: `(0, 0)`, never used: [outsetBounds] handles the
     *   ops that fill their region.
     * - [RenderEffectSpec.ColorMatrix] / [RenderEffectSpec.ComponentTransfer]:
     *   `0` — per-pixel colour ops; source geometry is unchanged.
     * - [RenderEffectSpec.Offset]: `abs(dx)` × `abs(dy)` symmetric pad. A
     *   symmetric superset is safe regardless of sign, mirroring the DropShadow
     *   offset term.
     * - [RenderEffectSpec.Morphology]: `max(rx, 0)` × `max(ry, 0)`. Dilate
     *   grows content outward; erode shrinks inward and needs no outset, so
     *   negative/zero radii clamp to zero. The actual disable-guard for ≤ 0
     *   radii (SVG §15.20) lives in the skiko/Android `renderWithEffect` call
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
                Pair(first = BLUR_EXTENT_SIGMAS * spec.radius, second = BLUR_EXTENT_SIGMAS * spec.radius)
            }

            is RenderEffectSpec.DropShadow -> {
                Pair(
                    first = abs(x = spec.dx) + BLUR_EXTENT_SIGMAS * spec.radius,
                    second =
                        abs(x = spec.dy) + BLUR_EXTENT_SIGMAS * spec.radius,
                )
            }

            is RenderEffectSpec.Flood -> {
                Pair(first = 0f, second = 0f)
            }

            // Per-pixel colour ops: no geometric outset.
            is RenderEffectSpec.ColorMatrix -> {
                Pair(first = 0f, second = 0f)
            }

            // Per-pixel, per-channel op: no geometric outset.
            is RenderEffectSpec.ComponentTransfer -> {
                Pair(first = 0f, second = 0f)
            }

            // Geometric shift: symmetric abs outset so the displaced content is
            // not clipped regardless of the sign of dx/dy.
            is RenderEffectSpec.Offset -> {
                Pair(first = abs(x = spec.dx), second = abs(x = spec.dy))
            }

            // Outset by the kernel radius so dilate's fattened content is not
            // clipped by the layer rect. Erode shrinks inward; no outset needed,
            // so negative radii are clamped to zero.
            is RenderEffectSpec.Morphology -> {
                Pair(first = maxOf(a = spec.rx, b = 0f), second = maxOf(a = spec.ry, b = 0f))
            }

            // Outset by the kernel cell extent so the convolution's neighbourhood
            // sampling is not clipped by the layer rect. A disabled (in-error)
            // primitive applies no effect, so it needs no outset.
            is RenderEffectSpec.ConvolveMatrix -> {
                convolutionPadding(spec = spec)
            }

            // Compositing ops combine inputs in place; each input's own spread
            // is already summed into the chain aggregate.
            is RenderEffectSpec.Blend -> {
                Pair(first = 0f, second = 0f)
            }

            is RenderEffectSpec.Composite -> {
                Pair(first = 0f, second = 0f)
            }

            RenderEffectSpec.Merge -> {
                Pair(first = 0f, second = 0f)
            }

            // Lighting reads a 3x3 neighbourhood for the surface normal —
            // no meaningful geometric outset.
            is RenderEffectSpec.DiffuseLighting -> {
                Pair(first = 0f, second = 0f)
            }

            is RenderEffectSpec.SpecularLighting -> {
                Pair(first = 0f, second = 0f)
            }

            // Generators fill their region in place.
            is RenderEffectSpec.Turbulence -> {
                Pair(first = 0f, second = 0f)
            }

            is RenderEffectSpec.ImageRaster -> {
                Pair(first = 0f, second = 0f)
            }

            is RenderEffectSpec.ImageFragment -> {
                Pair(first = 0f, second = 0f)
            }

            // The maximum displacement per axis is scale/2 in either direction
            // (channel value 0 or 1 vs the 0.5 zero point, SVG §15.15).
            is RenderEffectSpec.DisplacementMap -> {
                Pair(first = abs(x = spec.scale) / 2f, second = abs(x = spec.scale) / 2f)
            }

            // feTile fills its own subregion; the explicit region (which every
            // tile fixture authors) bounds the graph, so no extra outset.
            RenderEffectSpec.Tile -> {
                Pair(first = 0f, second = 0f)
            }

            // The shader step's region is the element's rendered bounds
            // (ADR-0037 Decision 3): it outsets nothing.
            is RenderEffectSpec.Shader -> {
                Pair(first = 0f, second = 0f)
            }
        }

    private fun convolutionPadding(spec: RenderEffectSpec.ConvolveMatrix): Pair<Float, Float> =
        if (spec.disabled) {
            Pair(first = 0f, second = 0f)
        } else {
            Pair(first = spec.orderX.toFloat(), second = spec.orderY.toFloat())
        }
}
