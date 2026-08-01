package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.FilterInputSpec
import com.parsleyj.vektor.core.projection.FilterNodeSpec
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.style.FilterValue
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lowers an `feImage` fragment reference (issue #214) to projected
 * renderables: given the target element id (no `#`), returns the projected
 * content, or `null` when the id is unknown, unrenderable, or would recurse
 * (the implementor carries the visited-set guard). Supplied by
 * `ProjectGeometry`, which owns the projection machinery.
 */
internal fun interface FragmentLowering {
    /** Project the element with [id] to renderables, or `null`. */
    fun lower(id: String): kotlinx.collections.immutable.ImmutableList<com.parsleyj.vektor.core.projection.Renderable>?
}

/**
 * Resolves a [FilterValue] against an [SvgDocument] into a [FilterGraphSpec]
 * consumed by the renderer, or `null` when no filter applies.
 *
 * **Filter lifecycle — the one place the three vocabularies meet (#268):**
 * a filter crosses three layers, each with its own types:
 *
 * 1. **Model** — `model/FilterPrimitives.kt`: [FilterPrimitive] and its
 *    value types, produced by the parser from `fe*` elements. Raw strings
 *    (`in`/`result` names) and unresolved units.
 * 2. **Spec IR** — `projection/Renderable.kt`: [FilterGraphSpec] →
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
 * list directly. Every primitive in the list becomes one [FilterNodeSpec]
 * (issue #196): `in`/`result` names are resolved here to [FilterInputSpec]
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
     */
    fun resolve(
        doc: SvgDocument,
        filter: FilterValue?,
        onIssue: IssueSink,
        subjectBounds: Rect = Rect(0f, 0f, 0f, 0f),
        viewport: Rect? = null,
        fragments: FragmentLowering? = null,
    ): FilterGraphSpec? =
        when (filter) {
            null -> {
                null
            }

            is FilterValue.Ref -> {
                val svgFilter = doc.filterById(filter.id)
                if (svgFilter == null) {
                    onIssue.report(
                        SvgIssue(
                            Severity.Warning,
                            "filter reference url(#${filter.id}) could not be resolved; element renders unfiltered",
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
                        ),
                        fragments,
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
                    ),
                    fragments,
                    // CSS filter functions are defined in sRGB (Filter Effects
                    // L1 §2): color-interpolation-filters does not apply.
                    linearRgb = false,
                )
            }
        }

    /**
     * Everything length resolution inside one filter needs (the F3 region
     * wave): the subject bbox, the viewport for `%` in user space, the
     * `primitiveUnits` mode, and the resolved explicit filter region (or
     * `null` when the filter authored none — the pre-F3 heuristic outset then
     * approximates the default region, keeping all pre-F3 floors intact).
     */
    private class UnitsContext(
        val bbox: Rect,
        val viewport: Rect?,
        val primitiveUnits: FilterUnits,
        val region: Rect?,
    )

    /**
     * Resolve the explicit filter region of [filter] against [bbox] /
     * [viewport], or `null` when none of `x`/`y`/`width`/`height` are
     * authored. Unset components resolve to the −10%/120% spec defaults in
     * the declared `filterUnits` space (SVG §15.7.2).
     */
    private fun resolveFilterRegion(
        filter: SvgFilter,
        bbox: Rect,
        viewport: Rect?,
    ): Rect? {
        if (filter.x == null && filter.y == null && filter.width == null && filter.height == null) return null
        return when (filter.filterUnits) {
            FilterUnits.OBJECT_BOUNDING_BOX -> {
                Rect(
                    x = bbox.x + obbFraction(filter.x, -0.1f) * bbox.width,
                    y = bbox.y + obbFraction(filter.y, -0.1f) * bbox.height,
                    width = obbFraction(filter.width, 1.2f) * bbox.width,
                    height = obbFraction(filter.height, 1.2f) * bbox.height,
                )
            }

            FilterUnits.USER_SPACE_ON_USE -> {
                val vpW = viewport?.width ?: bbox.width
                val vpH = viewport?.height ?: bbox.height
                Rect(
                    x = filter.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: (bbox.x - 0.1f * bbox.width),
                    y = filter.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: (bbox.y - 0.1f * bbox.height),
                    width = filter.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: (1.2f * bbox.width),
                    height = filter.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: (1.2f * bbox.height),
                )
            }
        }
    }

    /**
     * An objectBoundingBox length as a bbox fraction: a `%` divides by 100,
     * any other value IS the fraction (SVG §15.7.2); `null` takes [default].
     */
    private fun obbFraction(
        length: Length?,
        default: Float,
    ): Float =
        when {
            length == null -> default
            length.unit == LengthUnit.PERCENT -> length.value / 100f
            else -> length.value
        }

    /**
     * Resolve a primitive's authored [FilterSubregion] to a user-space rect
     * (SVG §15.7.5): components resolve in `primitiveUnits` space; unset
     * components fall back to the filter region (or the default-region
     * approximation of [UnitsContext.bbox] when no explicit region exists).
     */
    private fun resolveSubregion(
        sub: FilterSubregion?,
        ctx: UnitsContext,
        inheritedDefault: Rect? = null,
    ): Rect? {
        sub ?: return null
        val fallback =
            inheritedDefault
                ?: ctx.region
                ?: Rect(
                    ctx.bbox.x - 0.1f * ctx.bbox.width,
                    ctx.bbox.y - 0.1f * ctx.bbox.height,
                    1.2f * ctx.bbox.width,
                    1.2f * ctx.bbox.height,
                )
        return when (ctx.primitiveUnits) {
            FilterUnits.OBJECT_BOUNDING_BOX -> {
                Rect(
                    x = sub.x?.let { ctx.bbox.x + obbFraction(it, 0f) * ctx.bbox.width } ?: fallback.x,
                    y = sub.y?.let { ctx.bbox.y + obbFraction(it, 0f) * ctx.bbox.height } ?: fallback.y,
                    width = sub.width?.let { obbFraction(it, 1f) * ctx.bbox.width } ?: fallback.width,
                    height = sub.height?.let { obbFraction(it, 1f) * ctx.bbox.height } ?: fallback.height,
                )
            }

            FilterUnits.USER_SPACE_ON_USE -> {
                val vpW = ctx.viewport?.width ?: ctx.bbox.width
                val vpH = ctx.viewport?.height ?: ctx.bbox.height
                Rect(
                    x = sub.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: fallback.x,
                    y = sub.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: fallback.y,
                    width = sub.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: fallback.width,
                    height = sub.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: fallback.height,
                )
            }
        }
    }

    /**
     * Lower [primitives] to the ordered [FilterNodeSpec] list, resolving each
     * primitive's `in` name against the `result` names of earlier primitives
     * (last-definition-wins). Returns `null` for an empty list.
     *
     * Two-input primitives (feBlend/feComposite/feDisplacementMap, issues
     * #207/#208/#211) resolve `in2` with the SAME rules as `in` (Filter
     * Effects §9.6); feMerge (#209) resolves one input per `feMergeNode`,
     * in document order.
     */
    private fun buildGraph(
        primitives: ImmutableList<FilterPrimitive>,
        onIssue: IssueSink,
        ctx: UnitsContext,
        fragments: FragmentLowering?,
        linearRgb: Boolean,
    ): FilterGraphSpec? {
        if (primitives.isEmpty()) return null
        val byResult = mutableMapOf<String, Int>()
        val nodes = mutableListOf<FilterNodeSpec>()
        // Effective subregion per node (SVG §15.7.5): an unset subregion (or
        // unset components) defaults to the UNION of the referenced nodes'
        // effective subregions; a standard input (SourceGraphic/SourceAlpha)
        // anywhere makes that union the whole filter region. `null` = "the
        // whole region, nothing authored upstream" — no crop is applied, which
        // keeps every pre-F3 fixture byte-identical. feTile's own default is
        // the whole region (it FILLS the region by tiling its input's tile).
        val effective = arrayOfNulls<Rect?>(primitives.size)
        for ((index, primitive) in primitives.withIndex()) {
            val inputs =
                when (primitive) {
                    is FilterPrimitive.Blend -> {
                        persistentListOf(
                            resolveInput(primitive.input, index, byResult, onIssue),
                            resolveInput(primitive.input2, index, byResult, onIssue),
                        )
                    }

                    is FilterPrimitive.Composite -> {
                        persistentListOf(
                            resolveInput(primitive.input, index, byResult, onIssue),
                            resolveInput(primitive.input2, index, byResult, onIssue),
                        )
                    }

                    is FilterPrimitive.DisplacementMap -> {
                        persistentListOf(
                            resolveInput(primitive.input, index, byResult, onIssue),
                            resolveInput(primitive.input2, index, byResult, onIssue),
                        )
                    }

                    is FilterPrimitive.Merge -> {
                        primitive.nodeInputs
                            .map { resolveInput(it, index, byResult, onIssue) }
                            .toPersistentList()
                    }

                    else -> {
                        persistentListOf(resolveInput(primitive.input, index, byResult, onIssue))
                    }
                }
            val inheritedDefault =
                when (primitive) {
                    // feTile FILLS the region by tiling; generators (feFlood)
                    // have no referenced input at all — both default to the
                    // whole filter region per §15.7.5 (the implicit chained
                    // input a generator carries is ignored).
                    is FilterPrimitive.Tile,
                    is FilterPrimitive.Flood,
                    is FilterPrimitive.Turbulence,
                    is FilterPrimitive.Image,
                    -> null

                    else -> unionOfInputSubregions(inputs, effective)
                }
            val subregion = resolveSubregion(primitive.subregion, ctx, inheritedDefault) ?: inheritedDefault
            effective[index] = subregion
            nodes +=
                FilterNodeSpec(
                    op = primitiveToSpec(primitive, ctx, onIssue, fragments),
                    inputs = inputs,
                    subregion = subregion,
                )
            primitive.result?.let { byResult[it] = index }
        }
        return FilterGraphSpec(nodes = nodes.toPersistentList(), region = ctx.region, linearRgb = linearRgb)
    }

    /**
     * The §15.7.5 default subregion: the union of the referenced nodes'
     * effective subregions — or `null` ("the whole filter region") when any
     * referenced input is a standard input or an upstream node without an
     * authored subregion.
     */
    private fun unionOfInputSubregions(
        inputs: ImmutableList<FilterInputSpec>,
        effective: Array<Rect?>,
    ): Rect? {
        var union: Rect? = null
        for (input in inputs) {
            val rect =
                when (input) {
                    is FilterInputSpec.Node -> effective[input.index] ?: return null
                    FilterInputSpec.SourceGraphic, FilterInputSpec.SourceAlpha -> return null
                }
            union = union?.union(rect) ?: rect
        }
        return union
    }

    /**
     * Resolve one primitive's `in` [name] to a [FilterInputSpec], given the
     * primitive's [index] and the `result`→node map of earlier primitives
     * ([byResult], last-definition-wins).
     */
    private fun resolveInput(
        name: String?,
        index: Int,
        byResult: Map<String, Int>,
        onIssue: IssueSink,
    ): FilterInputSpec =
        when (name) {
            null -> {
                defaultInput(index)
            }

            "SourceGraphic" -> {
                FilterInputSpec.SourceGraphic
            }

            "SourceAlpha" -> {
                FilterInputSpec.SourceAlpha
            }

            "BackgroundImage", "BackgroundAlpha" -> {
                // ADR-0017: enable-background is wontfix. Filter Effects L1
                // removed these keywords entirely, so per §9.4 the reference is
                // "non-existent" and treated as if `in` were unspecified — the
                // default input chain. This also matches the resvg oracle
                // (filters/enable-background/filter-on-shape.svg pins it).
                onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "in=\"$name\" is unsupported (enable-background is wontfix, ADR-0017); using the default input",
                        null,
                    ),
                )
                defaultInput(index)
            }

            "FillPaint", "StrokePaint" -> {
                onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "in=\"$name\" is unsupported; using the default input",
                        null,
                    ),
                )
                defaultInput(index)
            }

            else -> {
                val node = byResult[name]
                if (node != null) {
                    FilterInputSpec.Node(node)
                } else {
                    onIssue.report(
                        SvgIssue(
                            Severity.Warning,
                            "in=\"$name\" does not match any earlier result; falling back to the default input",
                            null,
                        ),
                    )
                    defaultInput(index)
                }
            }
        }

    /** The Filter Effects §9.4 unset-`in` default: previous node, or SourceGraphic for the first. */
    private fun defaultInput(index: Int): FilterInputSpec =
        if (index == 0) FilterInputSpec.SourceGraphic else FilterInputSpec.Node(index - 1)

    /**
     * Map a [FilterPrimitive] to a [RenderEffectSpec].
     * - [FilterPrimitive.GaussianBlur] → [RenderEffectSpec.Blur]: radius = stdDeviation (σ).
     * - [FilterPrimitive.DropShadow] → [RenderEffectSpec.DropShadow]: color is
     *   flood-color pre-multiplied by flood-opacity.
     * - [FilterPrimitive.Flood] → [RenderEffectSpec.Flood]: color is flood-color
     *   pre-multiplied by flood-opacity (mirrors DropShadow); a generator, so
     *   [spreadPadding] contributes no outset.
     * - [FilterPrimitive.ColorMatrix] → [RenderEffectSpec.ColorMatrix]: the
     *   source `type` is lowered to a single expanded 20-float matrix (see
     *   [colorMatrixFor]).
     * - [FilterPrimitive.ComponentTransfer] → [RenderEffectSpec.ComponentTransfer]:
     *   each channel's [TransferFunction] is lowered to a 256-entry 0..255 LUT
     *   (see [lutFor]).
     * - [FilterPrimitive.Offset] → [RenderEffectSpec.Offset]: dx/dy passed
     *   through unchanged; [spreadPadding] accounts for the geometric outset.
     * - [FilterPrimitive.Morphology] → [RenderEffectSpec.Morphology]: operator
     *   and radii passed through unchanged; [spreadPadding] accounts for the
     *   dilate outset.
     * - [FilterPrimitive.ConvolveMatrix] → [RenderEffectSpec.ConvolveMatrix]: all
     *   kernel fields passed through unchanged; the model's `inError` flag maps to
     *   `disabled`; [spreadPadding] accounts for the kernel-extent outset.
     */
    private fun primitiveToSpec(
        primitive: FilterPrimitive,
        ctx: UnitsContext,
        onIssue: IssueSink,
        fragments: FragmentLowering?,
    ): RenderEffectSpec {
        // primitiveUnits=objectBoundingBox (issue #235): length-valued
        // primitive attributes scale by the subject bbox — X lengths by its
        // width, Y lengths by its height, non-axis lengths (blur σ,
        // displacement scale) by the spec diagonal √((w²+h²)/2) (SVG §7.10).
        val obb = ctx.primitiveUnits == FilterUnits.OBJECT_BOUNDING_BOX
        val fx = if (obb) ctx.bbox.width else 1f
        val fy = if (obb) ctx.bbox.height else 1f
        val fDiag = if (obb) kotlin.math.sqrt((ctx.bbox.width * ctx.bbox.width + ctx.bbox.height * ctx.bbox.height) / 2f) else 1f
        return when (primitive) {
            is FilterPrimitive.GaussianBlur -> {
                RenderEffectSpec.Blur(radius = primitive.stdDeviation * fDiag)
            }

            is FilterPrimitive.DropShadow -> {
                // Pre-multiply flood-color by flood-opacity into the alpha channel.
                val c = primitive.floodColor
                val alpha = c.a * primitive.floodOpacity
                RenderEffectSpec.DropShadow(
                    dx = primitive.dx * fx,
                    dy = primitive.dy * fy,
                    radius = primitive.stdDeviation * fDiag,
                    color = Color.Resolved(c.r, c.g, c.b, alpha),
                )
            }

            is FilterPrimitive.Flood -> {
                // Pre-multiply flood-color by flood-opacity into the alpha channel
                // (mirror DropShadow) so the render seam receives a single
                // pre-multiplied colour.
                val c = primitive.floodColor
                RenderEffectSpec.Flood(
                    color = Color.Resolved(c.r, c.g, c.b, c.a * primitive.floodOpacity),
                )
            }

            is FilterPrimitive.ColorMatrix -> {
                RenderEffectSpec.ColorMatrix(matrix = colorMatrixFor(primitive.type))
            }

            is FilterPrimitive.ComponentTransfer -> {
                RenderEffectSpec.ComponentTransfer(
                    tableR = lutFor(primitive.r),
                    tableG = lutFor(primitive.g),
                    tableB = lutFor(primitive.b),
                    tableA = lutFor(primitive.a),
                )
            }

            is FilterPrimitive.Offset -> {
                RenderEffectSpec.Offset(dx = primitive.dx * fx, dy = primitive.dy * fy)
            }

            is FilterPrimitive.Morphology -> {
                RenderEffectSpec.Morphology(
                    operator = primitive.operator,
                    rx = primitive.radiusX * fx,
                    ry = primitive.radiusY * fy,
                )
            }

            is FilterPrimitive.ConvolveMatrix -> {
                RenderEffectSpec.ConvolveMatrix(
                    orderX = primitive.orderX,
                    orderY = primitive.orderY,
                    kernel = primitive.kernel,
                    divisor = primitive.divisor,
                    bias = primitive.bias,
                    targetX = primitive.targetX,
                    targetY = primitive.targetY,
                    edgeMode = primitive.edgeMode,
                    preserveAlpha = primitive.preserveAlpha,
                    disabled = primitive.inError,
                )
            }

            is FilterPrimitive.Blend -> {
                RenderEffectSpec.Blend(mode = primitive.mode)
            }

            is FilterPrimitive.Composite -> {
                RenderEffectSpec.Composite(
                    operator = primitive.operator,
                    k1 = primitive.k1,
                    k2 = primitive.k2,
                    k3 = primitive.k3,
                    k4 = primitive.k4,
                )
            }

            is FilterPrimitive.Merge -> {
                RenderEffectSpec.Merge
            }

            is FilterPrimitive.DisplacementMap -> {
                RenderEffectSpec.DisplacementMap(
                    scale = primitive.scale * fDiag,
                    xChannelSelector = primitive.xChannelSelector,
                    yChannelSelector = primitive.yChannelSelector,
                )
            }

            is FilterPrimitive.Tile -> {
                RenderEffectSpec.Tile
            }

            is FilterPrimitive.DiffuseLighting -> {
                val light = primitive.light
                if (light == null) {
                    onIssue.report(
                        SvgIssue(Severity.Warning, "feDiffuseLighting has no light-source child; primitive disabled", null),
                    )
                    DISABLED_GENERATOR
                } else if (primitive.diffuseConstant < 0f) {
                    // Negative kd is an error (SVG 15.14): the primitive renders
                    // nothing (Skia rejects it with a native crash).
                    DISABLED_GENERATOR
                } else {
                    RenderEffectSpec.DiffuseLighting(
                        surfaceScale = primitive.surfaceScale,
                        diffuseConstant = primitive.diffuseConstant,
                        lightingColor = primitive.lightingColor,
                        light = scaleLight(light, fx, fy, fDiag),
                    )
                }
            }

            is FilterPrimitive.SpecularLighting -> {
                val light = primitive.light
                if (light == null) {
                    onIssue.report(
                        SvgIssue(Severity.Warning, "feSpecularLighting has no light-source child; primitive disabled", null),
                    )
                    DISABLED_GENERATOR
                } else if (primitive.specularConstant < 0f || primitive.specularExponent < 1f) {
                    // ks < 0 and exponent outside [1, 128] are errors (SVG 15.25):
                    // render nothing. Values ABOVE 128 clamp instead (resvg parity).
                    DISABLED_GENERATOR
                } else {
                    RenderEffectSpec.SpecularLighting(
                        surfaceScale = primitive.surfaceScale,
                        specularConstant = primitive.specularConstant,
                        specularExponent = primitive.specularExponent.coerceAtMost(128f),
                        lightingColor = primitive.lightingColor,
                        light = scaleLight(light, fx, fy, fDiag),
                    )
                }
            }

            is FilterPrimitive.Turbulence -> {
                RenderEffectSpec.Turbulence(
                    baseFrequencyX = primitive.baseFrequencyX,
                    baseFrequencyY = primitive.baseFrequencyY,
                    // Skia rejects negative octave counts with a native crash;
                    // 0 renders the same empty noise as resvg.
                    numOctaves = primitive.numOctaves.coerceAtLeast(0),
                    seed = primitive.seed,
                    stitchTiles = primitive.stitchTiles,
                    fractalNoise = primitive.fractalNoise,
                )
            }

            is FilterPrimitive.Image -> {
                imageToSpec(primitive, ctx, onIssue, fragments)
            }
        }
    }

    /**
     * A primitive that must render NOTHING (missing light source, unresolvable
     * feImage href): a fully transparent flood, which composes as empty output
     * anywhere in the graph — matching resvg's disabled-primitive behaviour.
     */
    private val DISABLED_GENERATOR = RenderEffectSpec.Flood(color = Color.Resolved(0f, 0f, 0f, 0f))

    /**
     * Resolve one `feImage` (issue #214) to its spec: a fragment reference
     * (`#id`) lowers the referenced element through [fragments] (recursion-
     * guarded by the caller — a cycle or unknown id returns `null`); any other
     * href expects the asset pass to have populated [FilterPrimitive.Image.image].
     * Unresolvable either way -> warn + [DISABLED_GENERATOR].
     */
    private fun imageToSpec(
        primitive: FilterPrimitive.Image,
        ctx: UnitsContext,
        onIssue: IssueSink,
        fragments: FragmentLowering?,
    ): RenderEffectSpec {
        val href = primitive.href
        if (href.startsWith("#")) {
            val content = fragments?.lower(href.drop(1))
            return if (content == null || content.isEmpty()) {
                onIssue.report(
                    SvgIssue(Severity.Warning, "feImage href '$href' does not reference a renderable element; primitive disabled", null),
                )
                DISABLED_GENERATOR
            } else {
                RenderEffectSpec.ImageFragment(
                    content = content,
                    dx = subComponent(primitive.subregion?.x, ctx, horizontal = true) ?: 0f,
                    dy = subComponent(primitive.subregion?.y, ctx, horizontal = false) ?: 0f,
                )
            }
        }
        return when (val ref = primitive.image) {
            is ImageRef.Resolved -> {
                // feImage places its raster like <image>: AUTHORED subregion
                // components win; unset ones default to position 0 and the
                // image's NATURAL size (not the filter region - resvg parity).
                RenderEffectSpec.ImageRaster(
                    image = ref,
                    dst =
                        Rect(
                            x = subComponent(primitive.subregion?.x, ctx, horizontal = true) ?: 0f,
                            y = subComponent(primitive.subregion?.y, ctx, horizontal = false) ?: 0f,
                            width = subComponent(primitive.subregion?.width, ctx, horizontal = true) ?: ref.width.toFloat(),
                            height = subComponent(primitive.subregion?.height, ctx, horizontal = false) ?: ref.height.toFloat(),
                        ),
                    fit = primitive.preserveAspectRatio,
                )
            }

            is ImageRef.Unresolved -> {
                onIssue.report(
                    SvgIssue(Severity.Warning, "feImage href '$href' is not a loaded image; primitive disabled", null),
                )
                DISABLED_GENERATOR
            }
        }
    }

    /**
     * Resolve ONE authored subregion component in `primitiveUnits` space
     * (feImage placement, issue #214), or `null` when unauthored — the
     * caller supplies the feImage-specific default.
     */
    private fun subComponent(
        length: Length?,
        ctx: UnitsContext,
        horizontal: Boolean,
    ): Float? {
        length ?: return null
        return when (ctx.primitiveUnits) {
            FilterUnits.OBJECT_BOUNDING_BOX -> {
                val extent = if (horizontal) ctx.bbox.width else ctx.bbox.height
                val origin = if (horizontal) ctx.bbox.x else ctx.bbox.y
                origin + obbFraction(length, 0f) * extent
            }

            FilterUnits.USER_SPACE_ON_USE -> {
                val vp = if (horizontal) ctx.viewport?.width else ctx.viewport?.height
                length.resolve(LengthContext(viewportRefLength = vp ?: 0f, fontSize = 16f))
            }
        }
    }

    /**
     * Scale a light source's user-space positions for
     * `primitiveUnits="objectBoundingBox"` (issue #235 rules): x by the bbox
     * width, y by its height, z by the spec diagonal. [LightSource.Distant]
     * is angles-only and passes through.
     */
    private fun scaleLight(
        light: LightSource,
        fx: Float,
        fy: Float,
        fDiag: Float,
    ): LightSource =
        when (light) {
            is LightSource.Distant -> {
                light
            }

            is LightSource.Point -> {
                if (fx == 1f && fy == 1f && fDiag == 1f) {
                    light
                } else {
                    LightSource.Point(light.x * fx, light.y * fy, light.z * fDiag)
                }
            }

            is LightSource.Spot -> {
                if (fx == 1f && fy == 1f && fDiag == 1f) {
                    light
                } else {
                    light.copy(
                        x = light.x * fx,
                        y = light.y * fy,
                        z = light.z * fDiag,
                        pointsAtX = light.pointsAtX * fx,
                        pointsAtY = light.pointsAtY * fy,
                        pointsAtZ = light.pointsAtZ * fDiag,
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
     * exactly the pre-#196 per-effect outset.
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
    fun outsetBounds(
        bounds: Rect,
        graph: FilterGraphSpec,
    ): Rect {
        // An explicit filter region (the F3 region wave) IS the layer rect —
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
            val (nx, ny) =
                when (node.op) {
                    // Region-filling ops: feFlood plus the F4 generators and
                    // lighting primitives (#212/#213/#214) all fill the SVG
                    // default filter region — bbox outset by 10% per side —
                    // so their outset is bbox-proportional like Flood's.
                    is RenderEffectSpec.Flood,
                    is RenderEffectSpec.DiffuseLighting,
                    is RenderEffectSpec.SpecularLighting,
                    is RenderEffectSpec.Turbulence,
                    is RenderEffectSpec.ImageRaster,
                    is RenderEffectSpec.ImageFragment,
                    -> Pair(0.1f * bounds.width, 0.1f * bounds.height)

                    else -> spreadPadding(node.op)
                }
            padX += nx
            padY += ny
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
     *   call site (issue #204).
     */
    private fun spreadPadding(spec: RenderEffectSpec): Pair<Float, Float> =
        when (spec) {
            is RenderEffectSpec.Blur -> {
                Pair(3f * spec.radius, 3f * spec.radius)
            }

            is RenderEffectSpec.DropShadow -> {
                Pair(abs(spec.dx) + 3f * spec.radius, abs(spec.dy) + 3f * spec.radius)
            }

            // Generator (feFlood, issue #202): fills the SVG default filter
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
            // so negative radii are clamped to zero (issue #203).
            is RenderEffectSpec.Morphology -> {
                Pair(maxOf(spec.rx, 0f), maxOf(spec.ry, 0f))
            }

            // Outset by the kernel cell extent so the convolution's neighbourhood
            // sampling is not clipped by the layer rect. A disabled (in-error)
            // primitive applies no effect, so it needs no outset (issue #204).
            is RenderEffectSpec.ConvolveMatrix -> {
                if (spec.disabled) Pair(0f, 0f) else Pair(spec.orderX.toFloat(), spec.orderY.toFloat())
            }

            // Compositing ops combine inputs in place; each input's own spread
            // is already summed into the chain aggregate (issues #207/#208/#209).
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
            // no meaningful geometric outset (issue #212).
            is RenderEffectSpec.DiffuseLighting -> {
                Pair(0f, 0f)
            }

            is RenderEffectSpec.SpecularLighting -> {
                Pair(0f, 0f)
            }

            // Generators fill their region in place (issues #213/#214).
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
}

// ---- SVG spec §15.10 coefficient tables for feColorMatrix hueRotate ----------
// Values taken verbatim from the SVG 1.1 spec §15.10 matrix formula.
// cell[row][col] = c0[col] + cos(θ)·c1[row][col] + sin(θ)·c2[row][col]

/** Luminance-constant offset, shared by all three RGB rows (from SVG §15.10). */
private val hueRotateC0 = floatArrayOf(0.213f, 0.715f, 0.072f)

/**
 * Cosine-scaled coefficients for the 3×3 RGB hue-rotation block (SVG §15.10).
 * Row R: [0.787, -0.715, -0.072]; Row G: [-0.213, 0.285, -0.072]; Row B: [-0.213, -0.715, 0.928].
 */
private val hueRotateC1 =
    arrayOf(
        floatArrayOf(0.787f, -0.715f, -0.072f),
        floatArrayOf(-0.213f, 0.285f, -0.072f),
        floatArrayOf(-0.213f, -0.715f, 0.928f),
    )

/**
 * Sine-scaled coefficients for the 3×3 RGB hue-rotation block (SVG §15.10).
 * Row R: [-0.213, -0.715, 0.928]; Row G: [0.143, 0.140, -0.283]; Row B: [-0.787, 0.715, 0.072].
 */
private val hueRotateC2 =
    arrayOf(
        floatArrayOf(-0.213f, -0.715f, 0.928f),
        floatArrayOf(0.143f, 0.140f, -0.283f),
        floatArrayOf(-0.787f, 0.715f, 0.072f),
    )

/**
 * Lower a [ColorMatrixType] to the expanded 20-float RGBA matrix carried by
 * [RenderEffectSpec.ColorMatrix], ready for direct renderer application.
 *
 * Output is always 20 elements, row-major (R/G/B/A output rows × R/G/B/A
 * input weights + bias column). Mapping:
 * - [ColorMatrixType.Matrix] — passed through unchanged (parser has already
 *   substituted identity for malformed `values`).
 * - [ColorMatrixType.Saturate] — expanded via the SVG spec §15.10 saturate
 *   formula; coefficients are the same luminance constants as [hueRotateC0].
 * - [ColorMatrixType.HueRotate] — expanded from [hueRotateC0]/[hueRotateC1]/
 *   [hueRotateC2] (values verbatim from SVG spec §15.10).
 * - [ColorMatrixType.LuminanceToAlpha] — the fixed matrix whose A row is
 *   [0.2125, 0.7154, 0.0721, 0, 0] (ITU-R BT.709 luma weights, SVG §15.10);
 *   RGB rows are all-zero.
 */
private fun colorMatrixFor(type: ColorMatrixType): ImmutableList<Float> =
    when (type) {
        is ColorMatrixType.Matrix -> type.values
        is ColorMatrixType.Saturate -> saturateMatrix(type.s)
        is ColorMatrixType.HueRotate -> hueRotateMatrix(type.degrees)
        ColorMatrixType.LuminanceToAlpha -> luminanceToAlphaMatrix
    }

private fun saturateMatrix(s: Float): ImmutableList<Float> =
    persistentListOf(
        // R row
        0.213f + 0.787f * s,
        0.715f - 0.715f * s,
        0.072f - 0.072f * s,
        0f,
        0f,
        // G row
        0.213f - 0.213f * s,
        0.715f + 0.285f * s,
        0.072f - 0.072f * s,
        0f,
        0f,
        // B row
        0.213f - 0.213f * s,
        0.715f - 0.715f * s,
        0.072f + 0.928f * s,
        0f,
        0f,
        // A row
        0f,
        0f,
        0f,
        1f,
        0f,
    )

private fun hueRotateMatrix(degrees: Float): ImmutableList<Float> {
    val theta = degrees * PI.toFloat() / 180f
    val c = cos(theta)
    val s = sin(theta)
    // Build 3×3 RGB block: cell[row][col] = c0[col] + c·c1[row][col] + s·c2[row][col]
    val rgb =
        Array(3) { row ->
            FloatArray(3) { col -> hueRotateC0[col] + c * hueRotateC1[row][col] + s * hueRotateC2[row][col] }
        }
    return persistentListOf(
        // R row: Rr, Rg, Rb, Ra=0, Rbias=0
        rgb[0][0],
        rgb[0][1],
        rgb[0][2],
        0f,
        0f,
        // G row
        rgb[1][0],
        rgb[1][1],
        rgb[1][2],
        0f,
        0f,
        // B row
        rgb[2][0],
        rgb[2][1],
        rgb[2][2],
        0f,
        0f,
        // A row
        0f,
        0f,
        0f,
        1f,
        0f,
    )
}

private val luminanceToAlphaMatrix: ImmutableList<Float> =
    persistentListOf(
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0f,
        0.2125f,
        0.7154f,
        0.0721f,
        0f,
        0f,
    )

/** The 256-entry identity LUT: `table[i] == i` (the channel passes through unchanged). */
private val identityLut: ImmutableList<Int> = (0..255).toList().toPersistentList()

/**
 * Lower a [TransferFunction] to its 256-entry 0..255 lookup table, carried by
 * [RenderEffectSpec.ComponentTransfer]. Table index `i` (the input channel
 * value) maps to output `table[i]`; the identity is the ramp `table[i] == i`.
 *
 * Mapping (SVG §15.11), evaluating each function over the normalised input
 * `C = i / 255` and quantising the result back to `0..255`:
 * - [TransferFunction.Identity] — the identity ramp.
 * - [TransferFunction.Table] — piecewise-linear interpolation across `values`.
 * - [TransferFunction.Discrete] — step function across `values`.
 * - [TransferFunction.Linear] — `slope·C + intercept`.
 * - [TransferFunction.Gamma] — `amplitude·C^exponent + offset`.
 */
private fun lutFor(fn: TransferFunction): ImmutableList<Int> =
    when (fn) {
        TransferFunction.Identity -> identityLut
        is TransferFunction.Linear -> buildLut { c -> fn.slope * c + fn.intercept }
        is TransferFunction.Gamma -> buildLut { c -> fn.amplitude * c.pow(fn.exponent) + fn.offset }
        is TransferFunction.Table -> buildLutTable(fn.values)
        is TransferFunction.Discrete -> buildLutDiscrete(fn.values)
    }

/**
 * Build a 256-entry LUT by applying [compute] to each normalised input `C = i/255`,
 * clamping the result to [0, 1] and quantising to [0, 255].
 */
private fun buildLut(compute: (Float) -> Float): ImmutableList<Int> =
    (0..255)
        .map { i ->
            val c = i / 255f
            (compute(c).coerceIn(0f, 1f) * 255f).roundToInt()
        }.toPersistentList()

/**
 * Build a 256-entry LUT for the SVG §15.11 `type=table` piecewise-linear rule.
 *
 * - n=0 → identity (C).
 * - n=1 → constant `values[0]`.
 * - n≥2 → piecewise-linear over n-1 segments of equal width across [0,1].
 *   For C=1, the output is pinned to `values[n-1]` (last value).
 */
private fun buildLutTable(values: ImmutableList<Float>): ImmutableList<Int> {
    val n = values.size
    if (n == 0) return identityLut
    if (n == 1) {
        val out = (values[0].coerceIn(0f, 1f) * 255f).roundToInt()
        return (0..255).map { out }.toPersistentList()
    }
    return (0..255)
        .map { i ->
            val c = i / 255f
            val kf = c * (n - 1)
            val k = floor(kf).toInt().coerceIn(0, n - 2)
            val t = kf - k
            val cPrime = values[k] + t * (values[k + 1] - values[k])
            (cPrime.coerceIn(0f, 1f) * 255f).roundToInt()
        }.toPersistentList()
}

/**
 * Build a 256-entry LUT for the SVG §15.11 `type=discrete` step rule.
 *
 * - n=0 → identity.
 * - n≥1 → `k = floor(C·n)` clamped to [0, n-1]; output = `values[k]`.
 */
private fun buildLutDiscrete(values: ImmutableList<Float>): ImmutableList<Int> {
    val n = values.size
    if (n == 0) return identityLut
    return (0..255)
        .map { i ->
            val c = i / 255f
            val k = floor(c * n).toInt().coerceIn(0, n - 1)
            (values[k].coerceIn(0f, 1f) * 255f).roundToInt()
        }.toPersistentList()
}
