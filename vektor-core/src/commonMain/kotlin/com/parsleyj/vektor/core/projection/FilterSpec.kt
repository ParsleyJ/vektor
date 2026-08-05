package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.LightSource
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.style.BlendMode
import kotlinx.collections.immutable.ImmutableList

// Filter spec IR (#293, split from Renderable.kt): the lowered filter graph
// (FilterGraphSpec -> FilterNodeSpec -> RenderEffectSpec) a Container's
// `effect` carries, with every `in`/`result` name already resolved.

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
public data class FilterGraphSpec(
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
public data class FilterNodeSpec(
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
public sealed interface FilterInputSpec {
    /** The element's own rendered pixels (`in="SourceGraphic"` / Skia `null` input). */
    public data object SourceGraphic : FilterInputSpec

    /**
     * The element's alpha channel as greyscale coverage
     * (`in="SourceAlpha"`): RGB forced to 0, alpha preserved. Renderers lower
     * this as a colour-matrix over [SourceGraphic].
     */
    public data object SourceAlpha : FilterInputSpec

    /** The output of an earlier node in the same graph (always `index < ` this node's index). */
    public data class Node(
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
public sealed interface RenderEffectSpec {
    /**
     * A symmetric Gaussian blur of σ = [radius] user units.
     *
     * [radius] is the source `stdDeviation` value carried unchanged from
     * [FilterPrimitive.GaussianBlur.stdDeviation]; the render seam passes
     * it directly to the platform blur as sigma.
     */
    public data class Blur(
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
    public data class DropShadow(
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
    public data class Flood(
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
    public data class ColorMatrix(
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
     * flat LUTs (see `lutFor` in `FilterTransferTables.kt`); renderers map each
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
    public data class ComponentTransfer(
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
    public data class Offset(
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
    public data class Morphology(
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
    public data class ConvolveMatrix(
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
    public data class Blend(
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
    public data class Composite(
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
    public data object Merge : RenderEffectSpec

    /**
     * Displace the node's first input by offsets read from its second
     * (`feDisplacementMap`, issue #211):
     * `P'(x,y) = P(x + scale·(XC − 0.5), y + scale·(YC − 0.5))`. Inputs ride
     * on [FilterNodeSpec.inputs] (`[in, in2]`). Lowered to Skia
     * `makeDisplacementMap(xChan, yChan, scale, displacement = in2, color = in)`.
     */
    public data class DisplacementMap(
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
    public data object Tile : RenderEffectSpec

    /**
     * Phong diffuse lighting over the input's alpha bump map
     * (`feDiffuseLighting`, issue #212). Lowered to the Skia
     * `make{Distant,Point,Spot}LitDiffuse` family by [light] kind.
     */
    public data class DiffuseLighting(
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
    public data class SpecularLighting(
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
    public data class Turbulence(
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
    public data class ImageRaster(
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
    public data class ImageFragment(
        /** The projected fragment content. */
        val content: ImmutableList<Renderable>,
        /** X translation from an AUTHORED subregion `x` (SVG §15.17), else 0. */
        val dx: Float = 0f,
        /** Y translation from an AUTHORED subregion `y`, else 0. */
        val dy: Float = 0f,
    ) : RenderEffectSpec
}
