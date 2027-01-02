package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.ColorMatrixType
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.TransferFunction
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SCALE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.PERCENT_SUFFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.WHITESPACE_RUN
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAngle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.toUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val BLANKS = " \t\n\r\u000C"
private const val FUNCTION_NAME_ENDS = "($BLANKS"
private const val FUNCTION_END = ")"
private const val ARGUMENT_SEPARATORS = ",$BLANKS"
private const val DROP_SHADOW_OFFSETS = 2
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
 * A [CssScanner] finds where each function ends.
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
 * malformed argument in any function; a function without its closing
 * parenthesis; text outside of the functions. **The entire list is invalidated on the
 * first failure** — there is no partial result — matching resvg's behaviour.
 * [warn] receives a human-readable description of the failure; it is called
 * before returning `null`.
 *
 * **Gotcha — invalid-function rule:** a single bad function (unknown name or
 * unparseable arg) discards the whole list, not just that function. The caller
 * (`filterProp`) then ignores the whole declaration.
 *
 * **Gotcha — `%` / two-value blur:** lengths are resolved at 96 dpi, `em` and
 * `ex` with the element's font size from [sizes]; `%` resolves to 0. `blur()` takes
 * only the first space-separated token; a two-value `stdDeviation` (anisotropic
 * blur) is not supported and the second value is silently ignored.
 */
internal fun parseCssFilterFunctions(
    raw: String,
    sizes: FontSizes = FontSizes(),
    warn: (String) -> Unit,
): ImmutableList<FilterPrimitive>? {
    val scanner = CssScanner(raw = raw)
    val primitives = mutableListOf<FilterPrimitive>()
    while (true) {
        val name = scanner.readUntil(delimiters = FUNCTION_NAME_ENDS)
        val end = scanner.readDelimiter()
        if (end == '(' && name.isNotEmpty()) {
            val args = scanner.readUntil(delimiters = FUNCTION_END)
            if (scanner.readDelimiter() == null) {
                warn("${name.issueValue()}(): the closing parenthesis is missing")
                return null
            }
            primitives += desugarFilterFunction(name = name, args = args, sizes = sizes, warn = warn) ?: return null
        } else if (end == '(' || name.isNotEmpty()) {
            warn("there is text outside of the filter functions")
            return null
        } else if (end == null) {
            return primitives.toPersistentList().ifEmpty { null }
        }
    }
}

// ---------------------------------------------------------------------------
// Dispatcher
// ---------------------------------------------------------------------------

