package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.ColorMatrixType
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.TransferFunction
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ANGLE_UNIT_DEG
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ANGLE_UNIT_GRAD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ANGLE_UNIT_RAD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ANGLE_UNIT_TURN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEGREES_PER_GRAD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEGREES_PER_HALF_TURN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEGREES_PER_TURN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.LIST_SEPARATORS
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SCALE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SUFFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.WHITESPACE_RUN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.PI

private const val CSS_REFERENCE_DPI = 96f
private const val DROP_SHADOW_LENGTHS_WITH_BLUR = 3
private const val GRAYSCALE_FUNCTION = "grayscale"
private const val SEPIA_FUNCTION = "sepia"
private const val SATURATE_FUNCTION = "saturate"
private const val BRIGHTNESS_FUNCTION = "brightness"
private const val CONTRAST_FUNCTION = "contrast"
private const val INVERT_FUNCTION = "invert"
private const val OPACITY_FUNCTION = "opacity"

/**
 * Desugar a CSS `<filter-function-list>` string into an ordered
 * [ImmutableList] of [FilterPrimitive]s, or `null` on any parse failure.
 *
 * Accepted functions: `blur`, `grayscale`, `sepia`, `saturate`, `hue-rotate`,
 * `brightness`, `contrast`, `invert`, `opacity`, `drop-shadow`. Each function
 * lowers to the corresponding [FilterPrimitive] arm (see ADR-0007 §Decision 2).
 *
 * Amount arguments (`0`–`1` or `0%`–`100%`) are normalised: a trailing `%`
 * divides by 100, so `50%` and `0.5` are equivalent. Angle arguments for
 * `hue-rotate` accept `deg`, `rad`, `grad`, `turn`, or a bare number (degrees).
 *
 * Returns `null` for: empty/blank [raw]; an unrecognised function name; a
 * malformed argument in any function. **The entire list is invalidated on the
 * first failure** — there is no partial result — matching resvg's behaviour.
 * [warn] receives a human-readable description of the failure; it is called
 * before returning `null`.
 *
 * **Gotcha — invalid-function rule:** a single bad function (unknown name or
 * unparseable arg) discards the whole list, not just that function. The caller
 * (`filterProp`) then ignores the whole declaration.
 *
 * **Gotcha — em / two-value blur:** length tokens are resolved at 96 dpi with
 * zero font/viewport context, so `em`/`ex`/`%` resolve to 0. `blur()` takes
 * only the first space-separated token; a two-value `stdDeviation` (anisotropic
 * blur) is not supported and the second value is silently ignored.
 */
internal fun parseCssFilterFunctions(
    raw: String,
    warn: (String) -> Unit,
): ImmutableList<FilterPrimitive>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) {
        return null
    }

    val items = tokenizeFunctionList(trimmed)
    if (items.isEmpty()) {
        return null
    }

    val primitives = mutableListOf<FilterPrimitive>()
    for (entry in items) {
        val name = entry.first
        val args = entry.second
        val primitive = desugarFilterFunction(name, args, warn) ?: return null
        primitives.add(primitive)
    }
    return primitives.toPersistentList()
}

// ---------------------------------------------------------------------------
// Tokenizer
// ---------------------------------------------------------------------------

/**
 * Tokenize a CSS filter-function list string into `(name, args)` pairs.
 *
 * Each item matches `<ident>(<body>)` where `<ident>` is a CSS identifier
 * (letters, digits, hyphens) and `<body>` is anything inside the outer
 * parentheses. Items may be separated by whitespace. An empty list signals
 * that [raw] contains no function tokens; the caller treats this as a failed
 * parse.
 */
private fun tokenizeFunctionList(raw: String): List<Pair<String, String>> {
    val functions = mutableListOf<Pair<String, String>>()
    var pos = 0
    while (true) {
        val open = raw.indexOf('(', pos)
        if (open < 0) {
            return functions
        }
        val name = raw.substring(pos, open).takeLastWhile(::isNameCharacter)
        pos = open + 1
        if (name.isNotEmpty()) {
            val close = raw.indexOf(')', pos)
            if (close < 0) {
                return functions
            }
            functions += name to raw.substring(pos, close)
            pos = close + 1
        }
    }
}

private fun isNameCharacter(char: Char): Boolean = char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char == '_' || char == '-'

// ---------------------------------------------------------------------------
// Dispatcher
// ---------------------------------------------------------------------------

