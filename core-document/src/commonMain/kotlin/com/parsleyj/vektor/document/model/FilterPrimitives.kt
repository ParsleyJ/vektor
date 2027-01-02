package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.paint.Color
import kotlinx.collections.immutable.ImmutableList

/**
 * One supported `<filter>` primitive.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). Only the
 * members the subset supports exist; all other `fe*` elements are
 * dropped at parse time (an Info [SvgIssue]) and never become a
 * [FilterPrimitive].
 */
public sealed interface FilterPrimitive {
    /** `true` for linearRGB, `false` for sRGB, or `null` to use the enclosing filter's space. */
    public val colorInterpolationLinear: Boolean?

    /**
     * The primitive's `in` attribute verbatim: the name of the
     * input this primitive consumes — a well-known keyword (`SourceGraphic`,
     * `SourceAlpha`, `BackgroundImage`, `BackgroundAlpha`, `FillPaint`,
     * `StrokePaint`) or the `result` name of an EARLIER primitive in the same
     * filter. `null` = unset, which per Filter Effects §9.4 defaults to the
     * previous primitive's output (or `SourceGraphic` for the first
     * primitive). Name→node resolution happens at projection time in
     * `FilterProjection`; the model carries the raw string.
     */
    public val input: String?

    /**
     * The primitive's `result` attribute verbatim: the name under
     * which this primitive's output can be referenced by a LATER primitive's
     * `in`/`in2`. `null` = unnamed (only implicitly consumable as "previous
     * output"). Scoping is last-definition-wins, resolved at projection time.
     */
    public val result: String?

    /**
     * The primitive's authored subregion (`x`/`y`/`width`/`height`, SVG
     * §15.7.3), or `null` when none of the four attributes are present.
     * Resolved against `primitiveUnits` at projection time (see the
     * filter region rules); unset components fall back to the filter region.
     */
    public val subregion: FilterSubregion?

