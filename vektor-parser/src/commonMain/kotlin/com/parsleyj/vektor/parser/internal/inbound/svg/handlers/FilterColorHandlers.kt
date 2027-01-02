package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFirstNumber
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.issueName
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val COLOR_MATRIX_COEFFICIENT_COUNT = 20
private const val TABLE_VALUES_ATTRIBUTE = "tableValues"
private const val COMPONENT_TRANSFER_ELEMENT = "feComponentTransfer"

// Colour-channel filter-primitive handlers (split from
// ElementHandlers.kt): the `fe*` primitives that rewrite pixels channel by
// channel — `feColorMatrix` and `feComponentTransfer` with its `feFunc*`
// transfer-function children.

/** The 5×4 identity RGBA colour matrix, row-major (20 coefficients). */
private val identity20: ImmutableList<Float> =
    persistentListOf(
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
        0f,
        0f,
        0f,
        0f,
        1f,
        0f,
    )

/**
 * Parse an `<feColorMatrix>` primitive. Reads `type` (case-sensitive SVG
 * keyword: `matrix` | `saturate` | `hueRotate` | `luminanceToAlpha`) and
 * `values` (tokens split on `[ ,]+`), producing the matching
 * [ColorMatrixType] variant.
 *
 * Defaults when `type` is absent or unknown: both fall back to the
 * `matrix` lacuna (SVG spec §15.10), then parse `values` as 20 floats; a
 * non-20-length or non-numeric `values` yields the identity matrix. For
 * `saturate` the missing-`values` default is 1f (identity); for
 * `hueRotate` it is 0°. Unreadable `values` warn and take the same defaults.
 * `luminanceToAlpha` ignores `values` entirely.
 *
 * **Gotcha:** an unrecognised `type` keyword (e.g. a future SVG value) is
 * silently treated as `matrix`, NOT as an error and NOT an issue is
 * emitted — the SVG spec §15.10 lacuna value is `matrix`.
 */