private fun desugarFilterFunction(
    name: String,
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive? =
    when (name) {
        "blur" -> {
            desugarBlur(args, warn)
        }

        GRAYSCALE_FUNCTION -> {
            desugarGrayscale(args, warn)
        }

        SEPIA_FUNCTION -> {
            desugarSepia(args, warn)
        }

        SATURATE_FUNCTION -> {
            desugarSaturate(args, warn)
        }

        "hue-rotate" -> {
            desugarHueRotate(args, warn)
        }

        BRIGHTNESS_FUNCTION -> {
            desugarBrightness(args, warn)
        }

        CONTRAST_FUNCTION -> {
            desugarContrast(args, warn)
        }

        INVERT_FUNCTION -> {
            desugarInvert(args, warn)
        }

        OPACITY_FUNCTION -> {
            desugarOpacity(args, warn)
        }

        "drop-shadow" -> {
            desugarDropShadow(args, warn)
        }

        else -> {
            warn("unknown CSS filter function '${name.issueValue()}'")
            null
        }
    }

// ---------------------------------------------------------------------------
// Per-function desugaring
// ---------------------------------------------------------------------------

/**
 * `blur(<length>)` → `GaussianBlur(stdDeviation = <resolved px>)`.
 *
 * Empty args → stdDeviation 0 (identity). Negative values are clamped to 0.
 * Only the first space-separated token is used; a two-value (anisotropic)
 * stdDeviation is not supported — the second value is silently ignored.
 * Returns `null` and warns if the token cannot be parsed as a length.
 */
private fun desugarBlur(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.GaussianBlur? {
    val trimmed = args.trim()
    val stdDev =
        if (trimmed.isEmpty()) {
            0f
        } else {
            val firstToken = trimmed.split(WHITESPACE_RUN).first()
            val resolved = resolveLengthToUserUnits(firstToken)
            if (resolved == null) {
                warn("blur(): cannot parse length '${firstToken.issueValue()}'")
                return null
            }
            resolved.coerceAtLeast(0f)
        }
    return FilterPrimitive.GaussianBlur(stdDeviation = stdDev)
}

/**
 * `grayscale(<amount>)` → `ColorMatrix(Matrix(grayscaleMatrix(a)))`.
 *
 * Default amount = 1. Amount is clamped to [0, 1].
 */
private fun desugarGrayscale(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = GRAYSCALE_FUNCTION) ?: return null
    val clamped = a.coerceIn(0f, 1f)
    return FilterPrimitive.ColorMatrix(ColorMatrixType.Matrix(grayscaleMatrix(clamped)))
}

/**
 * `sepia(<amount>)` → `ColorMatrix(Matrix(sepiaMatrix(a)))`.
 *
 * Default amount = 1. Amount is clamped to [0, 1].
 */
private fun desugarSepia(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = SEPIA_FUNCTION) ?: return null
    val clamped = a.coerceIn(0f, 1f)
    return FilterPrimitive.ColorMatrix(ColorMatrixType.Matrix(sepiaMatrix(clamped)))
}

/**
 * `saturate(<amount>)` → `ColorMatrix(Saturate(s))`.
 *
 * Default amount = 1. No clamp (over-saturation is valid per spec).
 */
private fun desugarSaturate(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = SATURATE_FUNCTION) ?: return null
    return FilterPrimitive.ColorMatrix(ColorMatrixType.Saturate(a))
}

/**
 * `hue-rotate(<angle>)` → `ColorMatrix(HueRotate(degrees))`.
 *
 * Empty args → 0 degrees.
 */
private fun desugarHueRotate(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val trimmed = args.trim()
    val degrees =
        if (trimmed.isEmpty()) {
            0f
        } else {
            parseCssAngle(trimmed) ?: run {
                warn("hue-rotate(): cannot parse angle '${trimmed.issueValue()}'")
                return null
            }
        }
    return FilterPrimitive.ColorMatrix(ColorMatrixType.HueRotate(degrees))
}

/**
 * `brightness(<amount>)` → `ComponentTransfer(r/g/b = Linear(a, 0), a = Identity)`.
 *
 * Default amount = 1.
 */
private fun desugarBrightness(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = BRIGHTNESS_FUNCTION) ?: return null
    val fn = TransferFunction.Linear(slope = a, intercept = 0f)
    return FilterPrimitive.ComponentTransfer(r = fn, g = fn, b = fn, a = TransferFunction.Identity)
}

