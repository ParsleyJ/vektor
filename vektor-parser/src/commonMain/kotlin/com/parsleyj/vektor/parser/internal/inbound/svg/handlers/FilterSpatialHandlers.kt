package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.MorphologyOperator
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.LIST_SEPARATORS
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat

// Spatial filter-primitive handlers (split from ElementHandlers.kt):
// the `fe*` primitives that spread or shift their input in space —
// `feGaussianBlur`, `feOffset`, `feMorphology`.

/**
 * Parse an `<feGaussianBlur>` primitive. Reads `stdDeviation` (first
 * number when two are present; SVG allows "sx sy" — the optional second
 * y-σ is validated but ignored in this subset). Defaults to 0 when absent or
 * unparseable.
 */
internal fun parseFeGaussianBlur(ctx: ParseContext): FilterPrimitive.GaussianBlur {
    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    val stdDeviation = ctx.readAttr(name = "stdDeviation", parse = ::parseNumberOptionalNumber)?.first ?: 0f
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
 * each defaulting to `0` when absent or unparseable (SVG §15.21 lacuna).
 *
 * **Gotcha:** `parseSvgFloat` rejects percentage values (→ null → 0). Content
 * authored with percentage `dx`/`dy` will silently receive a zero offset — a
 * known limitation shared with `primitiveUnits=objectBoundingBox` scaling.
 */
internal fun parseFeOffset(ctx: ParseContext): FilterPrimitive.Offset {
    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    val dx = ctx.readAttr(name = "dx", parse = ::parseSvgFloat) ?: 0f
    val dy = ctx.readAttr(name = "dy", parse = ::parseSvgFloat) ?: 0f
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
 * the SVG §15.20 lacuna.
 *
 * `radius`: parsed by [parseNumberOptionalNumber]; defaults to `(0, 0)` when
 * absent or unparseable (SVG §15.20 lacuna). Negative values are preserved
 * raw; the render seam's disable-guard rejects ≤ 0 at draw time per §15.20
 * ("a negative or zero value in either direction disables the effect").
 */
internal fun parseFeMorphology(ctx: ParseContext): FilterPrimitive.Morphology {
    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    val operator =
        when (ctx.pull.attribute(name = "operator")?.trim()) {
            "dilate" -> MorphologyOperator.Dilate
            else -> MorphologyOperator.Erode
        }
    val radius = ctx.readAttr(name = "radius", parse = ::parseNumberOptionalNumber) ?: Pair(first = 0f, second = 0f)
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
 * Parse one or two numbers, repeating the first when the second is absent.
 *
 * Empty input, unreadable tokens and lists of three or more numbers return `null`.
 * Negative values are preserved.
 */
private fun parseNumberOptionalNumber(raw: String): Pair<Float, Float>? {
    val tokens = raw.trim().split(regex = LIST_SEPARATORS)
    return when (tokens.size) {
        1 -> {
            val r = parseSvgFloat(raw = tokens[0]) ?: return null
            Pair(first = r, second = r)
        }

        2 -> {
            val rx = parseSvgFloat(raw = tokens[0]) ?: return null
            val ry = parseSvgFloat(raw = tokens[1]) ?: return null
            Pair(first = rx, second = ry)
        }

        else -> {
            null
        }
    }
}
