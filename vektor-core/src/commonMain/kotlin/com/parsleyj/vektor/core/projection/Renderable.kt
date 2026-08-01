package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.core.style.UnicodeBidi
import com.parsleyj.vektor.core.style.WritingMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf

/**
 * The projected drawing tree — the output of `renderTree` and the
 * input to `SvgRenderer.draw`.
 *
 * Every variant carries [nodeId] (so slot dispatch can match against
 * source nodes), [ctm] (the accumulated transform, source-node-local
 * coordinates), and [localBounds] (the node-local AABB). Geometry
 * variants expose exact projected bounds; text supplies the
 * construction-time, glyph-less estimate (core cannot measure glyphs).
 *
 * The surface ships [PathLike], [Container], [ImageLike], [TextLike],
 * and [SlotMarker] (the slot-dispatch placeholder the Compose adapter
 * overlays a user composable onto).
 */
sealed interface Renderable {
    /** Source-node identity, preserved from the document model. */
    val nodeId: NodeId

    /** Node-local affine transform; the renderer applies parent CTMs separately via nested transforms. */
    val ctm: Affine

    /**
     * Node-local axis-aligned bounding box. Exact projected geometry for
     * shapes/images/containers; the generous, glyph-less core estimate
     * for text (core cannot measure glyphs — R5). Covers (supersets) the
     * drawn geometry rather than tightly bounding it, consistent with
     * [PathLike.bounds] and `PathBounds`.
     */
    val localBounds: Rect
}

/**
 * A shallow copy of this renderable with [ctm] replaced by the given
 * value; all other fields — including a [Container]'s
 * [Container.children] reference — are preserved unchanged (children are
 * reused, never rebuilt). The projection's canvas-fit stage uses it to
 * post-multiply the fit onto each root's CTM.
 *
 * One definition site by design (#299): this exhaustive `when` replaces
 * the identical `withCtm(ctm) = copy(ctm = ctm)` override every subtype
 * had to re-implement — a new [Renderable] subtype now breaks HERE at
 * compile time and gets its arm, instead of shipping a forgotten or
 * silently drifted override.
 *
 * **Gotcha:** only this node's own [Renderable.ctm] changes. Descendant
 * nodes inside a [Container] are NOT updated — their `ctm` values remain
 * as-projected.
 */
fun Renderable.withCtm(ctm: Affine): Renderable =
    when (this) {
        is PathLike -> copy(ctm = ctm)
        is Container -> copy(ctm = ctm)
        is ImageLike -> copy(ctm = ctm)
        is TextLike -> copy(ctm = ctm)
        is SlotMarker -> copy(ctm = ctm)
    }

/**
 * A resolved `<mask>` reference attached to a masked [Container]: the
 * LOWERED mask sub-tree plus the metadata the renderer needs to turn it
 * into per-pixel coverage.
 *
 * [content] is the mask's children already projected to [Renderable]s
 * (the renderer draws them into an offscreen layer to obtain coverage).
 * [region] is the mask clipping rectangle in the MASKED element's local
 * coordinate space (content outside it contributes no coverage).
 * [maskType] selects luminance (the default) vs alpha as the channel that
 * becomes coverage.
 *
 * Distinct from [ClipDefinition], which carries a hard 1-bit clip region;
 * a mask is a soft (anti-aliased, partial) coverage map.
 */
data class MaskSpec(
    /** The lowered mask sub-tree — the renderables that paint the coverage map. */
    val content: ImmutableList<Renderable>,
    /** The mask clipping rect in masked-element-local space. */
    val region: Rect,
    /** Whether coverage comes from luminance (default) or alpha. */
    val maskType: MaskType,
)

/**
 * A resolved clip region attached to a [PathLike] or [Container]:
 * the UNION of [children]'s fill regions, optionally INTERSECTED with
 * [intersect] (a `clip-path` on the `<clipPath>` element itself —
 * chaining). The renderer materializes it with path booleans and
 * clips the node's drawing to it.
 */
data class ClipDefinition(
    val children: ImmutableList<ClipChild>,
    val intersect: ClipDefinition? = null,
)

/**
 * One `<clipPath>` child's contribution to a [ClipDefinition]:
 * [path] in the child's local space, [ctm] mapping it into the
 * CLIPPED element's local space (clipPathUnits and the clipPath's own
 * transform are already composed in), the cascaded `clip-rule` as
 * [fillRule], and the child's own chained clip as [intersect].
 */
data class ClipChild(
    val path: PathData,
    val ctm: Affine,
    val fillRule: FillRule,
    val intersect: ClipDefinition? = null,
)

/**
 * The projection-time lowering of one `<filter>` (issue #196): an ordered list
 * of [FilterNodeSpec]s whose inputs are already resolved to [FilterInputSpec]
 * references — the renderer never sees `in`/`result` name strings.
 *
 * **Ordering invariant:** document order is a valid topological order (SVG
 * only lets `in` reference the `result` of an EARLIER primitive), so
 * [FilterInputSpec.Node] indices always point backwards and the LAST node is
 * the filter's output. Renderers lower the list front-to-back, memoizing each
 * node's platform filter, and composite the last node's output.
 *
 * **Colour space:** the graph is evaluated in encoded sRGB — the
 * `color-interpolation-filters` linearRGB default is a documented known
 * limitation (see [RenderEffectSpec]); the flip is staged separately so graph
 * regressions and colour-space regressions stay attributable (ADR-0018).
 */
data class FilterGraphSpec(
    /** The lowered primitives in document order; never empty; last = output. */
    val nodes: ImmutableList<FilterNodeSpec>,
    /**
     * The resolved user-space filter region (the F3 region wave): explicit
     * `x`/`y`/`width`/`height` on `<filter>` resolved against `filterUnits`,
     * or the −10%/+120% default of the subject bbox. The renderer's
     * `saveLayer` rect and the projection's bounds outset both use it; `null`
     * only for graphs built without a subject bbox (defensive callers).
     */
    val region: Rect? = null,
    /**
     * `true` when the graph evaluates in the linearRGB working space (the
     * `color-interpolation-filters` SVG default, issue #196 F5): renderers
     * bracket colour-mixing nodes with sRGB↔linear transfer LUTs. `false`
     * for authored `sRGB` filters and CSS filter functions (which the spec
     * defines in sRGB).
     */
    val linearRgb: Boolean = false,
) {
    /**
     * The op of a SINGLE-node graph, or `null` for a multi-node chain — the
     * common shape (one primitive, default wiring) that renderer fast paths
     * and assertions unwrap without walking [nodes].
     */
    val singleOp: RenderEffectSpec? get() = nodes.singleOrNull()?.op
}