    /**
     * `feGaussianBlur`: a symmetric Gaussian blur with standard deviation
     * [stdDeviation] in user units (the SVG σ).
     *
     * **Gotcha:** the optional second (y-axis) σ value in `stdDeviation`
     * is ignored — x and y always use the same value in this subset.
     */
    public data class GaussianBlur(
        /** Gaussian σ in user units — the blur radius as defined by SVG. */
        val stdDeviation: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feDropShadow` shorthand: a blurred, offset, flood-coloured copy
     * rendered behind the source graphic.
     *
     * [dx]/[dy] is the shadow offset in user units. [stdDeviation] is the
     * blur σ (same unit, same single-axis simplification as [GaussianBlur]).
     * [floodColor] is the shadow colour; [floodOpacity] is the
     * `flood-opacity` alpha multiplier (0..1). The projection pre-multiplies
     * [floodOpacity] into the colour before storing it in
     * [RenderEffectSpec.DropShadow.color], so renderers receive a single
     * pre-multiplied [Color.Resolved] and need not apply [floodOpacity]
     * separately.
     *
     * [floodColor] may be [Color.CurrentColor]. In a `<filter>` it stands for the
     * `color` of the primitive, else of the `<filter>`, else of the elements around
     * it; in a `drop-shadow()` function, for that of the element that has the
     * `filter` property. The parser settles the first two; drawing settles the rest.
     *
     * **Gotcha:** `flood-color="inherit"` is not supported and gives opaque black,
     * the initial value.
     */
    public data class DropShadow(
        /** Shadow X offset in user units. */
        val dx: Float,
        /** Shadow Y offset in user units. */
        val dy: Float,
        /** Blur σ in user units — see [GaussianBlur.stdDeviation]. */
        val stdDeviation: Float,
        /** Shadow colour (before opacity multiplication); may be [Color.CurrentColor]. */
        val floodColor: Color,
        /** Shadow alpha multiplier (`flood-opacity`), 0..1. */
        val floodOpacity: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feFlood`: fills the SVG default filter region with a single
     * constant colour and REPLACES the source graphic — no source input is consumed.
     *
     * This is the FIRST GENERATOR primitive in this subset. Unlike every other
     * modeled primitive (which transforms the source — a blur, colour op, offset,
     * morphology, or convolution), `feFlood` produces its output independently;
     * the source graphic is ignored and not drawn.
     *
     * [floodColor] is the fill colour; [floodOpacity] is the
     * `flood-opacity` alpha multiplier (0..1), stored SEPARATELY from [floodColor]
     * as authored. The projection pre-multiplies [floodOpacity] into the colour's
     * alpha before populating [com.parsleyj.vektor.scene.projection.RenderEffectSpec.Flood.color],
     * so renderers receive a single pre-multiplied [Color.Resolved] and need not
     * apply [floodOpacity] again.
     *
     * It fills its [subregion], or the whole filter region without one. That is a plain FILL with no Skia
     * `ImageFilter` involved — the render seam paints the bounds directly and
     * returns, never calling [drawChildren].
     *
     * [floodColor] may be [Color.CurrentColor], with the meaning it has in a
     * [DropShadow]; `flood-color="inherit"` gives opaque black here too.
     */
    public data class Flood(
        /** Flood colour (before opacity multiplication); may be [Color.CurrentColor]. */
        val floodColor: Color,
        /** Flood alpha multiplier (`flood-opacity`), 0..1. */
        val floodOpacity: Float,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; a GENERATOR ignores its input per §15.16. */
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feColorMatrix`: a per-pixel colour transform that adjusts colour
     * channels according to [type].
     *
     * The model stores author intent — the four `type` variants
     * (`matrix`, `saturate`, `hueRotate`, `luminanceToAlpha`) as a
     * [ColorMatrixType] sum — and the projection lowers each to the
     * single expanded 20-float RGBA matrix in [RenderEffectSpec.ColorMatrix].
     * This two-stage design lets CSS filter-functions lower
     * directly to [ColorMatrixType] without re-parsing SVG attributes,
     * and it means renderers never need to inspect `type`.
     *
     * **Gotcha:** an unknown or absent `type` keyword at parse time falls
     * back to `matrix` (the SVG spec lacuna value — §15.10); a malformed or
     * non-20-element `values` attribute further degrades to the identity
     * matrix. Both are silent (no issue emitted).
     */
    public data class ColorMatrix(
        /** The `type`-selected colour transform (see [ColorMatrixType]). */
        val type: ColorMatrixType,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feComponentTransfer`: a per-pixel, per-channel transfer that remaps
     * each of the R, G, B, A channels independently through its own
     * [TransferFunction] (the child `feFuncR`/`feFuncG`/`feFuncB`/`feFuncA`
     * elements).
     *
     * The model stores author intent — one [TransferFunction] per channel —
     * and the projection lowers each function to a 256-entry 0..255 LUT in
     * [RenderEffectSpec.ComponentTransfer] (see `lutFor` in
     * `FilterProjection.kt`); renderers apply the four LUTs verbatim and need
     * not inspect the [TransferFunction] sum.
     *
     * **Gotcha:** a channel whose `feFunc*` child is absent (or whose `type`
     * is missing/unknown) defaults to [TransferFunction.Identity] — the
     * channel passes through unchanged. This differs from [ColorMatrix], whose
     * unknown/absent `type` falls back to the SVG spec §15.10 lacuna value
     * (`matrix`); for `feFunc*` the SVG spec §15.11 lacuna IS `identity`, so
     * the two primitives degrade differently on a missing `type`.
     */
    public data class ComponentTransfer(
        /** Transfer function for the red channel (`feFuncR`). */
        val r: TransferFunction,
        /** Transfer function for the green channel (`feFuncG`). */
        val g: TransferFunction,
        /** Transfer function for the blue channel (`feFuncB`). */
        val b: TransferFunction,
        /** Transfer function for the alpha channel (`feFuncA`). */
        val a: TransferFunction,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feOffset`: translate the source graphic by ([dx], [dy])
     * user units, displacing it within the filter region.
     *
     * Unlike [ColorMatrix] and [ComponentTransfer] (per-pixel colour ops that
     * leave geometry in place), an offset is the first GEOMETRIC primitive in
     * this subset — the source content moves outside its original bounds, so the
     * projection must outset [com.parsleyj.vektor.scene.projection.Renderable.Container.bounds]
     * accordingly. See [com.parsleyj.vektor.scene.projection.RenderEffectSpec.Offset]
     * for the renderer-facing contract and the outset rule.
     *
     * Both [dx] and [dy] default to `0` (SVG §15.21 lacuna) when absent or
     * unparseable.
     *
     * **Gotcha:** [dx] and [dy] are user-coordinate units. Percentage values and
     * `primitiveUnits=objectBoundingBox` scaling are NOT currently applied — the
     * parser treats `%` as unparseable (→ 0) and the `primitiveUnits` attribute
     * is silently ignored. Content authored in fractional OBB units will render
     * with the wrong offset until this gap is closed.
     */
    public data class Offset(
        /** X offset in user units. */
        val dx: Float,
        /** Y offset in user units. */
        val dy: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feMorphology`: applies a per-channel min (`erode`) or max
     * (`dilate`) over a rectangular kernel of half-extent ([radiusX], [radiusY])
     * user units, thinning or fattening the source graphic.
     *
     * Unlike [ColorMatrix] and [ComponentTransfer] (per-pixel colour ops that
     * leave geometry in place), `dilate` is a GEOMETRIC primitive — it grows
     * content beyond its original bounds, so the projection must outset
     * [com.parsleyj.vektor.scene.projection.Renderable.Container.bounds]
     * accordingly; `erode` shrinks inward and needs no outset. See
     * [com.parsleyj.vektor.scene.projection.RenderEffectSpec.Morphology] for the
     * renderer-facing contract and the outset rule. The operation is a monotonic
     * min/max (not colour-mixing), so there is no sRGB/linearRGB colour-space gap.
     *
     * Both [radiusX] and [radiusY] default to `0` (SVG §15.20 lacuna) when
     * absent or unparseable.
     *
     * **Gotcha:** a zero or negative [radiusX] OR [radiusY] disables the effect
     * per SVG §15.20 ("a negative or zero value in either direction disables the
     * effect") — the source passes through unchanged. A radius pair such as
     * `radius="10 0"` (degenerate zero-height kernel) therefore disables the
     * filter entirely, even though the other axis is non-zero.
     *
     * **Gotcha:** [radiusX]/[radiusY] are user-coordinate units; the
     * `primitiveUnits=objectBoundingBox` scaling is NOT currently applied.
     *
     * **Gotcha:** an absent or unknown `operator` keyword falls back to
     * `erode` (SVG §15.20 lacuna).
     */
    public data class Morphology(
        /** Erode vs. dilate (the SVG `operator` keyword). */
        val operator: MorphologyOperator,
        /** Kernel half-extent on the X axis, in user units. */
        val radiusX: Float,
        /** Kernel half-extent on the Y axis, in user units. */
        val radiusY: Float,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feConvolveMatrix`: a spatial convolution that replaces each
     * output pixel with `Σ kernel[i] · source[neighbourhood[i]] / divisor + bias`
     * over the [orderX] × [orderY] kernel, anchored at ([targetX], [targetY]).
     *
     * Like [Morphology] — and unlike [ColorMatrix]/[ComponentTransfer] (per-pixel
     * colour ops that leave geometry in place) — this is a GEOMETRIC primitive:
     * the kernel samples beyond the source bounds, so the projection outsets
     * [com.parsleyj.vektor.scene.projection.Renderable.Container.bounds] by the
     * kernel extent. See [com.parsleyj.vektor.scene.projection.RenderEffectSpec.ConvolveMatrix]
     * for the renderer-facing contract and the outset rule.
     *
     * The kernel mixes values in the working colour space of this primitive.
     *
     * [inError] flags an in-error primitive per SVG §15.13 (e.g. `order ≤ 0`,
     * `kernelMatrix` length ≠ `orderX × orderY`, explicit `divisor=0`, or
     * `targetX`/`targetY` out of range). An in-error primitive suppresses the
     * element entirely — it renders as TRANSPARENT (RGBA 0,0,0,0).
     *
     * **Gotcha:** in-error → transparent BLACK is DISTINCT from
     * [Blur]/[Morphology]'s "disable = pass through the source unchanged".
     * An in-error `feConvolveMatrix` does NOT pass through the source; the
     * whole element vanishes.
     *
     * **Gotcha:** [divisor] defaults to the kernel sum when absent, or 1 when
     * the sum is zero. [targetX]/[targetY] default to `floor(order / 2)` (integer
     * division). Absent/unrecognised `edgeMode` → [ConvolveEdgeMode.Duplicate]
     * (§15.13 lacuna).
     *
     * **Gotcha:** `kernelUnitLength` and `primitiveUnits=objectBoundingBox` scaling
     * are NOT currently applied — a documented gap.
     */
    public data class ConvolveMatrix(
        /** Kernel width in cells (`order` X component). */
        val orderX: Int,
        /** Kernel height in cells (`order` Y component). */
        val orderY: Int,
        /** The `orderX × orderY` kernel coefficients, row-major (`kernelMatrix`). */
        val kernel: ImmutableList<Float>,
        /**
         * The kernel normalisation divisor (`divisor` attribute).
         * Absent → kernel sum (or 1 when sum is zero). Explicit 0 → [inError].
         */
        val divisor: Float,
        /** The additive `bias` applied post-normalisation. */
        val bias: Float,
        /**
         * Kernel anchor X in cells (`targetX`).
         * Absent → `floor(orderX / 2)`. Out of `[0, orderX-1]` → [inError].
         */
        val targetX: Int,
        /**
         * Kernel anchor Y in cells (`targetY`).
         * Absent → `floor(orderY / 2)`. Out of `[0, orderY-1]` → [inError].
         */
        val targetY: Int,
        /** Edge handling for samples outside the source image (`edgeMode`). */
        val edgeMode: ConvolveEdgeMode,
        /**
         * When `true`, the alpha channel is left unconvolved (`preserveAlpha`);
         * only RGB channels receive the kernel.
         */
        val preserveAlpha: Boolean,
        /**
         * `true` when the primitive is in-error per SVG §15.13; the element
         * renders as transparent (RGBA 0,0,0,0). Distinct from the pass-through
         * disable used by [Blur] / [Morphology].
         */
        val inError: Boolean,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feBlend`: blend the [input] image over the [input2]
     * backdrop with a CSS blend [mode] — the legacy SVG 1.1 set
     * (normal/multiply/screen/darken/lighten) plus the full CSS
     * Compositing-and-Blending set (Filter Effects L1 §9.7). The
     * two-input primitive requires the filter graph.
     *
     * **Gotcha:** an absent or unrecognised `mode` keyword falls back to
     * `normal` (§15.9 lacuna). The mode enum is the shared
     * [com.parsleyj.vektor.document.style.BlendMode] (same keyword set as
     * `mix-blend-mode`, ADR-0009).
     */
    public data class Blend(
        /** The blend operator (`mode`); [com.parsleyj.vektor.document.style.BlendMode.Normal] lacuna. */
        val mode: com.parsleyj.vektor.document.style.BlendMode,
        /** The backdrop input (`in2` attribute verbatim; same resolution rules as [input]). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feComposite`: combine [input] with [input2] via a
     * Porter-Duff [operator], or — for [CompositeOperator.Arithmetic] — the
     * per-channel formula `k1·i1·i2 + k2·i1 + k3·i2 + k4` on premultiplied
     * values, clamped to [0, 1] (SVG §15.12). Two-input; requires the filter graph.
     */
    public data class Composite(
        /** The compositing operator; [CompositeOperator.Over] lacuna. */
        val operator: CompositeOperator,
        /** Arithmetic coefficient k1 (ignored for Porter-Duff operators). */
        val k1: Float = 0f,
        /** Arithmetic coefficient k2. */
        val k2: Float = 0f,
        /** Arithmetic coefficient k3. */
        val k3: Float = 0f,
        /** Arithmetic coefficient k4. */
        val k4: Float = 0f,
        /** The second input (`in2` attribute verbatim). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feMerge`: stack N inputs — one per `feMergeNode` child —
     * compositing each `over` the previous in document order (the FIRST node
     * is the bottom layer, SVG §15.19). The canonical N-input graph consumer;
     * requires the filter graph.
     *
     * [nodeInputs] carries each `feMergeNode`'s `in` attribute verbatim, in
     * document order; a `null` entry follows the standard unset-`in`
     * resolution rules of the enclosing merge primitive.
     */
    public data class Merge(
        /** Each `feMergeNode`'s `in` reference, bottom-to-top document order. */
        val nodeInputs: ImmutableList<String?>,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; `feMerge` itself has no `in` attribute effect. */
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feDisplacementMap`: displace each pixel of [input] by an
     * offset read from [input2]'s colour channels —
     * `P'(x,y) = P(x + scale·(XC(x,y) − 0.5), y + scale·(YC(x,y) − 0.5))`
     * where XC/YC are the [xChannelSelector]/[yChannelSelector] channels of
     * the displacement map (SVG §15.15). Two-input; requires the filter graph.
     *
     * **Gotcha:** the channel-selector lacuna is [DisplacementChannel.A]
     * (alpha), and the `scale` lacuna is `0` (identity displacement).
     */
    public data class DisplacementMap(
        /** Displacement magnitude in user units (`scale`); 0 = identity. */
        val scale: Float,
        /** Channel of [input2] driving the X offset; [DisplacementChannel.A] lacuna. */
        val xChannelSelector: DisplacementChannel,
        /** Channel of [input2] driving the Y offset; [DisplacementChannel.A] lacuna. */
        val yChannelSelector: DisplacementChannel,
        /** The displacement-map input (`in2` attribute verbatim). */
        val input2: String? = null,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feTile`: fill this primitive's subregion by tiling the
     * INPUT's primitive subregion (SVG §15.23). The one primitive whose
     * correctness depends entirely on subregion support:
     * the source tile is the input node's resolved subregion, the destination
     * is this node's own resolved subregion (each falling back to the filter
     * region when unset).
     */
    public data class Tile(
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feDiffuseLighting`: light [input]'s alpha channel as a
     * bump map with the Phong diffuse term `kd · N·L · lightColor`
     * (SVG §15.14). Carries exactly one [light] source child; a missing or
     * unrecognised light source disables the primitive (renders nothing —
     * matching resvg).
     *
     * [lightingColor] may be [Color.CurrentColor], with the meaning it has in a
     * [DropShadow]; `lighting-color="inherit"` is not supported and gives white,
     * the initial value.
     */
    public data class DiffuseLighting(
        /** Bump-map height scale (`surfaceScale`, lacuna 1). */
        val surfaceScale: Float,
        /** Diffuse reflection constant kd (`diffuseConstant`, lacuna 1). */
        val diffuseConstant: Float,
        /** `lighting-color` (lacuna white); may be [Color.CurrentColor]. */
        val lightingColor: Color,
        /** The single light-source child; `null` = none parsed (disabled). */
        val light: LightSource?,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feSpecularLighting`: the Phong specular term
     * `ks · (N·H)^specularExponent · lightColor` over [input]'s alpha bump
     * map (SVG §15.22). Same light-source and [lightingColor] rules as
     * [DiffuseLighting].
     */
    public data class SpecularLighting(
        /** Bump-map height scale (`surfaceScale`, lacuna 1). */
        val surfaceScale: Float,
        /** Specular reflection constant ks (`specularConstant`, lacuna 1). */
        val specularConstant: Float,
        /** Phong shininess exponent (`specularExponent`, lacuna 1, clamped 1..128). */
        val specularExponent: Float,
        /** `lighting-color` (lacuna white); may be [Color.CurrentColor]. */
        val lightingColor: Color,
        /** The single light-source child; `null` = none parsed (disabled). */
        val light: LightSource?,
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feTurbulence`: a Perlin turbulence / fractal-noise
     * GENERATOR filling the primitive's subregion (SVG §15.24). Like
     * [Flood], it consumes no input.
     */
    public data class Turbulence(
        /** X base frequency (`baseFrequency` first value, lacuna 0). */
        val baseFrequencyX: Float,
        /** Y base frequency (second value; mirrors X when single-valued). */
        val baseFrequencyY: Float,
        /** Octave count (`numOctaves`, lacuna 1). */
        val numOctaves: Int,
        /** Noise seed (`seed`, lacuna 0). */
        val seed: Float,
        /** `stitchTiles="stitch"` — tile-seam stitching. */
        val stitchTiles: Boolean,
        /** `type="fractalNoise"` vs the `turbulence` lacuna. */
        val fractalNoise: Boolean,
        /** Carried for uniformity; a GENERATOR ignores its input. */
        override val subregion: FilterSubregion? = null,
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive

    /**
     * `feImage`: a GENERATOR that draws an external raster
     * (`href` to a decodable image) or a document fragment (`href="#id"`)
     * into the primitive's subregion (SVG §15.18).
     *
     * [href] is carried verbatim; resolution happens downstream — raster
     * hrefs load through the same [com.parsleyj.vektor.document.ImageRef]
     * pipeline as `<image>` (the [image] slot is populated by the asset
     * pass), fragment hrefs re-enter projection with a recursion guard.
     */
    public data class Image(
        /** The `href`/`xlink:href` attribute verbatim. */
        val href: String,
        /** The `preserveAspectRatio` fit policy for raster hrefs. */
        val preserveAspectRatio: PreserveAspectRatio,
        /** Decoded raster bytes reference; [com.parsleyj.vektor.document.ImageRef.Unresolved] until the asset pass runs. */
        val image: com.parsleyj.vektor.document.ImageRef,
        override val subregion: FilterSubregion? = null,
        /** Carried for uniformity; a GENERATOR ignores its input. */
        override val input: String? = null,
        override val result: String? = null,
        override val colorInterpolationLinear: Boolean? = null,
    ) : FilterPrimitive
}

/**
 * The light source of a lighting primitive: exactly one of
 * `feDistantLight` / `fePointLight` / `feSpotLight` (SVG §15.8).
 */
public sealed interface LightSource {
    /** `feDistantLight`: parallel light from ([azimuth], [elevation]) degrees. */
    public data class Distant(
        /** Direction angle in the XY plane, degrees clockwise from +x. */
        val azimuth: Float,
        /** Direction angle from the XY plane towards +z, degrees. */
        val elevation: Float,
    ) : LightSource

    /** `fePointLight`: an omnidirectional light at ([x], [y], [z]) user units. */
    public data class Point(
        /** Light X position in user units. */
        val x: Float,
        /** Light Y position in user units. */
        val y: Float,
        /** Light Z position in user units (towards the viewer). */
        val z: Float,
    ) : LightSource

    /** `feSpotLight`: a cone light at ([x], [y], [z]) aimed at the pointsAt target. */
    public data class Spot(
        /** Light X position in user units. */
        val x: Float,
        /** Light Y position in user units. */
        val y: Float,
        /** Light Z position in user units. */
        val z: Float,
        /** Cone target X (`pointsAtX`, lacuna 0). */
        val pointsAtX: Float,
        /** Cone target Y (`pointsAtY`, lacuna 0). */
        val pointsAtY: Float,
        /** Cone target Z (`pointsAtZ`, lacuna 0). */
        val pointsAtZ: Float,
        /** Cone falloff exponent (`specularExponent`, lacuna 1). */
        val specularExponent: Float,
        /** Hard cone cutoff angle in degrees; `null` = no cutoff (90° effective). */
        val limitingConeAngle: Float?,
    ) : LightSource
}

/**
 * The `operator` keyword of an `feComposite` primitive (SVG §15.12): the five
 * Porter-Duff operators plus `arithmetic`.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * **Gotcha:** the §15.12 lacuna for an absent or unrecognised `operator` is
 * [Over].
 */
public sealed interface CompositeOperator {
    /** `operator="over"` (the lacuna): source over destination. */
    public data object Over : CompositeOperator

    /** `operator="in"`: source where the destination has coverage. */
    public data object In : CompositeOperator

    /** `operator="out"`: source where the destination has NO coverage. */
    public data object Out : CompositeOperator

    /** `operator="atop"`: source atop the destination's coverage. */
    public data object Atop : CompositeOperator

    /** `operator="xor"`: coverage where exactly one input covers. */
    public data object Xor : CompositeOperator

    /** `operator="arithmetic"`: `k1·i1·i2 + k2·i1 + k3·i2 + k4` per channel. */
    public data object Arithmetic : CompositeOperator
}

/**
 * The `xChannelSelector`/`yChannelSelector` keyword of an `feDisplacementMap`
 * primitive (SVG §15.15): which channel of the displacement map drives an
 * axis offset.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`).
 *
 * **Gotcha:** the §15.15 lacuna is [A] (alpha), not [R].
 */
public sealed interface DisplacementChannel {
    /** The red channel. */
    public data object R : DisplacementChannel

    /** The green channel. */
    public data object G : DisplacementChannel

    /** The blue channel. */
    public data object B : DisplacementChannel

    /** The alpha channel (also the §15.15 lacuna). */
    public data object A : DisplacementChannel
}

/**
 * The `operator` keyword of an `feMorphology` primitive (SVG §15.20): selects
 * whether each pixel's output is the per-channel MIN (`erode`, shrinks/thins)
 * or per-channel MAX (`dilate`, grows/fattens) over the kernel neighbourhood.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`); a new keyword
 * addition breaks every branch site at compile time.
 *
 * **Gotcha:** the SVG §15.20 lacuna for an absent or unrecognised `operator`
 * attribute is `erode` (not `dilate`).
 */
public sealed interface MorphologyOperator {
    /**
     * `operator="erode"` (also the §15.20 lacuna): the per-channel MIN over
     * the kernel — shrinks/thins the source graphic.
     */
    public data object Erode : MorphologyOperator

    /**
     * `operator="dilate"`: the per-channel MAX over the kernel — grows/fattens
     * the source graphic and expands its bounds.
     */
    public data object Dilate : MorphologyOperator
}

/**
 * The `edgeMode` keyword of an `feConvolveMatrix` primitive (SVG §15.13): selects
 * how the convolution handles samples that fall outside the source image boundary.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`); a new keyword
 * addition breaks every branch site at compile time.
 *
 * **Gotcha:** the §15.13 lacuna for an absent or unrecognised `edgeMode` attribute
 * is [Duplicate] (not [None]).
 */
public sealed interface ConvolveEdgeMode {
    /**
     * `edgeMode="duplicate"` (also the §15.13 lacuna): out-of-bounds samples
     * clamp to the nearest source-image edge pixel.
     */
    public data object Duplicate : ConvolveEdgeMode

    /**
     * `edgeMode="wrap"`: out-of-bounds samples tile (wrap) to the opposite edge.
     */
    public data object Wrap : ConvolveEdgeMode

    /**
     * `edgeMode="none"`: out-of-bounds samples are treated as transparent black
     * (RGBA 0,0,0,0).
     */
    public data object None : ConvolveEdgeMode
}

/**
 * The authored per-channel transfer intent of an `feComponentTransfer`
 * primitive, mirroring the SVG `feFunc*` `type` keyword values
 * (§15.11). One [TransferFunction] applies to a single colour channel.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). The
 * projection lowers every variant to a 256-entry 0..255 lookup table
 * carried by [RenderEffectSpec.ComponentTransfer] (see `lutFor` in
 * `FilterProjection.kt`); the model layer stays Compose-free and
 * value-comparable.
 *
 * **Gotcha:** an absent `feFunc*` child or a missing/unknown `type`
 * keyword degrades to [Identity] (the channel passes through unchanged);
 * a malformed `tableValues` likewise degrades to [Identity].
 */
public sealed interface TransferFunction {
    /**
     * `type="identity"` (also the lacuna / absent-child default): the
     * channel passes through unchanged — output equals input.
     */
    public data object Identity : TransferFunction

    /**
     * `type="table"`: piecewise-linear interpolation across the
     * [values] table (SVG §15.11). With n table entries the input
     * `[0,1]` domain is split into `n-1` equal segments and the output is
     * linearly interpolated between adjacent entries; a single-entry table
     * is the constant function.
     *
     * `ImmutableList<Float>` (not `FloatArray`) gives structural
     * `equals`/`hashCode`, keeping the owning [FilterPrimitive.ComponentTransfer]
     * value-comparable.
     */
    public data class Table(
        /** The `tableValues` interpolation knots, in author order (each 0..1). */
        val values: ImmutableList<Float>,
    ) : TransferFunction

    /**
     * `type="discrete"`: a step function across the [values] table (SVG
     * §15.11). With n table entries the input `[0,1]` domain is split into
     * `n` equal bins and the output is the table entry for the bin
     * containing the input (no interpolation).
     */
    public data class Discrete(
        /** The `tableValues` step levels, in author order (each 0..1). */
        val values: ImmutableList<Float>,
    ) : TransferFunction

    /**
     * `type="linear"`: an affine remap `output = slope·input + intercept`
     * (SVG §15.11). Defaults are `slope=1`, `intercept=0` (the identity).
     */
    public data class Linear(
        /** The `slope` coefficient (default 1). */
        val slope: Float,
        /** The `intercept` bias (default 0). */
        val intercept: Float,
    ) : TransferFunction

    /**
     * `type="gamma"`: a gamma remap `output = amplitude·input^exponent + offset`
     * (SVG §15.11). Defaults are `amplitude=1`, `exponent=1`, `offset=0`
     * (the identity).
     */
    public data class Gamma(
        /** The `amplitude` coefficient (default 1). */
        val amplitude: Float,
        /** The `exponent` power (default 1). */
        val exponent: Float,
        /** The `offset` bias (default 0). */
        val offset: Float,
    ) : TransferFunction
}

/**
 * The authored colour-transform intent of an `feColorMatrix` primitive,
 * mirroring the four SVG `type` keyword values.
 *
 * Sealed → callers branch with an exhaustive `when` (no `else`). The
 * projection lowers every variant to the single expanded 20-float RGBA
 * matrix carried by [RenderEffectSpec.ColorMatrix] (see `colorMatrixFor`
 * in `FilterProjection.kt`); the model layer stays Compose-free and
 * re-usable (CSS filter-functions lower to these same variants
 * without touching SVG attribute parsing).
 *
 * The matrix operates on channels in the primitive's working colour space.
 */
public sealed interface ColorMatrixType {
    /**
     * `type="matrix"`: an explicit 5×4 RGBA colour matrix supplied by the
     * author, passed through to [RenderEffectSpec.ColorMatrix.matrix] without
     * further expansion.
     *
     * [values] holds exactly 20 coefficients in row-major order: four rows
     * (R, G, B, A output), each with five elements (R, G, B, A input
     * weight, bias). `ImmutableList<Float>` (not `FloatArray`) gives
     * structural `equals`/`hashCode`, keeping [SvgFilter.primitives]
     * value-comparable.
     *
     * **Gotcha:** [values] MUST have exactly 20 elements; the parser
     * substitutes the identity matrix when the author supplies fewer or
     * more values, or when any token is non-numeric. Renderers receive the
     * already-validated list and may assume size == 20.
     */
    public data class Matrix(
        /** The 20 RGBA matrix coefficients, row-major (R/G/B/A rows × R/G/B/A/bias cols). */
        val values: ImmutableList<Float>,
    ) : ColorMatrixType

    /**
     * `type="saturate"`: a saturation adjustment that scales colour
     * intensity around the achromatic axis.
     *
     * [s] = `0` desaturates to greyscale; [s] = `1` is the identity;
     * values outside 0..1 are permitted by the spec (>1 over-saturates,
     * <0 inverts hue). The projection expands [s] to the 20-float SVG
     * spec §15.10 saturate matrix.
     */
    public data class Saturate(
        /** Saturation factor; `0` = greyscale, `1` = identity. */
        val s: Float,
    ) : ColorMatrixType

    /**
     * `type="hueRotate"`: a hue rotation by [degrees] around the colour
     * wheel, leaving luminance approximately unchanged.
     *
     * The projection expands [degrees] to the 20-float SVG spec §15.10
     * hueRotate matrix using the pre-computed coefficient tables
     * (`hueRotateC0/C1/C2` in `FilterProjection.kt`). Any real-valued
     * [degrees] is valid; 360° returns a matrix numerically close to
     * identity (floating-point rounding may introduce tiny deviations).
     */
    public data class HueRotate(
        /** Hue rotation angle in degrees; any real value accepted. */
        val degrees: Float,
    ) : ColorMatrixType

    /**
     * `type="luminanceToAlpha"`: converts the source to a luminance mask —
     * the output alpha channel is the perceived luminance of the input colour,
     * and the RGB channels are zeroed.
     *
     * The projection maps this to the fixed 20-float matrix whose A row is
     * `[0.2125, 0.7154, 0.0721, 0, 0]` (ITU-R BT.709 luma weights as
     * specified in SVG §15.10). The `values` attribute is ignored by the
     * SVG spec and is not parsed.
     */
    public data object LuminanceToAlpha : ColorMatrixType
}
