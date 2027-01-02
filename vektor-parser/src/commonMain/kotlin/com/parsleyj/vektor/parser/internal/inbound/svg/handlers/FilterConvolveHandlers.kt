package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.model.ConvolveEdgeMode
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import kotlinx.collections.immutable.toPersistentList

private const val TRUE_KEYWORD = "true"
private const val DEFAULT_CONVOLVE_ORDER = 3

// feConvolveMatrix handlers (split from ElementHandlers.kt): the
// `<feConvolveMatrix>` primitive and the four attribute resolvers its
// in-error rules (SVG §15.13) need — order, kernelMatrix, divisor, target.

/**
 * Parse an `<feConvolveMatrix>` primitive per SVG §15.13.
 *
 * Reads `order`, `kernelMatrix`, `divisor`, `bias`, `targetX`/`targetY`,
 * `edgeMode`, and `preserveAlpha`. Any in-error condition (order ≤ 0,
 * `kernelMatrix` length ≠ `orderX × orderY`, explicit `divisor=0`, or
 * `targetX`/`targetY` out of range) sets `inError=true` on the returned node and
 * warns once; parsing continues so all fields are populated with best-effort defaults.
 * The renderer then renders the element as transparent (SVG §15.13 in-error
 * semantics — not a pass-through). See [FilterPrimitive.ConvolveMatrix.inError].
 */
internal fun parseFeConvolveMatrix(ctx: ParseContext): FilterPrimitive.ConvolveMatrix {
    var inError = false

    // --- order ---
    // parseConvolveOrder already returns (3, 3, true) on any error path, so
    // order.x/order.y are safe to use as-is in subsequent parsing steps.
    val order = parseConvolveOrder(raw = ctx.pull.attribute(name = "order"))
    if (order.inError) {
        inError = true
    }

    // --- kernelMatrix ---
    val kernelParse =
        parseConvolveKernel(
            raw = ctx.pull.attribute(name = "kernelMatrix"),
            orderX = order.x,
            orderY = order.y,
        )
    val kernel = kernelParse.values
    if (kernelParse.inError) {
        inError = true
    }

    // --- divisor ---
    val divisor =
        resolveConvolveDivisor(authored = ctx.readAttr(name = "divisor", parse = ::parseSvgFloat), kernel = kernel) {
            inError =
                true
        }

    // --- bias ---
    val bias = ctx.readAttr(name = "bias", parse = ::parseSvgFloat) ?: 0f

    // --- targetX / targetY ---
    val targetX = resolveConvolveTarget(raw = ctx.pull.attribute(name = "targetX"), order = order.x) { inError = true }
    val targetY = resolveConvolveTarget(raw = ctx.pull.attribute(name = "targetY"), order = order.y) { inError = true }

    if (inError) {
        ctx.recordIssue(
            severity = Severity.Warning,
            message = "invalid order, kernelMatrix, divisor, targetX or targetY in <feConvolveMatrix>; the filtered element will not render",
            source = ctx.currentLoc(),
        )
    }

    // --- edgeMode ---
    val edgeMode =
        when (ctx.pull.attribute(name = "edgeMode")?.trim()) {
            "wrap" -> ConvolveEdgeMode.Wrap
            "none" -> ConvolveEdgeMode.None
            else -> ConvolveEdgeMode.Duplicate
        }

    // --- preserveAlpha ---
    val preserveAlpha = ctx.pull.attribute(name = "preserveAlpha")?.trim() == TRUE_KEYWORD

    val io = filterIoAttrs(ctx = ctx)
    val subregion = filterSubregionAttrs(ctx = ctx)
    return FilterPrimitive.ConvolveMatrix(
        orderX = order.x,
        orderY = order.y,
        kernel = kernel.toPersistentList(),
        divisor = divisor,
        bias = bias,
        targetX = targetX,
        targetY = targetY,
        edgeMode = edgeMode,
        preserveAlpha = preserveAlpha,
        inError = inError,
        subregion = subregion,
        input = io.input,
        result = io.result,
        colorInterpolationLinear = io.colorInterpolationLinear,
    )
}

/** Parsed `order` of `<feConvolveMatrix>`: kernel width and height, and whether it is in error. */
private class ConvolveOrder(
    val x: Int,
    val y: Int,
    val inError: Boolean,
)

/** Parsed `kernelMatrix` of `<feConvolveMatrix>`: kernel values, and whether they are in error. */
private class ConvolveKernel(
    val values: List<Float>,
    val inError: Boolean,
)