/**
 * One lowered filter primitive inside a [FilterGraphSpec]: the platform-neutral
 * op ([op], the pre-#196 [RenderEffectSpec] payload unchanged) plus its
 * resolved [inputs].
 *
 * [inputs] carries exactly one entry for every current single-input op
 * (generators like [RenderEffectSpec.Flood] also carry their resolved input
 * but ignore it, mirroring the SVG attribute surface). Multi-input primitives
 * (feBlend/feComposite/feDisplacementMap: 2, feMerge: N) extend this list when
 * they land (#207/#208/#209/#211).
 */
data class FilterNodeSpec(
    /** The effect payload — same sealed type the single-effect model used. */
    val op: RenderEffectSpec,
    /** Resolved inputs, in SVG attribute order (`in`, then `in2`/merge nodes). */
    val inputs: ImmutableList<FilterInputSpec>,
    /**
     * The resolved user-space primitive subregion (SVG §15.7.5), or `null`
     * when the primitive authored none — the renderer then leaves the node
     * uncropped (the filter region still bounds the whole graph). Unset
     * components fall back to the filter-region edges at resolution time.
     */
    val subregion: Rect? = null,
)

/**
 * A resolved filter-primitive input (issue #196): where a [FilterNodeSpec]
 * reads its pixels from. Produced by `FilterProjection`'s name resolution
 * (last-definition-wins over `result` names; unset `in` = previous node's
 * output, or [SourceGraphic] for the first primitive; an unknown name — which
 * per Filter Effects §9.4 includes the removed `BackgroundImage` /
 * `BackgroundAlpha` keywords, ADR-0017 — warns and falls back to the same
 * default).
 */
sealed interface FilterInputSpec {
    /** The element's own rendered pixels (`in="SourceGraphic"` / Skia `null` input). */
    data object SourceGraphic : FilterInputSpec

    /**
     * The element's alpha channel as greyscale coverage
     * (`in="SourceAlpha"`): RGB forced to 0, alpha preserved. Renderers lower
     * this as a colour-matrix over [SourceGraphic].
     */
    data object SourceAlpha : FilterInputSpec

    /** The output of an earlier node in the same graph (always `index < ` this node's index). */
    data class Node(
        /** Position of the producing node in [FilterGraphSpec.nodes]; always before the consumer. */
        val index: Int,
    ) : FilterInputSpec
}

/**
 * Platform-neutral, Compose-free spec of a post-effect applied to a
 * [Container]'s rendered output. The render module maps it to a platform
 * `RenderEffect` / Skia `ImageFilter` via an `expect/actual` seam; core
 * stays Compose-free.
 *
 * Issue #70 subset: [Blur], [DropShadow], (issue #197) [ColorMatrix],
 * (issue #198) [ComponentTransfer], (issue #199) [Offset], (issue #202)
 * [Flood], (issue #203) [Morphology], and (issue #204) [ConvolveMatrix].
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * **Known limitations (canonical list):**
 * - Supported primitives: `feGaussianBlur`, the `feDropShadow` shorthand,
 *   `feColorMatrix`, `feComponentTransfer`, `feOffset`, `feFlood` (GENERATOR —
 *   no input, fills the default filter region), `feMorphology`,
 *   `feConvolveMatrix`, and — on the #196 graph — the two/N-input `feBlend`,
 *   `feComposite`, `feMerge`, and `feDisplacementMap` (F2: issues
 *   #207/#208/#209/#211). All other `fe*` primitives are dropped at parse time
 *   (the parser reports each unsupported primitive as an Info issue).
 * - Blur is **single-σ isotropic** — anisotropic `stdDeviation="sx sy"` uses
 *   the first value only.
 * - Blur, `feColorMatrix` channel-mixing types (`saturate`, `hueRotate`,
 *   `luminanceToAlpha`), `feComponentTransfer`, and `feConvolveMatrix` are
 *   computed in **sRGB**, not the SVG-default linearRGB
 *   `color-interpolation-filters`. Colours near soft edges (blur),
 *   channel-mixing boundaries (feColorMatrix/feConvolveMatrix), or transfer
 *   knots (feComponentTransfer) will differ from a spec-compliant or resvg
 *   reference. The `table-on-blue-with-sRGB-interpolation` fixture validates
 *   RGB transfers at score 100; the sRGB offset is a documented known limitation.
 *   [Morphology] is a monotonic min/max op and has NO sRGB/linearRGB gap.
 * - Element `opacity` on a filtered element multiplies the FILTERED RESULT
 *   (SVG rendering model: filter, then clip/mask/group opacity), never the
 *   filter's input — so a `feFuncA` transfer reads the element's intrinsic
 *   alpha, not the group-opacity-multiplied alpha. (The historical
 *   `type=table-on-alpha.svg` skip blamed a premultiplied-LUT gap; the actual
 *   defect was this ordering — fixed and graduated under issue #198.)
 * - `feConvolveMatrix` [ConvolveMatrix.bias] is applied on a **premultiplied**
 *   surface by the Skia backend: the skiko `makeMatrixConvolution` `bias`
 *   parameter operates after convolution on the premultiplied channel values,
 *   whereas the SVG spec defines bias on unpremultiplied values. Fixtures with
 *   a non-zero bias (`bias=0.5`, `bias=-0.5`, `bias=9999`) diverge from resvg;
 *   this is a **permanent documented deviation** (wontfix, issue #204,
 *   ADR-0021) — the bias corner is rare, UB-marked in the resvg suite, and a
 *   spec-exact reimplementation is not worth its cost.
 * - `filter` does NOT apply to `<clipPath>` children (per SVG spec) and is
 *   non-inherited.
 * - SVG's filter-region attributes (`x`, `y`, `width`, `height`,
 *   `filterUnits`, `primitiveUnits`) are ignored. Spread is approximated as
 *   source-content bounds outset by `3σ` plus the absolute offset for
 *   [DropShadow] and [Offset] (both shift geometry); [ColorMatrix] and
 *   [ComponentTransfer] are per-pixel ops and cause no geometric outset;
 *   [Flood] outsets by 10% of each bbox dimension (the SVG default filter region,
 *   computed in `outsetBounds` where the bbox is available); [Morphology]
 *   (`dilate`) outsets by the kernel radius — `erode` shrinks inward and needs
 *   no outset; [ConvolveMatrix] outsets by the kernel cell extent
 *   ([ConvolveMatrix.orderX] × [ConvolveMatrix.orderY]).
 *   [Container.bounds] is pre-outset accordingly so the effect is not clipped.
 *   Results diverge from spec when the authored filter region is non-default.
 * - The `primitiveUnits=objectBoundingBox` scaling is NOT applied to
 *   [Offset], [Morphology], or [ConvolveMatrix] — those values are always
 *   treated as user-coordinate units. `kernelUnitLength` on `feConvolveMatrix`
 *   is also NOT applied.
 * - Android renders via `RenderNode` (API ≥ 31, hardware canvas) or a CPU
 *   stack-blur fallback; the Skiko backends are the resvg-graded reference.
 */
