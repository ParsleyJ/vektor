package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgNumberList
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPreserveAspectRatio

private const val FLOOD_COLOR_PROPERTY = "flood-color"
private const val FLOOD_OPACITY_PROPERTY = "flood-opacity"
private const val BASE_FREQUENCY_ATTRIBUTE = "baseFrequency"
private const val STITCH_TILES_KEYWORD = "stitch"
private const val FRACTAL_NOISE_KEYWORD = "fractalNoise"

// Source filter-primitive handlers (split from ElementHandlers.kt):
// the `fe*` primitives whose output is synthesized rather than read out of a
// graph input — `feFlood`, `feDropShadow` (which shares the flood
// properties), `feTurbulence`, `feImage`.

/**
 * Parse an `<feDropShadow>` primitive.
 * Defaults: dx=2, dy=2, stdDeviation=2, flood-color=black, flood-opacity=1.
 *
 * A `flood-color` of `currentColor` is the primitive's own `color`, else
 * [filterColor], else left for the cascade (see [readColorOrOwn]);
 * one that says `inherit` or cannot be read is black.
 */
internal fun parseFeDropShadow(
    ctx: ParseContext,
    filterColor: Color?,
): FilterPrimitive.DropShadow {
    val dx = ctx.readAttr("dx", ::parseSvgFloat) ?: 2f
    val dy = ctx.readAttr("dy", ::parseSvgFloat) ?: 2f
    val stdDeviation = ctx.readAttr("stdDeviation", ::parseSvgFloat) ?: 2f
    val declarations = ctx.readDeclarations()
    val floodColor = readColorOrOwn(ctx, FLOOD_COLOR_PROPERTY, declarations, filterColor) ?: OPAQUE_BLACK
    val floodOpacity = ctx.readOpacity(FLOOD_OPACITY_PROPERTY, declarations) ?: 1f
    val io = filterIoAttrs(ctx, declarations)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.DropShadow(
        dx = dx,
        dy = dy,
        stdDeviation = stdDeviation,
        floodColor = floodColor,
        floodOpacity = floodOpacity,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse an `<feFlood>` primitive: reads `flood-color` and
 * `flood-opacity`, producing a [FilterPrimitive.Flood] with the colour
 * and opacity kept SEPARATE (the projection folds them together later).
 *
 * `flood-color`: absent → opaque black (SVG default); `inherit` → opaque black
 * (known limitation); `currentColor` as in [parseFeDropShadow].
 * `flood-opacity`: parsed by [parseSvgOpacity] (accepts decimal or `%`, clamps
 * 0..1); absent → 1 (fully opaque, SVG default).
 *
 * Mirrors [parseFeDropShadow] in structure and defaults.
 */
internal fun parseFeFlood(
    ctx: ParseContext,
    filterColor: Color?,
): FilterPrimitive.Flood {
    val declarations = ctx.readDeclarations()
    val io = filterIoAttrs(ctx, declarations)
    val subregion = filterSubregionAttrs(ctx)
    val floodColor = readColorOrOwn(ctx, FLOOD_COLOR_PROPERTY, declarations, filterColor) ?: OPAQUE_BLACK
    val floodOpacity = ctx.readOpacity(FLOOD_OPACITY_PROPERTY, declarations) ?: 1f
    return FilterPrimitive.Flood(
        floodColor = floodColor,
        floodOpacity = floodOpacity,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse an `<feTurbulence>` primitive: `baseFrequency` (one
 * or two numbers; a single value mirrors to both axes; negative values
 * disable via 0), `numOctaves`, `seed`, `stitchTiles`, `type`.
 */
internal fun parseFeTurbulence(ctx: ParseContext): FilterPrimitive.Turbulence {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val baseFrequency = readNumberList(ctx, BASE_FREQUENCY_ATTRIBUTE, ::parseSvgNumberList)
    val fx = baseFrequency.getOrNull(0) ?: 0f
    val fy = baseFrequency.getOrNull(1) ?: fx
    val numOctaves = ctx.readAttr("numOctaves", ::parseSvgFloat)?.toInt() ?: 1
    val seed = ctx.readAttr("seed", ::parseSvgFloat) ?: 0f
    val stitchTiles = ctx.pull.attribute("stitchTiles")?.trim() == STITCH_TILES_KEYWORD
    val fractalNoise = ctx.pull.attribute("type")?.trim() == FRACTAL_NOISE_KEYWORD
    return FilterPrimitive.Turbulence(
        baseFrequencyX = maxOf(fx, 0f),
        baseFrequencyY = maxOf(fy, 0f),
        numOctaves = numOctaves,
        seed = seed,
        stitchTiles = stitchTiles,
        fractalNoise = fractalNoise,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse an `<feImage>` primitive: `href`/`xlink:href` (kept
 * verbatim — fragment refs resolve at projection, raster refs through the
 * asset pass) and `preserveAspectRatio`. A missing href warns and drops
 * the primitive (nothing to draw).
 */
internal fun parseFeImage(ctx: ParseContext): FilterPrimitive.Image {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val par = ctx.readAttr("preserveAspectRatio", ::parseSvgPreserveAspectRatio) ?: PreserveAspectRatio.DEFAULT
    val href = ctx.readHrefAttr()
    if (href == null) {
        ctx.recordIssue(
            Severity.Warning,
            "feImage with no href; the primitive renders nothing",
            source = ctx.currentLoc(),
        )
    }
    // A missing href KEEPS the primitive (empty href never resolves, so the
    // projection disables it): a filter whose only primitive is an empty
    // feImage must yield EMPTY output, not pass the element through unfiltered.
    return FilterPrimitive.Image(
        href = href.orEmpty(),
        preserveAspectRatio = par,
        image = ImageRef.Unresolved(href.orEmpty()),
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}
