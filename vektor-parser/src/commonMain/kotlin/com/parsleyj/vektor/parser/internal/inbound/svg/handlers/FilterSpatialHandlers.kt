package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.MorphologyOperator
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.LIST_SEPARATORS
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFirstNumber
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat

// Spatial filter-primitive handlers (split from ElementHandlers.kt):
// the `fe*` primitives that spread or shift their input in space —
// `feGaussianBlur`, `feOffset`, `feMorphology`.

/**
 * Parse an `<feGaussianBlur>` primitive. Reads `stdDeviation` (first
 * number when two are present; SVG allows "sx sy" — the optional second
 * y-σ is ignored in this subset). Defaults to 0 when absent or
 * unparseable.
 */
internal fun parseFeGaussianBlur(ctx: ParseContext): FilterPrimitive.GaussianBlur {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val stdDeviation = ctx.readAttr("stdDeviation", ::parseSvgFirstNumber) ?: 0f
    return FilterPrimitive.GaussianBlur(
        stdDeviation = stdDeviation,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse an `<feOffset>` primitive. Reads `dx` and `dy`,
 * each defaulting to `0` when absent or unparseable (SVG §15.25 lacuna).
 *
 * **Gotcha:** `parseSvgFloat` rejects percentage values (→ null → 0). Content
 * authored with percentage `dx`/`dy` will silently receive a zero offset — a
 * known limitation shared with `primitiveUnits=objectBoundingBox` scaling.
 */
internal fun parseFeOffset(ctx: ParseContext): FilterPrimitive.Offset {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val dx = ctx.readAttr("dx", ::parseSvgFloat) ?: 0f
    val dy = ctx.readAttr("dy", ::parseSvgFloat) ?: 0f
    return FilterPrimitive.Offset(
        dx = dx,
        dy = dy,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse an `<feMorphology>` primitive.
 *
 * `operator`: `"dilate"` → [MorphologyOperator.Dilate]; any other value
 * (absent, `"erode"`, or unrecognised keyword) → [MorphologyOperator.Erode],
 * the SVG §15.21 lacuna.
 *
 * `radius`: parsed by [parseMorphologyRadius]; defaults to `(0, 0)` when
 * absent or unparseable (SVG §15.21 lacuna). Negative values are preserved
 * raw; the render seam's disable-guard rejects ≤ 0 at draw time per §15.21
 * ("a negative or zero value in either direction disables the effect").
 */
internal fun parseFeMorphology(ctx: ParseContext): FilterPrimitive.Morphology {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val operator =
        when (ctx.pull.attribute("operator")?.trim()) {
            "dilate" -> MorphologyOperator.Dilate
            else -> MorphologyOperator.Erode
        }
    val radius = ctx.readAttr("radius", ::parseMorphologyRadius) ?: Pair(0f, 0f)
    val rx = radius.first
    val ry = radius.second
    return FilterPrimitive.Morphology(
        operator = operator,
        radiusX = rx,
        radiusY = ry,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Tokenise the `radius` attribute of `<feMorphology>` into a `(radiusX, radiusY)` pair.
 *
 * - Empty, or any token unparseable → `null` (the caller's §15.21 lacuna `(0, 0)`).
 * - 1 valid token `r` → `(r, r)` (symmetric kernel).
 * - 2 valid tokens `rx ry` → `(rx, ry)` (anisotropic kernel).
 * - 3+ tokens → `null` (SVG §15.21 "in-error" rule: disables the effect).
 *
 * **Gotcha:** negative values are preserved raw; the caller's render guard
 * (not this parser) enforces the §15.21 disable rule for ≤ 0 radii.
 */
private fun parseMorphologyRadius(raw: String): Pair<Float, Float>? {
    val tokens = raw.trim().split(LIST_SEPARATORS)
    return when (tokens.size) {
        1 -> {
            val r = parseSvgFloat(tokens[0]) ?: return null
            Pair(r, r)
        }

        2 -> {
            val rx = parseSvgFloat(tokens[0]) ?: return null
            val ry = parseSvgFloat(tokens[1]) ?: return null
            Pair(rx, ry)
        }

        else -> {
            null
        }
    }
}