sealed interface RenderEffectSpec {
    /**
     * A symmetric Gaussian blur of σ = [radius] user units.
     *
     * [radius] is the source `stdDeviation` value carried unchanged from
     * [FilterPrimitive.GaussianBlur.stdDeviation]; the render seam passes
     * it directly to the platform blur as sigma.
     */
    data class Blur(
        /** Gaussian σ in user units (= SVG `stdDeviation`). */
        val radius: Float,
    ) : RenderEffectSpec

    /**
     * A drop shadow: a [color]-tinted, [radius]-blurred copy of the
     * source graphic rendered behind it, offset by ([dx], [dy]) in user
     * units.
     *
     * [color] is the flood colour with `flood-opacity` already
     * pre-multiplied in (the projection folds [FilterPrimitive.DropShadow.floodOpacity]
     * into the alpha channel before populating this field — renderers must
     * NOT apply any additional opacity). [radius] is σ in user units; see
     * [Blur.radius].
     */
    data class DropShadow(
        /** Shadow X offset in user units. */
        val dx: Float,
        /** Shadow Y offset in user units. */
        val dy: Float,
        /** Blur σ in user units — see [Blur.radius]. */
        val radius: Float,
        /** Flood colour with `flood-opacity` pre-multiplied into alpha. */
        val color: Color.Resolved,
    ) : RenderEffectSpec

    /**
     * A solid-colour fill of the SVG default filter region (`feFlood`, issue #202):
     * the render seam fills [Container.bounds] with [color] and DOES NOT draw
     * the source graphic.
     *
     * The FIRST GENERATOR effect in this subset. Unlike every other variant
     * (which transforms the rendered source), [Flood] ignores the source entirely
     * and paints a constant-colour rectangle, then returns WITHOUT calling
     * `drawChildren`. The bounds filled are the DEFAULT SVG filter region
     * (bbox −10%/+10%), computed by `outsetBounds` in `FilterProjection` rather
     * than `spreadPadding` — because the outset is proportional to the bbox
     * dimensions, which are only available at projection time (not in the
     * per-spec padding table). The `spreadPadding` Flood arm returns `(0, 0)` and
     * is never reached in practice.
     *
     * [color] is the flood colour with `flood-opacity` already pre-multiplied into
     * alpha — the projection folds [com.parsleyj.vektor.core.model.FilterPrimitive.Flood.floodOpacity]
     * into the alpha channel before populating this field (mirrors [DropShadow.color]),
     * so renderers must NOT apply any additional opacity beyond the element's own
     * group-compositing `opacity`.
     */
    data class Flood(
        /** Flood colour with `flood-opacity` pre-multiplied into alpha. */
        val color: Color.Resolved,
    ) : RenderEffectSpec

    /**
     * A per-pixel colour transform: the fully expanded 5×4 RGBA colour matrix
     * ready for direct renderer application.
     *
     * The projection has already lowered the authored [FilterPrimitive.ColorMatrix]
     * `type` (`matrix` / `saturate` / `hueRotate` / `luminanceToAlpha`) into
     * this single flat matrix; renderers apply [matrix] verbatim and need not
     * re-inspect the SVG `type` or [com.parsleyj.vektor.core.model.ColorMatrixType].
     * This carries on [Container.effect] (a filtered leaf is wrapped in a
     * synthetic single-child [Container]).
     *
     * [matrix] always has exactly 20 elements in row-major order: four output
     * rows (R, G, B, A), each with five coefficients (R-weight, G-weight,
     * B-weight, A-weight, bias). The parser substitutes the identity matrix
     * for malformed or missing `values`, so renderers may assert `size == 20`.
     *
     * **Gotcha:** unlike [Blur] and [DropShadow], a [ColorMatrix] is a
     * per-pixel operation with no geometric spread — it requires no layer-rect
     * outset and the source [Container.bounds] remains unchanged.
     */
    data class ColorMatrix(
        /** The 20 expanded RGBA matrix coefficients, row-major (R/G/B/A rows × R/G/B/A/bias cols). Always size 20. */
        val matrix: ImmutableList<Float>,
    ) : RenderEffectSpec

    /**
     * A per-pixel, per-channel transfer: four fully expanded 256-entry
     * lookup tables (one per R, G, B, A channel) ready for direct renderer
     * application.
     *
     * The projection has already lowered the authored
     * [FilterPrimitive.ComponentTransfer] (its four
     * [com.parsleyj.vektor.core.model.TransferFunction] channels) into these
     * flat LUTs (see `lutFor` in `FilterProjection.kt`); renderers map each
     * input channel byte through its LUT and need not re-inspect the
     * `TransferFunction` sum. This carries on [Container.effect] (a filtered
     * leaf is wrapped in a synthetic single-child [Container]).
     *
     * Each table always has exactly 256 entries, each in `0..255`: table
     * index `i` (the input channel value) maps to the output channel value
     * `table[i]`. An identity channel is the ramp `table[i] == i`.
     *
     * **Gotcha:** like [ColorMatrix], this is a per-pixel operation with no
     * geometric spread — it requires no layer-rect outset and the source
     * [Container.bounds] remains unchanged.
     *
     * **Gotcha (alpha channel / element opacity):** [tableA] reads the
     * element's INTRINSIC alpha — `ColorFilter.makeTableARGB` operates on
     * unpremultiplied channel values as SVG §15.11 requires (pixel-verified:
     * a `[1, 0]` alpha table drives an opaque fill fully transparent). What
     * it must NOT see is the element's group `opacity`, which the render
     * seam applies to the filtered result AFTER the graph runs (SVG
     * rendering model; issue #198 — the historical `type=table-on-alpha.svg`
     * skip was this ordering defect, misdiagnosed as a premultiply gap).
     */
    data class ComponentTransfer(
        /** Red-channel LUT: 256 entries, each `0..255`. Identity is the ramp `table[i] == i`. */
        val tableR: ImmutableList<Int>,
        /** Green-channel LUT: 256 entries, each `0..255`. */
        val tableG: ImmutableList<Int>,
        /** Blue-channel LUT: 256 entries, each `0..255`. */
        val tableB: ImmutableList<Int>,
        /** Alpha-channel LUT: 256 entries, each `0..255`. */
        val tableA: ImmutableList<Int>,
    ) : RenderEffectSpec

    /**
     * A pure translation of the source graphic by ([dx], [dy]) user units
     * (`feOffset`, issue #199).
     *
     * The render seam maps this to the platform translation effect (skiko
     * `ImageFilter.makeOffset`; Android `RenderEffect.createOffsetEffect`).
     *
     * **Gotcha (geometric spread):** unlike [ColorMatrix] and [ComponentTransfer]
     * (per-pixel ops that leave geometry in place), an offset MOVES content
     * outside the original source bounds. The projection outsets [Container.bounds]
     * by a SYMMETRIC `abs(dx)` × `abs(dy)` pad — mirroring how [DropShadow]
     * accounts for its own offset term — so that the shifted content is never
     * clipped by the layer rect, regardless of the sign of [dx]/[dy].
     */
    data class Offset(
        /** X offset in user units. */
        val dx: Float,
        /** Y offset in user units. */
        val dy: Float,
    ) : RenderEffectSpec