private fun desugarFilterFunction(
    name: String,
    args: String,
    sizes: FontSizes,
    warn: (String) -> Unit,
): FilterPrimitive? =
    when (name.lowercase()) {
        "blur" -> {
            desugarBlur(args = args, sizes = sizes, warn = warn)
        }

        GRAYSCALE_FUNCTION -> {
            desugarGrayscale(args = args, warn = warn)
        }

        SEPIA_FUNCTION -> {
            desugarSepia(args = args, warn = warn)
        }

        SATURATE_FUNCTION -> {
            desugarSaturate(args = args, warn = warn)
        }

        "hue-rotate" -> {
            desugarHueRotate(args = args, warn = warn)
        }

        BRIGHTNESS_FUNCTION -> {
            desugarBrightness(args = args, warn = warn)
        }

        CONTRAST_FUNCTION -> {
            desugarContrast(args = args, warn = warn)
        }

        INVERT_FUNCTION -> {
            desugarInvert(args = args, warn = warn)
        }

        OPACITY_FUNCTION -> {
            desugarOpacity(args = args, warn = warn)
        }

        "drop-shadow" -> {
            desugarDropShadow(args = args, sizes = sizes, warn = warn)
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
 * Empty args → stdDeviation 0 (identity).
 * Only the first space-separated token is used; a two-value (anisotropic)
 * stdDeviation is not supported — the second value is silently ignored.
 * Returns `null` and warns if the token cannot be parsed as a length.
 */
private fun desugarBlur(
    args: String,
    sizes: FontSizes,
    warn: (String) -> Unit,
): FilterPrimitive.GaussianBlur? {
    val trimmed = args.trim()
    val stdDev =
        if (trimmed.isEmpty()) {
            0f
        } else {
            val firstToken = trimmed.split(regex = WHITESPACE_RUN).first()
            val resolved = resolveBlurToUserUnits(token = firstToken, sizes = sizes)
            if (resolved == null) {
                warn("blur(): cannot parse length '${firstToken.issueValue()}'")
                return null
            }
            resolved
        }
    return FilterPrimitive.GaussianBlur(stdDeviation = stdDev)
}

/**
 * `grayscale(<amount>)` → `ColorMatrix(Matrix(grayscaleMatrix(a)))`.
 *
 * Default amount = 1. Amounts above 1 count as 1.
 */
private fun desugarGrayscale(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = GRAYSCALE_FUNCTION) ?: return null
    val clamped = a.coerceAtMost(maximumValue = 1f)
    return FilterPrimitive.ColorMatrix(type = ColorMatrixType.Matrix(values = grayscaleMatrix(a = clamped)))
}

/**
 * `sepia(<amount>)` → `ColorMatrix(Matrix(sepiaMatrix(a)))`.
 *
 * Default amount = 1. Amounts above 1 count as 1.
 */
private fun desugarSepia(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ColorMatrix? {
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = SEPIA_FUNCTION) ?: return null
    val clamped = a.coerceAtMost(maximumValue = 1f)
    return FilterPrimitive.ColorMatrix(type = ColorMatrixType.Matrix(values = sepiaMatrix(a = clamped)))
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
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = SATURATE_FUNCTION) ?: return null
    return FilterPrimitive.ColorMatrix(type = ColorMatrixType.Saturate(s = a))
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
            parseSvgAngle(raw = trimmed) ?: run {
                warn("hue-rotate(): cannot parse angle '${trimmed.issueValue()}'")
                return null
            }
        }
    return FilterPrimitive.ColorMatrix(type = ColorMatrixType.HueRotate(degrees = degrees))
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
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = BRIGHTNESS_FUNCTION) ?: return null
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
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = CONTRAST_FUNCTION) ?: return null
    val fn = TransferFunction.Linear(slope = a, intercept = (1f - a) / 2f)
    return FilterPrimitive.ComponentTransfer(r = fn, g = fn, b = fn, a = TransferFunction.Identity)
}

/**
 * `invert(<amount>)` → `ComponentTransfer(r/g/b = Table([a, 1-a]), a = Identity)`.
 *
 * Default amount = 1. Amounts above 1 count as 1.
 */
private fun desugarInvert(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = INVERT_FUNCTION) ?: return null
    val clamped = a.coerceAtMost(maximumValue = 1f)
    val fn = TransferFunction.Table(values = persistentListOf(clamped, 1f - clamped))
    return FilterPrimitive.ComponentTransfer(r = fn, g = fn, b = fn, a = TransferFunction.Identity)
}

/**
 * `opacity(<amount>)` → `ComponentTransfer(r/g/b = Identity, a = Table([0, a]))`.
 *
 * Default amount = 1. Amounts above 1 count as 1.
 */
