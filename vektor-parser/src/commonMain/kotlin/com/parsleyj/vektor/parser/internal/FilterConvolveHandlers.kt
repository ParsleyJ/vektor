package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.model.ConvolveEdgeMode
import com.parsleyj.vektor.core.model.FilterPrimitive
import kotlinx.collections.immutable.toPersistentList

// feConvolveMatrix handlers (#266, split from ElementHandlers.kt): the
// `<feConvolveMatrix>` primitive and the four attribute resolvers its
// in-error rules (SVG §15.18) need — order, kernelMatrix, divisor, target.

/**
 * Parse an `<feConvolveMatrix>` primitive (issue #204) per SVG §15.18.
 *
 * Reads `order`, `kernelMatrix`, `divisor`, `bias`, `targetX`/`targetY`,
 * `edgeMode`, and `preserveAlpha`. Any in-error condition (order ≤ 0,
 * `kernelMatrix` length ≠ `orderX × orderY`, explicit `divisor=0`, or
 * `targetX`/`targetY` out of range) sets `inError=true` on the returned node;
 * parsing continues so all fields are populated with best-effort defaults.
 * The renderer then renders the element as transparent (SVG §15.18 in-error
 * semantics — not a pass-through). See [FilterPrimitive.ConvolveMatrix.inError].
 */
internal fun parseFeConvolveMatrix(ctx: ParseContext): FilterPrimitive.ConvolveMatrix {
    var inError = false

    // --- order ---
    // parseConvolveOrder already returns (3, 3, true) on any error path, so
    // orderX/orderY are safe to use as-is in subsequent parsing steps.
    val (orderX, orderY, orderInError) = parseConvolveOrder(ctx.pull.attribute("order"))
    if (orderInError) {
        inError = true
    }

    // --- kernelMatrix ---
    val (kernel, kernelInError) =
        parseConvolveKernel(
            ctx.pull.attribute("kernelMatrix"),
            orderX,
            orderY,
        )
    if (kernelInError) {
        inError = true
    }

    // --- divisor ---
    val divisorAttr = ctx.pull.attribute("divisor")
    val divisor = resolveConvolveDivisor(divisorAttr, kernel) { inError = true }

    // --- bias ---
    val bias = ctx.pull.attribute("bias")?.toFloatOrNull() ?: 0f

    // --- targetX / targetY ---
    val targetX = resolveConvolveTarget(ctx.pull.attribute("targetX"), orderX) { inError = true }
    val targetY = resolveConvolveTarget(ctx.pull.attribute("targetY"), orderY) { inError = true }

    // --- edgeMode ---
    val edgeMode =
        when (ctx.pull.attribute("edgeMode")?.trim()) {
            "wrap" -> ConvolveEdgeMode.Wrap
            "none" -> ConvolveEdgeMode.None
            else -> ConvolveEdgeMode.Duplicate
        }

    // --- preserveAlpha ---
    val preserveAlpha = ctx.pull.attribute("preserveAlpha")?.trim() == "true"

    val (input, result) = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.ConvolveMatrix(
        orderX = orderX,
        orderY = orderY,
        kernel = kernel.toPersistentList(),
        divisor = divisor,
        bias = bias,
        targetX = targetX,
        targetY = targetY,
        edgeMode = edgeMode,
        preserveAlpha = preserveAlpha,
        inError = inError,
        subregion = subregion,
        input = input,
        result = result,
    )
}

/**
 * Parse the `order` attribute of `<feConvolveMatrix>` into `(orderX, orderY, inError)`.
 *
 * - Absent / empty → `(3, 3, false)` (SVG §15.18 lacuna: default order is 3).
 * - 1 positive-integer token `n` → `(n, n, false)` (square kernel).
 * - 2 positive-integer tokens `nx ny` → `(nx, ny, false)` (anisotropic kernel).
 * - Any unparseable token, or either value ≤ 0 → `(3, 3, true)` (in-error).
 * - 3+ tokens → `(3, 3, true)` (in-error: SVG §15.18 disallows extra values).
 *
 * The `(3, 3, true)` fallback on error ensures subsequent parsing steps
 * (`parseConvolveKernel`, `resolveConvolveTarget`) receive a safe, non-zero order.
 */
private fun parseConvolveOrder(raw: String?): Triple<Int, Int, Boolean> {
    val tokens = tokenizeValues(raw)
    if (tokens.isEmpty()) {
        return Triple(3, 3, false)
    }
    return when (tokens.size) {
        1 -> {
            val n = tokens[0].toIntOrNull()
            if (n == null || n <= 0) {
                Triple(3, 3, true)
            } else {
                Triple(n, n, false)
            }
        }

        2 -> {
            val nx = tokens[0].toIntOrNull()
            val ny = tokens[1].toIntOrNull()
            if (nx == null || ny == null || nx <= 0 || ny <= 0) {
                Triple(3, 3, true)
            } else {
                Triple(nx, ny, false)
            }
        }

        else -> {
            Triple(3, 3, true)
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
): Pair<List<Float>, Boolean> {
    val tokens = tokenizeValues(raw)
    if (tokens.isEmpty()) {
        return Pair(emptyList(), true)
    }
    val floats = mutableListOf<Float>()
    for (token in tokens) {
        val f = token.toFloatOrNull()
        if (f == null) {
            return Pair(floats, true)
        }
        floats += f
    }
    val expectedSize = orderX * orderY
    return if (floats.size != expectedSize) {
        Pair(floats, true)
    } else {
        Pair(floats, false)
    }
}

/**
 * Resolve the `divisor` attribute per SVG §15.18.
 *
 * - Attr present, parses to 0: calls [onError] (sets `inError`) and returns 1f.
 * - Attr present, parses to non-zero float: returns it.
 * - Attr present but unparseable: treated as absent (falls through to default).
 * - Attr absent: default = `kernel.sum()` if non-zero, else 1f.
 */
private fun resolveConvolveDivisor(
    raw: String?,
    kernel: List<Float>,
    onError: () -> Unit,
): Float {
    if (raw != null) {
        val parsed = raw.toFloatOrNull()
        if (parsed != null) {
            if (parsed == 0f) {
                onError()
                return 1f
            }
            return parsed
        }
        // Present but unparseable — treat as absent and fall through.
    }
    val sum = kernel.sum()
    return if (sum == 0f) {
        1f
    } else {
        sum
    }
}

/**
 * Resolve a `targetX` or `targetY` value per SVG §15.18.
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
    val parsed = raw.toIntOrNull()
    return if (parsed == null || parsed < 0 || parsed >= order) {
        onError()
        default
    } else {
        parsed
    }
}