    /**
     * A geometric erode/dilate of the source graphic by a kernel of half-extent
     * ([rx], [ry]) user units (`feMorphology`, issue #203): per-channel MIN
     * ([MorphologyOperator.Erode]) or MAX ([MorphologyOperator.Dilate]) over
     * the neighbourhood.
     *
     * Like [Offset] — and unlike the per-pixel [ColorMatrix]/[ComponentTransfer]
     * — `dilate` is a GEOMETRIC spread that grows content beyond the original
     * source bounds; [Container.bounds] is pre-outset by `max(rx, 0)` ×
     * `max(ry, 0)` so the fattened content is not clipped by the layer rect.
     * `erode` shrinks inward and requires no outset. Because the operation is a
     * monotonic min/max, there is no sRGB/linearRGB colour-space gap.
     *
     * [operator] is carried unchanged from [FilterPrimitive.Morphology.operator];
     * the render seam branches on it to call the platform erode vs. dilate API.
     * [rx]/[ry] are passed unchanged from [FilterPrimitive.Morphology]; the render
     * seam's disable-guard rejects ≤ 0 values (per SVG §15.21 "a negative or zero
     * value in either direction disables the effect") and passes through the source
     * unchanged in that case.
     */
    data class Morphology(
        /** Erode vs. dilate (carried from [FilterPrimitive.Morphology.operator]). */
        val operator: MorphologyOperator,
        /** Kernel half-extent on the X axis, in user units. */
        val rx: Float,
        /** Kernel half-extent on the Y axis, in user units. */
        val ry: Float,
    ) : RenderEffectSpec

    /**
     * A spatial convolution of the source graphic (`feConvolveMatrix`, issue #204):
     * each output pixel is `Σ kernel[i] · source[neighbourhood[i]] / divisor + bias`
     * over the [orderX] × [orderY] kernel anchored at ([targetX], [targetY]).
     *
     * Like [Morphology] — and unlike the per-pixel [ColorMatrix]/[ComponentTransfer]
     * — a convolution is a GEOMETRIC spread that samples beyond the original source
     * bounds; [Container.bounds] is pre-outset by [orderX] × [orderY] kernel cells
     * so the sampled neighbourhood is not clipped by the layer rect.
     *
     * All fields are carried unchanged from [FilterPrimitive.ConvolveMatrix],
     * except that the model's `inError` flag maps to [disabled]: the render
     * seam's in-error guard returns immediately (draws nothing) when [disabled]
     * is `true`, rendering the element as transparent (SVG §15.18 in-error
     * semantics). This is DISTINCT from [Blur]/[Morphology]'s disable-as-pass-through:
     * those guard conditions leave the source rendered unchanged; an in-error
     * `feConvolveMatrix` suppresses the element entirely.
     *
     * **Gotcha (convolveAlpha polarity):** the skiko backend maps [preserveAlpha]
     * to `convolveAlpha = !preserveAlpha` in `makeMatrixConvolution`. A value of
     * `true` means the alpha is left unconvolved (the kernel is NOT applied to alpha),
     * which maps to `convolveAlpha=false` in Skia.
     *
     * **Gotcha (bias units):** [bias] is applied on a **premultiplied** surface by
     * the Skia backend. SVG §15.18 defines bias on unpremultiplied values. Fixtures
     * with a non-zero [bias] diverge from a spec-compliant reference — a permanent
     * documented deviation (wontfix, issue #204, ADR-0021); see the known
     * limitations note on the [RenderEffectSpec] sealed interface.
     */
    data class ConvolveMatrix(
        /** Kernel width in cells (= `order` X component). */
        val orderX: Int,
        /** Kernel height in cells (= `order` Y component). */
        val orderY: Int,
        /** The `orderX × orderY` kernel coefficients in row-major order. */
        val kernel: ImmutableList<Float>,
        /** Kernel normalisation divisor (= 1/gain). */
        val divisor: Float,
        /** Additive bias applied post-normalisation (SVG §15.18 `bias`). */
        val bias: Float,
        /** Kernel anchor column, in cells. */
        val targetX: Int,
        /** Kernel anchor row, in cells. */
        val targetY: Int,
        /** Edge handling for samples that fall outside the source image. */
        val edgeMode: ConvolveEdgeMode,
        /**
         * When `true`, the alpha channel is left unconvolved; only RGB channels
         * receive the kernel. Maps to `convolveAlpha=false` in the Skia backend.
         */
        val preserveAlpha: Boolean,
        /**
         * `true` when the primitive is in-error per SVG §15.18 (malformed
         * `kernelMatrix`, explicit `divisor=0`, out-of-range target, etc.).
         * The render seam returns immediately, leaving the element transparent —
         * NOT a pass-through of the source.
         */
        val disabled: Boolean,
    ) : RenderEffectSpec

    /**
     * Blend the node's first input over its second with a CSS blend mode
     * (`feBlend`, issue #207). Inputs ride on [FilterNodeSpec.inputs]
     * (`[in, in2]`); this op carries only the operator. Lowered to Skia
     * `ImageFilter.makeBlend(mode, bg = in2, fg = in)`.
     */
    data class Blend(
        /** The blend operator; the shared `mix-blend-mode` enum (ADR-0009). */
        val mode: BlendMode,
    ) : RenderEffectSpec

    /**
     * Porter-Duff or arithmetic combination of the node's two inputs
     * (`feComposite`, issue #208). Inputs ride on [FilterNodeSpec.inputs]
     * (`[in, in2]`). Porter-Duff operators lower to Skia
     * `makeBlend(SRC_OVER/SRC_IN/SRC_OUT/SRC_ATOP/XOR)`;
     * [CompositeOperator.Arithmetic] lowers to `makeArithmetic(k1..k4)`
     * (identical premultiplied formula, `enforcePMColor = true` for the
     * spec's [0, 1] clamp).
     */
    data class Composite(
        /** The compositing operator. */
        val operator: CompositeOperator,
        /** Arithmetic k1 (ignored for Porter-Duff operators). */
        val k1: Float,
        /** Arithmetic k2. */
        val k2: Float,
        /** Arithmetic k3. */
        val k3: Float,
        /** Arithmetic k4. */
        val k4: Float,
    ) : RenderEffectSpec