/**
 * `contrast(<amount>)` → `ComponentTransfer(r/g/b = Linear(a, (1-a)/2), a = Identity)`.
 *
 * Default amount = 1.
 */
private fun desugarContrast(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = CONTRAST_FUNCTION) ?: return null
    val fn = TransferFunction.Linear(slope = a, intercept = (1f - a) / 2f)
    return FilterPrimitive.ComponentTransfer(r = fn, g = fn, b = fn, a = TransferFunction.Identity)
}

/**
 * `invert(<amount>)` → `ComponentTransfer(r/g/b = Table([a, 1-a]), a = Identity)`.
 *
 * Default amount = 1. Amount is clamped to [0, 1].
 */
private fun desugarInvert(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = INVERT_FUNCTION) ?: return null
    val clamped = a.coerceIn(0f, 1f)
    val fn = TransferFunction.Table(persistentListOf(clamped, 1f - clamped))
    return FilterPrimitive.ComponentTransfer(r = fn, g = fn, b = fn, a = TransferFunction.Identity)
}

/**
 * `opacity(<amount>)` → `ComponentTransfer(r/g/b = Identity, a = Table([0, a]))`.
 *
 * Default amount = 1. Amount is clamped to [0, 1].
 */
private fun desugarOpacity(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args, default = 1f, warn = warn, context = OPACITY_FUNCTION) ?: return null
    val clamped = a.coerceIn(0f, 1f)
    val aFn = TransferFunction.Table(persistentListOf(0f, clamped))
    return FilterPrimitive.ComponentTransfer(
        r = TransferFunction.Identity,
        g = TransferFunction.Identity,
        b = TransferFunction.Identity,
        a = aFn,
    )
}

/**
 * `drop-shadow(<args>)` → `DropShadow(dx, dy, stdDeviation, floodColor, floodOpacity=1f)`.
 *
 * Tokens may be comma- or whitespace-separated. The color token is identified
 * by probing each token with [Color.parse]: it may appear before or after the
 * length tokens. The remaining 2 or 3 length tokens are interpreted as
 * `dx dy [blur=0]`. Requires at least `dx` and `dy`; returns `null` and warns
 * if fewer than two length tokens are found or any length fails to parse.
 *
 * **Gotcha:** `floodOpacity` is always 1.0 (opacity from the color token's
 * own alpha channel only; `drop-shadow` has no separate opacity argument).
 *
 * **Gotcha — `currentColor`:** `currentColor` in the color position resolves
 * to opaque black; the element's computed `color` value is not
 * threaded into the filter parser.
 */