private fun desugarOpacity(
    args: String,
    warn: (String) -> Unit,
): FilterPrimitive.ComponentTransfer? {
    val a = parseOptionalAmount(args = args, default = 1f, warn = warn, context = OPACITY_FUNCTION) ?: return null
    val clamped = a.coerceAtMost(maximumValue = 1f)
    val aFn = TransferFunction.Table(values = persistentListOf(0f, clamped))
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
 * `dx dy [blur=0]`. Returns `null` and warns if there are fewer or more length
 * tokens, or a second color, or if any length fails to parse.
 *
 * **Gotcha:** `floodOpacity` is always 1.0 (opacity from the color token's
 * own alpha channel only; `drop-shadow` has no separate opacity argument).
 *
 * `currentColor` in the color position, or no color, is [Color.CurrentColor]: one rule may
 * serve elements of different colors, so the cascade settles it for each.
 */
private fun desugarDropShadow(
    args: String,
    sizes: FontSizes,
    warn: (String) -> Unit,
): FilterPrimitive.DropShadow? {
    val tokens = splitArguments(args = args)

    // Separate color token from length tokens. A token is a color if Color.parse accepts it.
    val color = tokens.firstNotNullOfOrNull(transform = Color::parse) ?: Color.CurrentColor
    val lengths = tokens.filter { Color.parse(input = it) == null }

    val colorCount = tokens.size - lengths.size
    if (lengths.size !in DROP_SHADOW_OFFSETS..DROP_SHADOW_LENGTHS_WITH_BLUR || colorCount > 1) {
        warn("drop-shadow(): needs two or three lengths and at most one color")
        return null
    }

    val dx =
        resolveLengthToUserUnits(token = lengths[0], sizes = sizes) ?: run {
            warn("drop-shadow(): cannot parse dx '${lengths[0].issueValue()}'")
            return null
        }
    val dy =
        resolveLengthToUserUnits(token = lengths[1], sizes = sizes) ?: run {
            warn("drop-shadow(): cannot parse dy '${lengths[1].issueValue()}'")
            return null
        }
    val blur =
        if (lengths.size >= DROP_SHADOW_LENGTHS_WITH_BLUR) {
            resolveBlurToUserUnits(token = lengths[2], sizes = sizes) ?: run {
                warn("drop-shadow(): cannot parse blur '${lengths[2].issueValue()}'")
                return null
            }
        } else {
            0f
        }

    return FilterPrimitive.DropShadow(
        dx = dx,
        dy = dy,
        stdDeviation = blur,
        floodColor = color,
        floodOpacity = 1f,
    )
}

/** The arguments of a function, one of which can be a function itself, such as `rgb(0, 0, 0)`. */
private fun splitArguments(args: String): List<String> {
    val scanner = CssScanner(raw = args)
    val arguments = mutableListOf<String>()
    do {
        arguments += scanner.readUntil(delimiters = ARGUMENT_SEPARATORS)
    } while (scanner.readDelimiter() != null)
    return arguments.filter { it.isNotEmpty() }
}

// ---------------------------------------------------------------------------
// Length helpers
// ---------------------------------------------------------------------------

/**
 * Parse a CSS `<length>` token to user units at 96 dpi.
 *
 * Every unit of [parseSvgLength] is accepted; `%`, which CSS does not allow
 * here, resolves to 0. Returns `null` when the token is not parseable as any length.
 */
private fun resolveLengthToUserUnits(
    token: String,
    sizes: FontSizes,
): Float? {
    val length = parseSvgLength(raw = token) ?: return null
    return if (length.unit == LengthUnit.PERCENT) {
        0f
    } else {
        length.toUserUnits { sizes.own }
    }
}

/** Like [resolveLengthToUserUnits], but also `null` for a negative length, which CSS does not allow for a blur. */
private fun resolveBlurToUserUnits(
    token: String,
    sizes: FontSizes,
): Float? {
    val blur = resolveLengthToUserUnits(token = token, sizes = sizes) ?: return null
    return if (blur < 0f) {
        null
    } else {
        blur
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
 * - Otherwise → [parseSvgFloat].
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
    return if (trimmed.endsWith(suffix = PERCENT_SUFFIX)) {
        parseSvgFloat(raw = trimmed.dropLast(n = 1))?.div(other = PERCENT_SCALE)
    } else {
        parseSvgFloat(raw = trimmed)
    }
}

/**
 * Parse the single optional `<amount>` argument from a filter-function args
 * string, returning [default] when [args] is blank.
 *
 * Returns [default] for blank [args]; returns the parsed float for a valid
 * token (applying the `%` ÷ 100 normalisation via [parseAmount]); returns
 * `null` and emits [warn] when [args] is non-empty but the token is unparseable
 * or negative — signalling a list-invalidating parse failure to the caller.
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
    val value = parseAmount(token = trimmed)
    if (value == null || value < 0f) {
        warn("$context(): cannot parse amount '${trimmed.issueValue()}'")
        return null
    }
    return value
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