internal fun parseFeColorMatrix(ctx: ParseContext): FilterPrimitive.ColorMatrix {
    val typeAttr = ctx.pull.attribute(name = "type")?.trim()
    val colorMatrixType =
        when (typeAttr) {
            null, "matrix" -> parseColorMatrixTypeMatrix(ctx = ctx)

            "saturate" ->
                ColorMatrixType.Saturate(
                    s =
                        ctx.readAttr(name = "values", parse = ::parseSvgFirstNumber) ?: 1f,
                )

            "hueRotate" ->
                ColorMatrixType.HueRotate(
                    degrees =
                        ctx.readAttr(name = "values", parse = ::parseSvgFirstNumber) ?: 0f,
                )

            "luminanceToAlpha" -> ColorMatrixType.LuminanceToAlpha

            // Unknown type attr: SVG spec §15.10 says the lacuna value is "matrix",
            // so fall back to parsing values as a 20-float matrix (identity if absent/malformed).
            else -> parseColorMatrixTypeMatrix(ctx = ctx)
        }
    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    return FilterPrimitive.ColorMatrix(
        type = colorMatrixType,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

private fun parseColorMatrixTypeMatrix(ctx: ParseContext): ColorMatrixType.Matrix =
    ColorMatrixType.Matrix(values = ctx.readAttr(name = "values", parse = ::parseColorMatrixValues) ?: identity20)

private fun parseColorMatrixValues(raw: String): ImmutableList<Float>? {
    val floats = tokenizeValues(raw = raw).map(transform = ::parseSvgFloat)
    if (floats.size != COLOR_MATRIX_COEFFICIENT_COUNT || null in floats) {
        return null
    }
    return floats.filterNotNull().toPersistentList()
}

/**
 * Parse an `<feComponentTransfer>` primitive. Consumes its own
 * children to the matching END tag (like [parseGradientStops], NOT the generic
 * container-children dispatch), reading each `feFuncR`/`feFuncG`/`feFuncB`/
 * `feFuncA` child into a per-channel [TransferFunction] via
 * [parseTransferFunction]. When a channel is specified more than once, the last
 * assignment wins.
 *
 * Defaults when a `feFunc*` child is absent, or its `type` is missing/unknown:
 * [TransferFunction.Identity] (channel passes through unchanged). Per-type
 * defaults from [parseTransferFunction]:
 * - `linear`: `slope=1`, `intercept=0`.
 * - `gamma`: `amplitude=1`, `exponent=1`, `offset=0`.
 * - `table` / `discrete`: a non-numeric or empty `tableValues` attribute
 *   produces an empty list, which [lutFor] resolves to identity.
 * - An unreadable number warns and takes the default above.
 * - Unknown `type` keyword → [TransferFunction.Identity] (SVG §15.11 lacuna).
 */
internal fun parseFeComponentTransfer(ctx: ParseContext): FilterPrimitive.ComponentTransfer {
    // Read the element's own attributes BEFORE consuming children — the pull
    // parser moves past the start tag as soon as next() is called.
    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    if (ctx.pull.selfClose) {
        return FilterPrimitive.ComponentTransfer(
            r = TransferFunction.Identity,
            g = TransferFunction.Identity,
            b = TransferFunction.Identity,
            a = TransferFunction.Identity,
            subregion = subregion,
            input = io.input,
            result = io.result,
            colorInterpolationLinear = io.colorInterpolationLinear,
        )
    }
    var r: TransferFunction = TransferFunction.Identity
    var g: TransferFunction = TransferFunction.Identity
    var b: TransferFunction = TransferFunction.Identity
    var a: TransferFunction = TransferFunction.Identity
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                when (childName) {
                    "feFuncR" -> {
                        r = parseTransferFunction(ctx = ctx)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(startName = childName)
                        }
                    }

                    "feFuncG" -> {
                        g = parseTransferFunction(ctx = ctx)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(startName = childName)
                        }
                    }

                    "feFuncB" -> {
                        b = parseTransferFunction(ctx = ctx)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(startName = childName)
                        }
                    }

                    "feFuncA" -> {
                        a = parseTransferFunction(ctx = ctx)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(startName = childName)
                        }
                    }

                    else -> {
                        ctx.recordUnsupportedChild(parentName = COMPONENT_TRANSFER_ELEMENT)
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(startName = childName)
                        }
                    }
                }
            }

            XmlEvent.END -> {
                return FilterPrimitive.ComponentTransfer(
                    r = r,
                    g = g,
                    b = b,
                    a = a,
                    subregion = subregion,
                    input = io.input,
                    result = io.result,
                    colorInterpolationLinear = io.colorInterpolationLinear,
                )
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    return FilterPrimitive.ComponentTransfer(
        r = r,
        g = g,
        b = b,
        a = a,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/**
 * Parse a `feFunc*` element's `type` attribute and associated parameters into
 * a [TransferFunction]. Returns [TransferFunction.Identity] for absent, null,
 * or unrecognised `type` keywords (SVG §15.11 lacuna).
 */
private fun parseTransferFunction(ctx: ParseContext): TransferFunction {
    val type = ctx.pull.attribute(name = "type")?.trim()
    return when (type) {
        "identity" -> {
            TransferFunction.Identity
        }

        "table" -> {
            TransferFunction.Table(values = parseFeFuncTableValues(ctx = ctx))
        }

        "discrete" -> {
            TransferFunction.Discrete(values = parseFeFuncTableValues(ctx = ctx))
        }

        "linear" -> {
            TransferFunction.Linear(
                slope = ctx.readAttr(name = "slope", parse = ::parseSvgFloat) ?: 1f,
                intercept = ctx.readAttr(name = "intercept", parse = ::parseSvgFloat) ?: 0f,
            )
        }

        "gamma" -> {
            TransferFunction.Gamma(
                amplitude = ctx.readAttr(name = "amplitude", parse = ::parseSvgFloat) ?: 1f,
                exponent = ctx.readAttr(name = "exponent", parse = ::parseSvgFloat) ?: 1f,
                offset = ctx.readAttr(name = "offset", parse = ::parseSvgFloat) ?: 0f,
            )
        }

        else -> {
            TransferFunction.Identity
        }
    }
}

/**
 * Read the `tableValues` attribute from the current `feFunc*` element and
 * tokenize it into a [kotlinx.collections.immutable.PersistentList] of floats.
 * Tokens that fail [parseSvgFloat] are dropped with a warning; an absent attribute
 * or a fully-invalid string produces an empty list.
 */
private fun parseFeFuncTableValues(ctx: ParseContext): ImmutableList<Float> =
    readNumberList(
        ctx = ctx,
        name = TABLE_VALUES_ATTRIBUTE,
    ) { raw -> tokenizeValues(raw = raw).mapNotNull(transform = ::parseSvgFloat) }.toPersistentList()