    /**
     * Stack the node's N inputs bottom-to-top with `over` (`feMerge`,
     * issue #209). Inputs ride on [FilterNodeSpec.inputs] in document order
     * (first = bottom); the op itself carries nothing. Lowered to Skia
     * `ImageFilter.makeMerge` (array order = draw order = bottom-to-top).
     */
    data object Merge : RenderEffectSpec

    /**
     * Displace the node's first input by offsets read from its second
     * (`feDisplacementMap`, issue #211):
     * `P'(x,y) = P(x + scale·(XC − 0.5), y + scale·(YC − 0.5))`. Inputs ride
     * on [FilterNodeSpec.inputs] (`[in, in2]`). Lowered to Skia
     * `makeDisplacementMap(xChan, yChan, scale, displacement = in2, color = in)`.
     */
    data class DisplacementMap(
        /** Displacement magnitude in user units; 0 = identity. */
        val scale: Float,
        /** Channel of in2 driving the X offset. */
        val xChannelSelector: DisplacementChannel,
        /** Channel of in2 driving the Y offset. */
        val yChannelSelector: DisplacementChannel,
    ) : RenderEffectSpec

    /**
     * Tile the input's subregion across this node's subregion (`feTile`,
     * issue #215). The source and destination rects come from the RESOLVED
     * subregions on [FilterNodeSpec] (the input node's and this node's,
     * each falling back to the filter region); the op itself carries
     * nothing. Lowered to Skia `ImageFilter.makeTile(src, dst, input)`.
     */
    data object Tile : RenderEffectSpec

    /**
     * Phong diffuse lighting over the input's alpha bump map
     * (`feDiffuseLighting`, issue #212). Lowered to the Skia
     * `make{Distant,Point,Spot}LitDiffuse` family by [light] kind.
     */
    data class DiffuseLighting(
        /** Bump-map height scale. */
        val surfaceScale: Float,
        /** Diffuse constant kd. */
        val diffuseConstant: Float,
        /** Resolved `lighting-color`. */
        val lightingColor: Color.Resolved,
        /** The light source (units already resolved by the projection). */
        val light: LightSource,
    ) : RenderEffectSpec

    /**
     * Phong specular lighting over the input's alpha bump map
     * (`feSpecularLighting`, issue #212). Lowered to the Skia
     * `make{Distant,Point,Spot}LitSpecular` family by [light] kind.
     */
    data class SpecularLighting(
        /** Bump-map height scale. */
        val surfaceScale: Float,
        /** Specular constant ks. */
        val specularConstant: Float,
        /** Phong shininess exponent. */
        val specularExponent: Float,
        /** Resolved `lighting-color`. */
        val lightingColor: Color.Resolved,
        /** The light source (units already resolved by the projection). */
        val light: LightSource,
    ) : RenderEffectSpec

    /**
     * Perlin turbulence / fractal-noise generator (`feTurbulence`,
     * issue #213). A GENERATOR — ignores its input; the noise fills the
     * node's resolved subregion (or the filter region). Lowered to Skia
     * `Shader.makeTurbulence`/`makeFractalNoise` wrapped in
     * `ImageFilter.makeShader` (Skia's Perlin shader implements the SVG
     * §15.24 reference algorithm).
     */
    data class Turbulence(
        /** X base frequency (cycles per user unit). */
        val baseFrequencyX: Float,
        /** Y base frequency. */
        val baseFrequencyY: Float,
        /** Octave count. */
        val numOctaves: Int,
        /** Noise seed. */
        val seed: Float,
        /** `stitchTiles="stitch"` tile-seam stitching. */
        val stitchTiles: Boolean,
        /** `fractalNoise` vs `turbulence` noise type. */
        val fractalNoise: Boolean,
    ) : RenderEffectSpec

    /**
     * Raster `feImage` (issue #214): draw the decoded [image] fitted into
     * the node's resolved subregion (or the filter region) via [fit]. A
     * GENERATOR — ignores its input. Lowered to Skia
     * `ImageFilter.makeImage(image, src, dst, sampling)`; the bitmap rides
     * in the [ImageRef.Resolved] key exactly as for [ImageLike].
     */
    data class ImageRaster(
        /** The decoded image reference (asset pass already ran). */
        val image: ImageRef.Resolved,
        /**
         * The resolved destination rect in user space: the AUTHORED subregion
         * components, unset ones defaulting like `<image>` — position 0 and
         * the image's natural size (feImage placement, resvg-aligned).
         */
        val dst: Rect,
        /** The `preserveAspectRatio` fit policy. */
        val fit: PreserveAspectRatio,
    ) : RenderEffectSpec

    /**
     * Fragment `feImage` (issue #214): draw a projected document fragment
     * (`href="#id"`) as the node's output. A GENERATOR — ignores its
     * input. [content] is the referenced element already projected to
     * renderables (recursion-guarded); the renderer rasterizes it into an
     * offscreen at the filter region and feeds it as an image filter.
     */
    data class ImageFragment(
        /** The projected fragment content. */
        val content: ImmutableList<Renderable>,
        /** X translation from an AUTHORED subregion `x` (SVG §15.17), else 0. */
        val dx: Float = 0f,
        /** Y translation from an AUTHORED subregion `y`, else 0. */
        val dy: Float = 0f,
    ) : RenderEffectSpec
}

/**
 * A drawable shape projected from a single source node.
 *
 * [path] holds the geometry in node-local coordinates. [bounds] is the
 * AABB in node-local coordinates: when [stroke] is non-null, [bounds]
 * is already outset by `stroke.width / 2` on every side. Miter joints
 * can spike beyond that outset when the miter ratio exceeds
 * `strokeMiterLimit`; callers that need a tight clip rect must account
 * for this separately.
 *
 * [fill] and [stroke] are post-cascade values — [ResolvedPaint] alpha
 * is already composed and `currentColor` is already resolved. [stroke]
 * is `null` when the element is not stroked (paint is
 * [ResolvedPaint.None] or width ≤ 0). [fillRule] is the winding rule
 * the renderer must apply before drawing the fill.
 *
 * [opacity] is the element's group-compositing alpha. It is `1` for
 * almost every leaf: when at most one of fill/stroke paints, the
 * projection folds element opacity into that paint's alpha exactly
 * (no layer cost). A leaf painting BOTH fill and stroke at
 * `opacity < 1` carries it here — the renderer must then draw fill and
 * stroke into one offscreen layer and composite the layer at [opacity]
 * (`saveLayer`), so the stroke covers the fill edge instead of blending
 * against it. Paint alphas exclude element opacity in that case. A leaf
 * referencing a `filter` also refuses the paint fold (issue #198): the
 * filter must read the element's intrinsic alpha as SourceGraphic, so
 * the projection carries opacity here and the filter wrapper hoists it
 * onto its [Container.opacity] for the render seam to apply POST-filter.
 */