/**
 * Parse the `order` attribute of `<feConvolveMatrix>` into `(orderX, orderY, inError)`.
 *
 * - Absent / empty → `(3, 3, false)` (SVG §15.13 lacuna: default order is 3).
 * - 1 positive-integer token `n` → `(n, n, false)` (square kernel).
 * - 2 positive-integer tokens `nx ny` → `(nx, ny, false)` (anisotropic kernel).
 * - Any unparseable token, or either value ≤ 0 → `(3, 3, true)` (in-error).
 * - 3+ tokens → `(3, 3, true)` (in-error: SVG §15.13 disallows extra values).
 *
 * The `(3, 3, true)` fallback on error ensures subsequent parsing steps
 * (`parseConvolveKernel`, `resolveConvolveTarget`) receive a safe, non-zero order.
 */
private fun parseConvolveOrder(raw: String?): ConvolveOrder {
    val tokens = tokenizeValues(raw = raw)
    if (tokens.isEmpty()) {
        return ConvolveOrder(x = DEFAULT_CONVOLVE_ORDER, y = DEFAULT_CONVOLVE_ORDER, inError = false)
    }
    return when (tokens.size) {
        1 -> {
            val n = tokens[0].toIntOrNull()
            if (n == null || n <= 0) {
                ConvolveOrder(x = DEFAULT_CONVOLVE_ORDER, y = DEFAULT_CONVOLVE_ORDER, inError = true)
            } else {
                ConvolveOrder(x = n, y = n, inError = false)
            }
        }

        2 -> {
            val nx = tokens[0].toIntOrNull()
            val ny = tokens[1].toIntOrNull()
            if (nx == null || ny == null || nx <= 0 || ny <= 0) {
                ConvolveOrder(x = DEFAULT_CONVOLVE_ORDER, y = DEFAULT_CONVOLVE_ORDER, inError = true)
            } else {
                ConvolveOrder(x = nx, y = ny, inError = false)
            }
        }

        else -> {
            ConvolveOrder(x = DEFAULT_CONVOLVE_ORDER, y = DEFAULT_CONVOLVE_ORDER, inError = true)
        }
    }
}

/**
 * Parse the `kernelMatrix` attribute into `(kernel, inError)`.
 *
 * - Absent / empty → `(emptyList, true)` (in-error: kernelMatrix is required).
 * - Any non-numeric token → `(floats-so-far, true)` (in-error).
 * - `floats.size != orderX * orderY` → `(floats, true)` (in-error: length mismatch).
 * - Correct count of numeric tokens → `(floats, false)`.
 */
private fun parseConvolveKernel(
    raw: String?,
    orderX: Int,
    orderY: Int,
): ConvolveKernel {
    val tokens = tokenizeValues(raw = raw)
    if (tokens.isEmpty()) {
        return ConvolveKernel(values = emptyList(), inError = true)
    }
    val floats = mutableListOf<Float>()
    for (token in tokens) {
        val f = parseSvgFloat(raw = token)
        if (f == null) {
            return ConvolveKernel(values = floats, inError = true)
        }
        floats += f
    }
    val expectedSize = orderX * orderY
    return if (floats.size != expectedSize) {
        ConvolveKernel(values = floats, inError = true)
    } else {
        ConvolveKernel(values = floats, inError = false)
    }
}

/**
 * Resolve the `divisor` attribute per SVG §15.13.
 *
 * - [authored] is 0: calls [onError] (sets `inError`) and returns 1f.
 * - [authored] is any other number: returns it.
 * - `null` (absent or unparseable): default = `kernel.sum()` if non-zero, else 1f.
 */
private fun resolveConvolveDivisor(
    authored: Float?,
    kernel: List<Float>,
    onError: () -> Unit,
): Float {
    if (authored != null) {
        if (authored == 0f) {
            onError()
            return 1f
        }
        return authored
    }
    val sum = kernel.sum()
    return if (sum == 0f) {
        1f
    } else {
        sum
    }
}

/**
 * Resolve a `targetX` or `targetY` value per SVG §15.13.
 *
 * - Attr absent: `floor(order / 2)` (integer division; the kernel centre).
 * - Attr present, in `[0, order-1]`: that value.
 * - Attr present, out of range or unparseable: calls [onError] (sets `inError`),
 *   returns the default.
 */
private fun resolveConvolveTarget(
    raw: String?,
    order: Int,
    onError: () -> Unit,
): Int {
    val default = order / 2
    if (raw == null) {
        return default
    }
    val parsed = raw.trim().toIntOrNull()
    return if (parsed == null || parsed < 0 || parsed >= order) {
        onError()
        default
    } else {
        parsed
    }
}