private fun desugarDropShadow(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.DropShadow? {
    // Split on commas or whitespace, preserving all tokens.
    val tokens = args.trim().split(LIST_SEPARATORS).filter { it.isNotEmpty() }
    if (tokens.size < 2) {
        warn("drop-shadow(): need at least dx and dy; got '${args.issueValue()}'")
        return null
    }

    // Separate color token from length tokens. A token is a color if Color.parse accepts it.
    val resolvedColor = parseDropShadowColor(tokens)
    val lengths = tokens.filter { Color.parse(it) == null }

    if (lengths.size < 2) {
        warn("drop-shadow(): need at least dx and dy; got '${args.issueValue()}'")
        return null
    }

    val dx =
        resolveLengthToUserUnits(lengths[0]) ?: run {
            warn("drop-shadow(): cannot parse dx '${lengths[0].issueValue()}'")
            return null
        }
    val dy =
        resolveLengthToUserUnits(lengths[1]) ?: run {
            warn("drop-shadow(): cannot parse dy '${lengths[1].issueValue()}'")
            return null
        }
    val blur =
        if (lengths.size >= DROP_SHADOW_LENGTHS_WITH_BLUR) {
            resolveLengthToUserUnits(lengths[2]) ?: run {
                warn("drop-shadow(): cannot parse blur '${lengths[2].issueValue()}'")
                return null
            }
        } else {
            0f
        }

    return FilterPrimitive.DropShadow(
        dx = dx,
        dy = dy,
        stdDeviation = blur.coerceAtLeast(0f),
        floodColor = resolvedColor,
        floodOpacity = 1f,
    )
}

// ---------------------------------------------------------------------------
// Color helpers
// ---------------------------------------------------------------------------

/**
 * Scan [tokens] for the first token accepted by [Color.parse] and return it as
 * a [Color.Resolved]. `currentColor` resolves to opaque black (known limitation:
 * the element's computed `color` is not available here). Returns opaque black if no
 * token parses as a color (the CSS default for `drop-shadow`).
 */
private fun parseDropShadowColor(tokens: List<String>): Color.Resolved {
    for (token in tokens) {
        val parsed = Color.parse(token) ?: continue
        return when (parsed) {
            is Color.Resolved -> parsed
            Color.CurrentColor -> Color.Resolved(0f, 0f, 0f, 1f)
        }
    }
    return Color.Resolved(0f, 0f, 0f, 1f)
}

// ---------------------------------------------------------------------------
// Length helpers
// ---------------------------------------------------------------------------

/**
 * A [LengthContext] at 96 dpi with zero viewport-reference length and zero
 * font size, used to resolve physical units (mm, cm, in, pt, pc) for
 * CSS filter-function length arguments where no layout context is available.
 * Relative units (`em`, `ex`, `%`) resolve to 0 against this context.
 */
private val FILTER_LENGTH_CTX = LengthContext(viewportRefLength = 0f, fontSize = 0f, dpi = CSS_REFERENCE_DPI)

/**
 * Parse a CSS `<length>` token to user units at 96 dpi.
 *
 * Accepted units: bare number (user units / px equivalent), `px`, `pt`, `pc`,
 * `mm`, `cm`, `in`. Relative units (`em`, `ex`, `%`) resolve to 0 via
 * [FILTER_LENGTH_CTX] (zero viewport/font context — best-effort for this
 * parse phase). Returns `null` when the token is not parseable as any length.
 */
private fun resolveLengthToUserUnits(token: String): Float? {
    val length = parseSvgLength(token) ?: return null
    return when (length.unit) {
        LengthUnit.USER, LengthUnit.PX -> length.value
        else -> length.resolve(FILTER_LENGTH_CTX)
    }
}

// ---------------------------------------------------------------------------
// Amount helpers
// ---------------------------------------------------------------------------

/**
 * Parse a single `<amount>` token to a float.
 *
 * - Empty string → `null` (signals "use the caller's default").
 * - Trailing `%` → divides by 100 (`50%` → `0.5f`).
 * - Otherwise → `toFloatOrNull()`.
 *
 * Returns `null` for an empty token (not a failure) or for a non-numeric
 * token (a failure; the caller must warn). Distinguishing the two cases
 * is the caller's responsibility: call [parseOptionalAmount] for the
 * optional-with-default pattern.
 */
private fun parseAmount(token: String): Float? {
    val trimmed = token.trim()
    if (trimmed.isEmpty()) {
        return null
    }
    return if (trimmed.endsWith(PERCENT_SUFFIX)) {
        trimmed.dropLast(1).toFloatOrNull()?.div(PERCENT_SCALE)
    } else {
        trimmed.toFloatOrNull()
    }
}

/**
 * Parse the single optional `<amount>` argument from a filter-function args
 * string, returning [default] when [args] is blank.
 *
 * Returns [default] for blank [args]; returns the parsed float for a valid
 * token (applying the `%` ÷ 100 normalisation via [parseAmount]); returns
 * `null` and emits [warn] when [args] is non-empty but the token is
 * unparseable — signalling a list-invalidating parse failure to the caller.
 */
private fun parseOptionalAmount(
    args: String,
    default: Float,
    warn: (String) -> Unit,
    context: String,
): Float? {
    val trimmed = args.trim()
    if (trimmed.isEmpty()) {
        return default
    }
    val value = parseAmount(trimmed)
    if (value == null) {
        warn("$context(): cannot parse amount '${trimmed.issueValue()}'")
        return null
    }
    return value
}

// ---------------------------------------------------------------------------
// Angle helper
// ---------------------------------------------------------------------------

/**
 * Parse a CSS `<angle>` token to degrees (as a [Float]).
 *
 * Accepted units:
 * - `deg` or bare number → degrees (identity).
 * - `rad` → multiplied by `180/π`.
 * - `grad` → multiplied by `0.9` (400 grad = 360°).
 * - `turn` → multiplied by `360`.
 *
 * Returns `null` on a non-numeric value or an unrecognised unit suffix.
 *
 * **Gotcha:** `grad` is checked before `rad` (longer suffix first) to prevent
 * the `rad` branch from matching the tail of a `grad` token.
 */
private fun parseCssAngle(token: String): Float? {
    val trimmed = token.trim()
    return when {
        // Check longer suffixes first so "grad" is not shadowed by "rad".
        trimmed.endsWith(ANGLE_UNIT_GRAD) -> {
            trimmed.removeSuffix(ANGLE_UNIT_GRAD).toFloatOrNull()?.let { it * DEGREES_PER_GRAD }
        }

        trimmed.endsWith(ANGLE_UNIT_TURN) -> {
            trimmed.removeSuffix(ANGLE_UNIT_TURN).toFloatOrNull()?.let { it * DEGREES_PER_TURN }
        }

        trimmed.endsWith(ANGLE_UNIT_DEG) -> {
            trimmed.removeSuffix(ANGLE_UNIT_DEG).toFloatOrNull()
        }

        trimmed.endsWith(ANGLE_UNIT_RAD) -> {
            trimmed.removeSuffix(ANGLE_UNIT_RAD).toFloatOrNull()?.let {
                it *
                    (DEGREES_PER_HALF_TURN / PI.toFloat())
            }
        }

        else -> {
            trimmed.toFloatOrNull()
        }
    }
}

// ---------------------------------------------------------------------------
// Color-matrix builders
// ---------------------------------------------------------------------------

/**
 * Build the 20-float row-major RGBA grayscale color matrix for the CSS
 * `grayscale(<amount>)` function, with [a] the amount (expected clamped to
 * [0, 1] by the caller). `a=1` → full greyscale; `a=0` → identity.
 *
 * Formula from CSS Filter Effects Level 1 §14.4 / SVG spec §15.10, using
 * sRGB luma weights 0.2126 (R), 0.7152 (G), 0.0722 (B). Let `b = 1 − a`:
 *
 * ```
 * R: [0.2126 + 0.7874·b,  0.7152 − 0.7152·b,  0.0722 − 0.0722·b,  0, 0]
 * G: [0.2126 − 0.2126·b,  0.7152 + 0.2848·b,  0.0722 − 0.0722·b,  0, 0]
 * B: [0.2126 − 0.2126·b,  0.7152 − 0.7152·b,  0.0722 + 0.9278·b,  0, 0]
 * A: [0,  0,  0,  1,  0]
 * ```
 */
private fun grayscaleMatrix(a: Float): ImmutableList<Float> {
    val b = 1f - a
    return persistentListOf(
        // R row
        0.2126f + 0.7874f * b,
        0.7152f - 0.7152f * b,
        0.0722f - 0.0722f * b,
        0f,
        0f,
        // G row
        0.2126f - 0.2126f * b,
        0.7152f + 0.2848f * b,
        0.0722f - 0.0722f * b,
        0f,
        0f,
        // B row
        0.2126f - 0.2126f * b,
        0.7152f - 0.7152f * b,
        0.0722f + 0.9278f * b,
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

/**
 * Build the 20-float row-major RGBA sepia color matrix for the CSS
 * `sepia(<amount>)` function, with [a] the amount (expected clamped to
 * [0, 1] by the caller). `a=1` → full sepia tone; `a=0` → identity.
 *
 * Formula from CSS Filter Effects Level 1 §14.4. Let `b = 1 − a`:
 *
 * ```
 * R: [0.393 + 0.607·b,  0.769 − 0.769·b,  0.189 − 0.189·b,  0, 0]
 * G: [0.349 − 0.349·b,  0.686 + 0.314·b,  0.168 − 0.168·b,  0, 0]
 * B: [0.272 − 0.272·b,  0.534 − 0.534·b,  0.131 + 0.869·b,  0, 0]
 * A: [0,  0,  0,  1,  0]
 * ```
 */
private fun sepiaMatrix(a: Float): ImmutableList<Float> {
    val b = 1f - a
    return persistentListOf(
        // R row
        0.393f + 0.607f * b,
        0.769f - 0.769f * b,
        0.189f - 0.189f * b,
        0f,
        0f,
        // G row
        0.349f - 0.349f * b,
        0.686f + 0.314f * b,
        0.168f - 0.168f * b,
        0f,
        0f,
        // B row
        0.272f - 0.272f * b,
        0.534f - 0.534f * b,
        0.131f + 0.869f * b,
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