data class PathLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val path: PathData,
    val fill: ResolvedPaint,
    val fillRule: FillRule,
    val stroke: ResolvedStroke?,
    val bounds: Rect,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
    /**
     * Paint suppression from `visibility:hidden`; `false` = the shape is
     * not drawn but still occupies layout space and contributes to
     * bounding-box computation. Default `true` (painted).
     */
    val visible: Boolean = true,
    /**
     * Resolved `paint-order`: the sequence in which the renderer paints this
     * shape's fill, stroke, and markers. Defaults to the canonical
     * `FILL, STROKE, MARKERS` order so pre-existing `PathLike(...)` / `copy`
     * / `withCtm` call sites remain source-compatible.
     *
     * **Known limitation:** the [PaintOrderSlot.MARKERS] arm is inert — markers are
     * not yet implemented, so that slot paints nothing; only
     * the relative order of fill and stroke is observable.
     */
    val paintOrder: ImmutableList<PaintOrderSlot> =
        persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS),
    /**
     * Resolved `mix-blend-mode` for this leaf — the operator the renderer
     * uses to composite the whole shape against the backdrop beneath it.
     * Defaults to [BlendMode.Normal] so pre-existing `PathLike(...)` / `copy`
     * / `withCtm` call sites remain source-compatible.
     *
     * A non-[BlendMode.Normal] leaf needs its OWN offscreen group layer so the
     * shape composites against the backdrop as a single unit (fill and stroke
     * blend together first, then the result blends down) rather than each paint
     * blending independently. The renderer opens that layer via
     * [com.parsleyj.vektor.render.ComposeCanvasRenderer]'s `withCompositingLayer`.
     */
    val blendMode: BlendMode = BlendMode.Normal,
) : Renderable {
    /** The stroke-outset geometry AABB ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/**
 * A group of [Renderable] children produced from an [SvgContainer]
 * source node.
 *
 * [children] preserves source-document order. [bounds] is the union of
 * each child's [bounds] mapped into this container's local space via
 * the child's [ctm].
 *
 * [opacity] is the group's compositing alpha (the source node's own
 * `opacity`, NOT a product of ancestors — opacity does not inherit).
 * When `< 1` the renderer must composite the children through one
 * offscreen layer (`saveLayer`) so overlapping children darken once,
 * not per overlap.
 *
 * Lives as `Renderable.Container` (FQN
 * `com.parsleyj.vektor.core.projection.Renderable.Container`) — distinct from
 * the top-level [SvgContainer] in the source-model hierarchy.
 */
data class Container(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val children: ImmutableList<Renderable>,
    val bounds: Rect,
    val opacity: Float = 1f,
    /**
     * Resolved `clip-path` region in container-local space; `null` =
     * unclipped. Clipping the GROUP's rendered output is how
     * `clip-path` on `<g>`/`<svg>` works — the property does not
     * inherit into children.
     */
    val clip: ClipDefinition? = null,
    /**
     * Resolved `filter` post-effect graph applied to this group's rendered
     * output; `null` = no filter (the common fast path).
     *
     * A `<g>`/`<svg>` with `filter=` carries the graph directly on its own
     * [Container]. A filtered LEAF (rect/circle/path/text/image) is wrapped
     * by projection in a synthetic single-child [Container] that carries
     * the effect — the leaf itself is unmodified.
     *
     * When non-null, [bounds] is already outset by the graph's aggregated
     * spread (per the [RenderEffectSpec] approximation) so parent layers and
     * the canvas-fit pass do not clip the halo.
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. `effect == null` is the renderer's fast path — no offscreen
     * layer is required.
     */
    val effect: FilterGraphSpec? = null,
    /**
     * Resolved `mix-blend-mode` for this group — the operator the renderer
     * uses to composite the group's rendered output against the backdrop
     * beneath it. Defaults to [BlendMode.Normal] so pre-existing `Container(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     *
     * A non-[BlendMode.Normal] group implicitly isolates (its children composite
     * into the group layer first, then the layer blends down). The renderer
     * opens the compositing layer via `withGroupLayer` → `withCompositingLayer`.
     */
    val blendMode: BlendMode = BlendMode.Normal,
    /**
     * Resolved `isolation: isolate` for this group: when `true` the group
     * forces a fresh, isolated compositing group for its descendants — their
     * `mix-blend-mode` blending is confined to a transparent-black backdrop
     * inside the group layer, instead of reaching the outer backdrop.
     * Defaults to `false` (`isolation: auto`) so pre-existing `Container(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     *
     * `auto` groups are already isolated implicitly by `opacity < 1`, a
     * [effect], [clip], or a non-[BlendMode.Normal] [blendMode]; this flag
     * captures the EXPLICIT `isolate` that forces the layer when none of those
     * apply.
     */
    val isolated: Boolean = false,
    /**
     * Resolved `viewport-fill` background paint for this container (issue #227,
     * currently only the root `<svg>`). When non-null, the renderer draws a filled
     * rectangle covering [viewportRect] BEFORE the container's children, painting
     * the SVG viewport background.
     *
     * `null` (the default) means no viewport background is drawn — no overhead
     * for the common case. The paint is already opacity-folded
     * (`viewport-fill-opacity × composed fill alpha`).
     *
     * **Currently** only the root `<svg>` carries a non-null value. Nested `<svg>`
     * and `<symbol>` viewports are not currently supported (tracked #227).
     * The [SvgSvg.Style.viewportFill] KDoc documents this scope boundary.
     *
     * Defaulted so all pre-existing `Container(...)` / `copy` / `withCtm` call
     * sites remain source-compatible.
     */
    val viewportFill: ResolvedPaint? = null,
    /**
     * The viewport rectangle to fill with [viewportFill], in node-local
     * coordinates. Non-null if and only if [viewportFill] is non-null.
     *
     * For the root `<svg>` this is the declared `viewBox` rect (the content
     * canvas in user-space coordinates). When the root has no `viewBox`, this
     * is `null` even if `viewport-fill` is authored (the viewport extent is
     * undefined — fill is silently omitted).
     */
    val viewportRect: Rect? = null,
    /**
     * Resolved `mask` reference applied as a per-pixel coverage layer over
     * this group's rendered output; `null` = unmasked (the common fast
     * path). A `<g>`/`<svg>` with `mask=` carries the spec on its own
     * [Container]; a masked LEAF is wrapped by projection in a synthetic
     * single-child [Container] that carries the [MaskSpec] (mirroring the
     * [effect] wrapping).
     *
     * Defaulted, so [withCtm] and `copy` preserve it without a signature
     * change. `mask == null` is the renderer's fast path — no offscreen
     * coverage layer is required.
     */
    val mask: MaskSpec? = null,
) : Renderable {
    /** The union of mapped child bounds ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/**
 * Raster content projected from an `<image>` source node.
 *
 * [source] is either [ImageRef.Resolved] (draw the bitmap behind the
 * key, fitted into [dst] per [fit], clipped to [dst]) or
 * [ImageRef.Unresolved] (draw NOTHING; the projection already
 * reported the issue — bounds stay reserved per the lenient
 * runtime). [opacity] is the element's composed alpha; the renderer
 * applies it as the image draw's layer alpha.
 */
data class ImageLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val source: ImageRef,
    val dst: Rect,
    val fit: PreserveAspectRatio = PreserveAspectRatio.DEFAULT,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
    /**
     * Paint suppression from `visibility:hidden`; `false` = the image is
     * not drawn but still occupies layout space and contributes to
     * bounding-box computation. Default `true` (painted).
     */
    val visible: Boolean = true,
    /**
     * Resolved `image-rendering` scaling hint for this raster image.
     * Defaults to [ImageRendering.Smooth] so pre-existing `ImageLike(...)`
     * / `copy` / `withCtm` call sites remain source-compatible.
     */
    val imageRendering: ImageRendering = ImageRendering.Smooth,
) : Renderable {
    /** The destination rect the bitmap is fitted into ([dst]). */
    override val localBounds: Rect get() = dst
}

/**
 * One `textLength` group (issue #200): the exact advance the group's runs
 * must occupy and how the delta vs the natural advance is absorbed.
 */
data class TextLengthGroup(
    /** Target advance in user units (resolved `textLength`). */
    val targetLength: Float,
    /** Spacing-only vs spacing-and-glyph-scaling absorption. */
    val adjust: LengthAdjust,
)

/**
 * Text content projected from a `<text>` source node.
 *
 * [localBounds] is the generous, GLYPH-LESS core estimate, computed
 * ONCE by the projector at construction (R5: core cannot measure
 * glyphs — the rendering adapter may re-measure at draw time). [anchor]
 * is the pen origin ([SvgText.x]/[SvgText.y], a BASELINE point); [runs]
 * flatten the tspan tree in document order with per-run pen controls
 * and fully-resolved styles. [textAnchor] anchors the first text chunk;
 * runs that reset the pen absolutely start new chunks anchored by
 * their own style's anchor.
 *
 * @property opacity composed element alpha multiplier (default `1`).
 */
data class TextLike(
    override val nodeId: NodeId,
    override val ctm: Affine,
    /**
     * The `textLength` adjustment groups of this element (issue #200), indexed
     * by [ResolvedTextRun.lengthGroup]. Empty for text without `textLength`.
     */
    val lengthGroups: ImmutableList<TextLengthGroup> = persistentListOf(),
    val anchor: Point,
    val runs: ImmutableList<ResolvedTextRun>,
    val textAnchor: TextAnchor,
    /**
     * Resolved `writing-mode` of the `<text>` element (issue #205):
     * vertical modes stack glyphs down the block axis at draw time.
     */
    val writingMode: WritingMode = WritingMode.HORIZONTAL_TB,
    /**
     * Generous glyph-less estimate, computed once at projection (core
     * cannot measure glyphs — R5; the rendering adapter may re-measure
     * at draw time).
     */
    override val localBounds: Rect,
    val opacity: Float = 1f,
    /** Resolved `clip-path` region in node-local space; `null` = unclipped. */
    val clip: ClipDefinition? = null,
) : Renderable

/**
 * The resolved geometry a `<textPath>` run is laid along: the referenced
 * path's geometry baked into the projected text model so the renderer can
 * place glyphs without document access.
 *
 * The text-flattening stage resolves `<textPath href="#id">` against the
 * document during projection (where the id-map lives), pulls the referenced
 * `<path>`'s [PathData], and captures the transform that maps that path's
 * local coordinates into the `<text>` element's local space as
 * [pathTransform] (the referenced path's own `transform` and any ancestor
 * CTM delta are composed in). [startOffset] is the along-path distance to
 * the first glyph, carried unresolved as a [Length] so a `%` value resolves
 * against the path's total length at layout time.
 *
 * @property path the referenced path's geometry, in the path element's
 *   local coordinate space.
 * @property pathTransform maps [path]-local coordinates into the `<text>`
 *   element's local space (referenced-path transform composed in).
 * @property startOffset along-path distance to the first glyph; `%` resolves
 *   against [path]'s total length.
 */
data class TextPathPlacement(
    val path: PathData,
    val pathTransform: Affine,
    val startOffset: Length,
)

/**
 * One flattened text run: [content] plus the pen controls inherited
 * from its tspan chain — an optional ABSOLUTE reset ([x]/[y], starts
 * a new anchor chunk) and the relative [dx]/[dy] shift applied before
 * the run — and the [style] the renderer draws it with.
 */
data class ResolvedTextRun(
    val content: String,
    val x: Float? = null,
    val y: Float? = null,
    val dx: Float = 0f,
    val dy: Float = 0f,
    /**
     * Cumulative `baseline-shift` for this run in user units, upward-positive.
     * Zero means no shift. This is the SUM of all ancestor tspan shifts resolved
     * against each tspan's own font-size — the renderer places the run at
     * `penY − baselineShift` (SVG Y grows downward; upward-positive subtracts).
     *
     * This is a pen geometry offset, NOT a glyph-style attribute: it shifts
     * where the run is placed on the canvas but does not alter font metrics,
     * horizontal advance, or any field in [ResolvedTextStyle]. The running
     * pen-Y after this run is also unaffected — the shift applies only to
     * the placed run, not to subsequent runs.
     */
    val baselineShift: Float = 0f,
    val style: ResolvedTextStyle,
    /**
     * Resolved `<textPath>` placement for this run; `null` (the default) =
     * the run is laid along the straight `<text>` baseline (the existing
     * behaviour for every non-textPath run). When non-null, the renderer
     * lays the run's glyphs along [TextPathPlacement.path] instead of along
     * the pen baseline.
     *
     * Defaulted so all pre-existing `ResolvedTextRun(...)` / `copy` call sites
     * remain source-compatible (mirrors the defaulted [direction]/[unicodeBidi]
     * fields on [ResolvedTextStyle]).
     */
    val textPath: TextPathPlacement? = null,
    /**
     * Per-character rotation in degrees clockwise (SVG `rotate`, issue #201),
     * applied by the renderer about the run's pen point. `null` (the default)
     * = no rotation. Non-null only on runs emitted by the flattener's
     * per-character mode, where each run is a single character; rotation does
     * not affect the pen advance (SVG 1.1 §10.5).
     */
    val rotate: Float? = null,
    /**
     * Index into [TextLike.lengthGroups] when this run participates in a
     * `textLength` adjustment (issue #200); `null` = natural advance. Only
     * set on runs emitted by the flattener's per-character mode.
     */
    val lengthGroup: Int? = null,
)

/**
 * A run's fully-cascaded text style: no nulls except [fontFamily]
 * (`null` = the platform default face) and [fill] (`null` = the run
 * is not painted — `fill="none"` or an unresolvable paint).
 *
 * @property fontSize resolved font size in user units.
 * @property fontWeight resolved numeric font weight (100–900).
 * @property fontStyle resolved slant.
 * @property textAnchor resolved text-chunk anchoring.
 */
data class ResolvedTextStyle(
    val fontFamily: String?,
    val fontSize: Float,
    val fontWeight: Int,
    val fontStyle: FontStyle,
    val textAnchor: TextAnchor,
    /**
     * Resolved decoration line set for this run.
     *
     * Defaults to [TextDecoration.NONE] (no lines). When one or more lines
     * are active, the renderer paints them using this run's [fill] colour —
     * no separate paint, no stroke, no independent opacity (known limitation).
     * Overline is drawn manually by the renderer; underline and line-through
     * are forwarded to the platform text decoration system.
     */
    val textDecoration: TextDecoration = TextDecoration.NONE,
    /**
     * Resolved `dominant-baseline` for this run (issue #195): which font
     * baseline the pen's `y` anchors. The renderer approximates the named
     * baselines from measured ascent/descent (no full baseline table on
     * Compose — documented approximation). Defaulted for source compatibility.
     */
    val dominantBaseline: DominantBaseline = DominantBaseline.AUTO,
    /**
     * Resolved `alignment-baseline` for this run (issue #195): which of THIS
     * run's baselines aligns to the pen. [AlignmentBaseline.BASELINE] defers
     * to [dominantBaseline]. Defaulted for source compatibility.
     */
    val alignmentBaseline: AlignmentBaseline = AlignmentBaseline.BASELINE,
    /**
     * Resolved inter-character spacing in user units for this run (`letter-spacing`).
     * Defaults to `0f` (the `normal` initial). Negative values tighten gaps.
     *
     * The renderer maps this onto Compose `TextStyle.letterSpacing` as `.sp` at
     * `Density(1f)`, so 1 user unit == 1 sp == 1 layout pixel at the measure density.
     * The spacing is absorbed into the run's total measured advance.
     *
     * **Gotcha:** Compose adds the spacing after EVERY glyph, including the LAST one
     * in the run (trailing-space inclusion). This inflates the measured run width by
     * one `letterSpacing` unit beyond the final glyph's ink, which shifts
     * MIDDLE/END-anchored chunks rightward and causes the core text bounding-box
     * estimate to be wider than actual ink. The `filter-bbox` fixture is skipped
     * for this reason (known limitation).
     */
    val letterSpacing: Float = 0f,
    /**
     * Resolved inter-word spacing in user units for this run (`word-spacing`).
     * Defaults to `0f` (the `normal` initial). Negative values tighten the gaps
     * at space characters.
     *
     * The renderer applies this as a per-space `SpanStyle` letter-spacing bump
     * over each ` ` (U+0020) code point in the run, so only the gaps at spaces
     * widen — unlike `letter-spacing`, which widens every inter-glyph gap.
     *
     * **Gotcha:** the per-space `SpanStyle` covers the space glyph itself, so a
     * TRAILING space in a run carries the bump too (trailing-inclusion), which
     * inflates the measured run width by one `wordSpacing` unit beyond the final
     * visible ink — the same anchor/bbox skew the `letterSpacing` trailing
     * gotcha describes.
     */
    val wordSpacing: Float = 0f,
    /**
     * Resolved base writing [Direction] for this run (`direction`).
     * Defaults to [Direction.LTR] (the `ltr` initial) so pre-existing
     * `ResolvedTextStyle(...)` / `copy` call sites remain source-compatible.
     *
     * Carried from the cascaded/inherited `direction`. Render-affecting: the
     * renderer flips the measure `layoutDirection` to RTL and mirrors the
     * `text-anchor` reference edge when this is [Direction.RTL].
     */
    val direction: Direction = Direction.LTR,
    /**
     * Resolved [UnicodeBidi] participation for this run (`unicode-bidi`).
     * Defaults to [UnicodeBidi.NORMAL] (the `normal` initial) so pre-existing
     * `ResolvedTextStyle(...)` / `copy` call sites remain source-compatible.
     *
     * Carried from the OWN-only cascaded `unicode-bidi`. Currently honors only the
     * `normal`/`embed`/`bidi-override` subset (best-effort given Compose's
     * paragraph-level bidi); see [UnicodeBidi].
     */
    val unicodeBidi: UnicodeBidi = UnicodeBidi.NORMAL,
    val fill: Color.Resolved?,
    /**
     * Per-run paint suppression from `visibility:hidden`; `false` = this
     * run is not drawn. The run's contribution to [TextLike.localBounds]
     * is computed regardless — geometry is retained even when not painted.
     * Default `true` (painted).
     */
    val visible: Boolean = true,
)

/**
 * Placeholder for a source node a Compose `slotResolver` replaces with
 * a user-supplied composable. Projection emits one [SlotMarker] in
 * place of the node's normal [Renderable] and does NOT descend into its
 * subtree — the whole subtree is replaced.
 *
 * No renderer ever draws a [SlotMarker]: the Compose adapter overlays
 * the resolved composable on top of the canvas, and the headless
 * `rasterize` path skips it entirely (slots are a Compose-runtime
 * feature). It carries exactly what the adapter needs to place that
 * overlay:
 *
 * - [ctm] is node-local, like every [Renderable]; the adapter
 *   accumulates ancestor CTMs as it walks the tree, so the absolute
 *   placement is `fit · …ancestors… · ctm`.
 * - [bounds] is the node-local AABB the slot sizes and clips to — exact
 *   geometry for shapes/images/containers, the generous core estimate
 *   for `<text>` (core cannot measure glyphs — R5).
 * - [node] is the POST-EXPANSION source node, carried directly so the
 *   resolver matches against it without an id round-trip (a `<use>`-cloned
 *   slot node has a fresh [NodeId] that no document lookup could resolve).
 * - [underlyingKind] is a coarse shape-vs-text tag for adapters that
 *   branch on it.
 */
data class SlotMarker(
    override val nodeId: NodeId,
    override val ctm: Affine,
    val bounds: Rect,
    val node: SvgNode,
    val underlyingKind: SlotUnderlyingKind,
) : Renderable {
    /** The node-local placement AABB the slot sizes and clips to ([bounds]). */
    override val localBounds: Rect get() = bounds
}

/** Coarse classification of the node a [SlotMarker] stands in for. */
sealed interface SlotUnderlyingKind {
    /**
     * A shape, image, or container — [SlotMarker.bounds] is the exact
     * projected geometry AABB.
     */
    data object Geometry : SlotUnderlyingKind

    /**
     * A `<text>` element — [SlotMarker.bounds] is the generous,
     * glyph-less core estimate (the adapter may re-measure).
     */
    data object Text : SlotUnderlyingKind
}
