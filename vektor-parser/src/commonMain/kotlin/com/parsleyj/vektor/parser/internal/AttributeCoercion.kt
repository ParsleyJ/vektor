package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.MeetOrSlice
import com.parsleyj.vektor.core.geometry.ParAlignment
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.Visibility
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/**
 * Parse a single floating-point SVG attribute value.
 *
 * Only handles the bare-number form today (used by `cx`, `cy`, `r`
 * on `<circle>`). Unit suffixes (`px`, `em`, `%`, …) land with the
 * `Length` parser in a later phase.
 */
internal fun parseSvgFloat(raw: String): Float? = raw.trim().toFloatOrNull()

/**
 * Parse an SVG color attribute value. Accepts any CSS3 color form
 * recognised by [Color.parse]. Surrounding whitespace is tolerated.
 * Returns `null` on unrecognised input.
 */
internal fun parseSvgColor(raw: String): Color? = Color.parse(raw)

/**
 * Parse the four-number `viewBox` attribute: `"minX minY width height"`,
 * separated by whitespace and/or commas.
 *
 * Returns `null` on any parse failure (wrong number of components,
 * non-numeric token, …) so the caller can record an issue and fall
 * back to a `null` viewBox.
 */
internal fun parseSvgViewBox(raw: String): Rect? {
    val parts = raw.trim().split(LIST_SEPARATORS).filter { it.isNotEmpty() }
    if (parts.size != 4) return null
    val x = parts[0].toFloatOrNull() ?: return null
    val y = parts[1].toFloatOrNull() ?: return null
    val w = parts[2].toFloatOrNull() ?: return null
    val h = parts[3].toFloatOrNull() ?: return null
    return Rect(x, y, w, h)
}

/** Separator for whitespace-and/or-comma value lists (viewBox, points, dash-array). */
private val LIST_SEPARATORS = Regex("[\\s,]+")

/**
 * Parses the SVG `preserveAspectRatio` attribute value.
 *
 * The accepted grammar is `[defer] <align> [<meetOrSlice>]` where:
 * - `defer` is an optional leading token; when present it is silently consumed
 *   (the `defer` semantics apply to `<image>` only and are not implemented).
 *   No warning is emitted by this function; callers may warn on the `null`
 *   return path but `defer` alone does not cause a null return.
 * - `<align>` is one of the ten case-sensitive keywords:
 *   `none`, `xMinYMin`, `xMidYMin`, `xMaxYMin`, `xMinYMid`, `xMidYMid`,
 *   `xMaxYMid`, `xMinYMax`, `xMidYMax`, `xMaxYMax`.
 * - `<meetOrSlice>` is the optional trailing `meet` or `slice` token;
 *   omitting it defaults to `meet` per the SVG spec.
 *
 * Returns `null` when the input cannot be matched (unrecognised align keyword,
 * unrecognised meetOrSlice token, trailing tokens after the grammar ends, or
 * empty input after trimming), so the caller can fall back to
 * [PreserveAspectRatio.DEFAULT] and record a parse warning.
 *
 * @param raw The raw attribute string as it appears in the SVG source.
 * @return The parsed [PreserveAspectRatio], or `null` on parse failure.
 */
internal fun parseSvgPreserveAspectRatio(raw: String): PreserveAspectRatio? {
    val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return null

    var index = 0

    // Consume optional leading "defer" token silently (semantics unimplemented).
    if (tokens[index] == "defer") {
        index++
        if (index >= tokens.size) return null
    }

    val alignKeyword = tokens[index]
    index++

    val align =
        when (alignKeyword) {
            "none" -> ParAlignment.NONE
            "xMinYMin" -> ParAlignment.XMIN_YMIN
            "xMidYMin" -> ParAlignment.XMID_YMIN
            "xMaxYMin" -> ParAlignment.XMAX_YMIN
            "xMinYMid" -> ParAlignment.XMIN_YMID
            "xMidYMid" -> ParAlignment.XMID_YMID
            "xMaxYMid" -> ParAlignment.XMAX_YMID
            "xMinYMax" -> ParAlignment.XMIN_YMAX
            "xMidYMax" -> ParAlignment.XMID_YMAX
            "xMaxYMax" -> ParAlignment.XMAX_YMAX
            else -> return null
        }

    val meetOrSlice =
        if (index < tokens.size) {
            val token = tokens[index]
            index++
            when (token) {
                "meet" -> MeetOrSlice.MEET
                "slice" -> MeetOrSlice.SLICE
                else -> return null
            }
        } else {
            MeetOrSlice.MEET
        }

    // The grammar ends after <meetOrSlice>; trailing tokens invalidate.
    if (index != tokens.size) return null

    return PreserveAspectRatio(align, meetOrSlice)
}

/**
 * Result of parsing a `points` attribute: the [points] recovered and
 * whether the source list was [complete] — `false` when a non-numeric
 * token cut the scan short or a trailing odd coordinate was dropped,
 * so the caller can record a warning while still rendering the valid
 * prefix (matching resvg's error recovery).
 */
internal data class PointsParse(
    val points: List<Point>,
    val complete: Boolean,
)

/**
 * Parse the `points` attribute of `<polygon>`/`<polyline>`:
 * coordinates separated by whitespace and/or commas, paired in order.
 */
internal fun parseSvgPoints(raw: String): PointsParse {
    val tokens = raw.trim().split(LIST_SEPARATORS).filter { it.isNotEmpty() }
    val coords = mutableListOf<Float>()
    var complete = true
    for (token in tokens) {
        val value = token.toFloatOrNull()
        if (value == null) {
            complete = false
            break
        }
        coords.add(value)
    }
    if (complete && coords.size % 2 != 0) complete = false
    val points = List(coords.size / 2) { i -> Point(coords[2 * i], coords[2 * i + 1]) }
    return PointsParse(points, complete)
}

/**
 * Parse a presentation-attribute number that may carry a `px` suffix.
 *
 * Accepts a plain float (`"3"`, `"-1.5"`, `"0.25"`) or the same with a
 * trailing `px` (`"3px"`) — `px` is treated as a 1:1 user-unit alias.
 * Any other unit (`em`, `%`, `pt`, …) → `null`; the caller warns and
 * leaves the attribute unset.
 *
 * Distinct from [parseSvgFloat], which accepts bare numbers only and is
 * used for geometric coordinates (`cx`, `width`, …).
 *
 * @return the value in user units, or `null` if unparseable or an
 *   unsupported unit suffix is present.
 */
internal fun parseSvgNumber(raw: String): Float? {
    val trimmed = raw.trim()
    val s = if (trimmed.endsWith("px")) trimmed.dropLast(2) else trimmed
    // Strict: no whitespace between the number and a stripped suffix
    // (keeps behavior deterministic across JVM/JS float parsing).
    if (s != s.trim()) return null
    return s.toFloatOrNull()
}

/**
 * Parse an opacity-valued attribute (`fill-opacity`, `stroke-opacity`,
 * `opacity`) to a number clamped into `[0, 1]`.
 *
 * Accepts a plain number (`"0.5"`, `"1"`, `"2"`→clamped to `1`) **and** a
 * percentage (`"50%"`→`0.5`), per the CSS opacity grammar. `px` is **not**
 * accepted (opacity is unitless). Unparseable input (other units,
 * non-numeric) returns `null`; the caller warns and leaves the attribute
 * unset.
 *
 * @return the clamped opacity in `[0, 1]`, or `null` if unparseable.
 */
internal fun parseSvgOpacity(raw: String): Float? {
    val trimmed = raw.trim()
    val value: Float =
        if (trimmed.endsWith("%")) {
            val num = trimmed.dropLast(1).toFloatOrNull() ?: return null
            num / 100f
        } else {
            trimmed.toFloatOrNull() ?: return null
        }
    return value.coerceIn(0f, 1f)
}

/**
 * Parse a `stroke-dasharray` value into its dash lengths.
 *
 * Grammar: floats separated by commas and/or whitespace, each permitted a
 * `px` suffix (delegated to [parseSvgNumber]). Semantics, per the
 * minimal-bundle decision:
 * - `"none"` (and the empty/blank string) → an **empty list**, meaning the
 *   stroke is explicitly solid. This is a *valid* result, distinct from the
 *   `null` failure case.
 * - Any **negative** value, or any token that does not parse as a number,
 *   invalidates the **whole** list → `null` (caller warns; attribute stays
 *   unset, so the cascade/initial value applies).
 * - **Odd** counts are KEPT as authored; the list is doubled when the
 *   `ResolvedStroke` is built at resolve time, not here.
 * - An all-zero list is valid output; it is kept as authored.
 *
 * @return the parsed dash lengths (possibly empty for solid), or `null`
 *   when any element is negative or unparseable.
 */
internal fun parseSvgDashArray(raw: String): ImmutableList<Float>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.equals("none", ignoreCase = true)) {
        return persistentListOf()
    }
    val tokens = trimmed.split(LIST_SEPARATORS).filter { it.isNotEmpty() }
    val result = mutableListOf<Float>()
    for (token in tokens) {
        val v = parseSvgNumber(token) ?: return null
        if (v < 0f) return null
        result.add(v)
    }
    return result.toPersistentList()
}

/**
 * Parse a `stroke-linecap` keyword to [StrokeLineCap].
 *
 * Recognises `butt`, `round`, `square`, **case-sensitively** (SVG
 * presentation keywords are lowercase). Anything else → `null`; the caller
 * warns and leaves the attribute unset.
 */
internal fun parseSvgLineCap(raw: String): StrokeLineCap? =
    when (raw.trim()) {
        "butt" -> StrokeLineCap.Butt
        "round" -> StrokeLineCap.Round
        "square" -> StrokeLineCap.Square
        else -> null
    }

/**
 * Parse a `stroke-linejoin` keyword to [StrokeLineJoin].
 *
 * Recognises `miter`, `round`, `bevel`, **case-sensitively**. Anything
 * else → `null`; the caller warns and leaves the attribute unset.
 */
internal fun parseSvgLineJoin(raw: String): StrokeLineJoin? =
    when (raw.trim()) {
        "miter" -> StrokeLineJoin.Miter
        "round" -> StrokeLineJoin.Round
        "bevel" -> StrokeLineJoin.Bevel
        else -> null
    }

/**
 * Parse a `fill-rule` keyword to [FillRule].
 *
 * Recognises `nonzero`, `evenodd`, **case-sensitively**. Anything else →
 * `null`; the caller warns and leaves the attribute unset.
 */
internal fun parseSvgFillRule(raw: String): FillRule? =
    when (raw.trim()) {
        "nonzero" -> FillRule.NonZero
        "evenodd" -> FillRule.EvenOdd
        else -> null
    }

/**
 * Parse a `display` keyword to [Display].
 *
 * - `"none"` (case-insensitive) → [Display.None].
 * - Any other non-blank keyword → [Display.Inline] (permissive: unknown
 *   box-generating keywords render rather than disappear).
 * - Blank input → `null`; the caller leaves the attribute unset.
 */
internal fun parseSvgDisplay(raw: String): Display? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "none" -> Display.None
        else -> Display.Inline
    }
}

/**
 * Parse a `visibility` keyword to [Visibility].
 *
 * - `"visible"` → [Visibility.Visible].
 * - `"hidden"` or `"collapse"` → [Visibility.Hidden] (`collapse` behaves
 *   identically to `hidden` for non-row/column elements per the SVG spec).
 * - Blank input → `null`; the caller leaves the attribute unset so it
 *   inherits from the cascade.
 * - Any other unrecognised keyword → `null`; the caller warns and leaves
 *   the attribute unset.
 *
 * **Stricter than [parseSvgDisplay]:** unknown keywords return `null` here
 * (unset/inherit), whereas [parseSvgDisplay] maps unknown keywords to
 * [Display.Inline] (permissive). Silently promoting an unrecognised
 * visibility keyword to [Visibility.Visible] would incorrectly paint
 * elements the author intended to suppress.
 */
internal fun parseSvgVisibility(raw: String): Visibility? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "visible" -> Visibility.Visible
        "hidden", "collapse" -> Visibility.Hidden
        else -> null
    }
}

/**
 * Parse an `image-rendering` keyword to [ImageRendering].
 *
 * Keyword mapping per SVG2 / CSS Image Rendering (case-insensitive):
 * - `auto`, `optimizeQuality`, `smooth`, `high-quality` → [ImageRendering.Smooth]
 * - `optimizeSpeed`, `crisp-edges`, `pixelated` → [ImageRendering.Pixelated]
 * - blank or unrecognised → `null`; the caller leaves the attribute unset so
 *   it inherits from the cascade.
 */
internal fun parseSvgImageRendering(raw: String): ImageRendering? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "auto", "optimizequality", "smooth", "high-quality" -> ImageRendering.Smooth
        "optimizespeed", "crisp-edges", "pixelated" -> ImageRendering.Pixelated
        else -> null
    }
}

/**
 * Parse a `shape-rendering` keyword to [ShapeRendering].
 *
 * Keyword mapping per SVG2 / CSS Shape Rendering (case-insensitive):
 * - `auto`, `geometricPrecision` → [ShapeRendering.GeometricPrecision]
 * - `optimizeSpeed`, `crispEdges` → [ShapeRendering.CrispEdges]
 * - blank or unrecognised → `null`; the caller leaves the attribute unset so
 *   it inherits from the cascade.
 */
internal fun parseSvgShapeRendering(raw: String): ShapeRendering? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "auto", "geometricprecision" -> ShapeRendering.GeometricPrecision
        "optimizespeed", "crispedges" -> ShapeRendering.CrispEdges
        else -> null
    }
}

/**
 * Outcome of coercing a paint-valued attribute (`fill` / `stroke`).
 *
 * [paint] is `null` when the value did not parse at all (the caller warns
 * and leaves the attribute unset). [ignoredFallback] is `true` only on the
 * `url(#id) <fallback>` form: the [Paint.Ref] is produced from the `url()`
 * and the trailing fallback paint is parsed-and-discarded, so the caller
 * can emit a distinct "fallback ignored" warning while still keeping the
 * reference paint.
 */
internal data class PaintParse(
    val paint: Paint?,
    val ignoredFallback: Boolean = false,
)

// Matches `url(<ref>)<trailing>` where <ref> is the content inside the parentheses
// (anything except `)`) and <trailing> is everything after the closing `)`.
// No whitespace is tolerated inside `url(…)`: `url( #id )` will not match `#id`
// with `startsWith("#")` and will correctly return null for the unsupported form.
private val URL_PATTERN = Regex("^url\\((?<ref>[^)]+)\\)(?<trailing>.*)$")

/**
 * Parse a paint-valued attribute (`fill` / `stroke`) into a [PaintParse].
 *
 * Grammar (minimal bundle):
 * - `none` (case-insensitive) → [Paint.None].
 * - `currentColor` → [Paint.CurrentColor].
 * - `url(#id)` → [Paint.Ref] with the bare `id` (no `#`); a trailing
 *   fallback paint after the `url(...)` is parsed-and-ignored and signalled
 *   via [PaintParse.ignoredFallback] = `true`.
 * - otherwise any [Color.parse] form → [Paint.Solid] (or
 *   [Paint.CurrentColor] if [Color.parse] yields [Color.CurrentColor]).
 * - unparseable → [PaintParse] with `paint = null`.
 *
 * Whitespace inside `url(…)` is not tolerated: `url( #id )` does not match
 * and returns `paint = null`. Only `url(#id)` with a `#`-prefixed fragment
 * is accepted; bare ids (`url(id)`) also return `paint = null`.
 *
 * @return a [PaintParse]; never throws on bad input — failures surface as
 *   `paint = null`.
 */
internal fun parseSvgPaint(raw: String): PaintParse {
    val trimmed = raw.trim()
    if (trimmed.equals("none", ignoreCase = true)) return PaintParse(Paint.None)
    if (trimmed.startsWith("url(")) {
        val match = URL_PATTERN.matchEntire(trimmed) ?: return PaintParse(null)
        val ref = match.groups["ref"]?.value ?: return PaintParse(null)
        val trailing = match.groups["trailing"]?.value ?: ""
        if (!ref.startsWith("#")) return PaintParse(null)
        val id = ref.substring(1)
        val ignoredFallback = trailing.trim().isNotEmpty()
        return PaintParse(Paint.Ref(id), ignoredFallback)
    }
    return when (val color = parseSvgColor(trimmed)) {
        null -> PaintParse(null)
        Color.CurrentColor -> PaintParse(Paint.CurrentColor)
        is Color.Resolved -> PaintParse(Paint.Solid(color))
    }
}

/**
 * Parse the `clipPathUnits` attribute keyword. Case-sensitive per the
 * SVG enumeration. Returns `null` on anything else; the caller warns
 * and keeps the default ([ClipPathUnits.USER_SPACE_ON_USE]).
 */
internal fun parseSvgClipPathUnits(raw: String): ClipPathUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> ClipPathUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> ClipPathUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Outcome of parsing a `clip-path` property value.
 *
 * [Ref] carries the bare id from `url(#id)`; [None] is the explicit
 * `none` keyword (valid, no warning — same stored value as unset);
 * [Invalid] is anything else (CSS basic shapes like `circle(40%)` are
 * unsupported) — the caller warns and leaves the property unset.
 */
internal sealed interface ClipRefParse {
    data class Ref(
        val id: String,
    ) : ClipRefParse

    data object None : ClipRefParse

    data object Invalid : ClipRefParse
}

/**
 * Parse a `clip-path` property value: `url(#id)` or `none`. Reuses the
 * paint URL grammar's strictness: no whitespace inside `url(…)`, only
 * `#`-prefixed fragments. Trailing content after `url(...)` is
 * invalid (clip-path has no fallback form).
 */
internal fun parseSvgClipRef(raw: String): ClipRefParse {
    val trimmed = raw.trim()
    if (trimmed.equals("none", ignoreCase = true)) return ClipRefParse.None
    val match = URL_PATTERN.matchEntire(trimmed) ?: return ClipRefParse.Invalid
    val ref = match.groups["ref"]?.value ?: return ClipRefParse.Invalid
    val trailing = match.groups["trailing"]?.value ?: ""
    if (!ref.startsWith("#") || trailing.isNotBlank()) return ClipRefParse.Invalid
    return ClipRefParse.Ref(ref.substring(1))
}

/**
 * SVG `<length>` unit suffixes paired with their [LengthUnit], in
 * match order. Iterated by [parseSvgLength]; the first suffix that the
 * trimmed value ends with wins. A bare number (no suffix) is
 * [LengthUnit.USER].
 *
 * The order is load-bearing: matching is a first-`endsWith`-wins scan,
 * so do not reorder the entries or convert this to a `Map`. A `Map`
 * cannot express suffix matching (lookup is by key equality, not
 * suffix), and reordering changes which suffix wins for any value whose
 * tail matches more than one entry.
 */
private val LENGTH_UNITS: List<Pair<String, LengthUnit>> =
    listOf(
        "%" to LengthUnit.PERCENT,
        "px" to LengthUnit.PX,
        "pt" to LengthUnit.PT,
        "pc" to LengthUnit.PC,
        "mm" to LengthUnit.MM,
        "cm" to LengthUnit.CM,
        "in" to LengthUnit.IN,
        "em" to LengthUnit.EM,
        "ex" to LengthUnit.EX,
    )

/**
 * Parse an SVG `<length>` value: a number with an optional unit
 * suffix (`%`, `px`, `pt`, `pc`, `mm`, `cm`, `in`, `em`, `ex`). A bare
 * number is a user-space coordinate. Returns `null` on anything else.
 */
internal fun parseSvgLength(raw: String): Length? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    for ((suffix, unit) in LENGTH_UNITS) {
        if (trimmed.endsWith(suffix)) {
            val num = trimmed.dropLast(suffix.length).trim().toFloatOrNull() ?: return null
            return Length(num, unit)
        }
    }
    val num = trimmed.toFloatOrNull() ?: return null
    return Length(num, LengthUnit.USER)
}

/** Parse `gradientUnits`: the two spec keywords, else `null`. */
internal fun parseSvgGradientUnits(raw: String): GradientUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> GradientUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> GradientUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse `patternUnits`: the two spec keywords, else `null`. Mirrors
 * [parseSvgGradientUnits] but yields the pattern-specific [PatternUnits]
 * (the tile-box coordinate system; default objectBoundingBox).
 */
internal fun parseSvgPatternUnits(raw: String): PatternUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> PatternUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> PatternUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse `patternContentUnits`: the two spec keywords, else `null`. The
 * tile-CONTENT coordinate system (default userSpaceOnUse) — a separate
 * type from [PatternUnits] because their defaults differ.
 */
internal fun parseSvgPatternContentUnits(raw: String): PatternContentUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> PatternContentUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> PatternContentUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/** Parse `spreadMethod`: the three spec keywords, else `null`. */
internal fun parseSvgSpreadMethod(raw: String): SpreadMethod? =
    when (raw.trim()) {
        "pad" -> SpreadMethod.PAD
        "reflect" -> SpreadMethod.REFLECT
        "repeat" -> SpreadMethod.REPEAT
        else -> null
    }

/**
 * Parse `font-family`: the FIRST family of the comma-separated list,
 * quotes stripped. Falls back to `null` (the UA default face) when
 * the list is empty.
 */
internal fun parseSvgFontFamily(raw: String): String? =
    raw
        .split(',')
        .firstOrNull()
        ?.trim()
        ?.removeSurrounding("\"")
        ?.removeSurrounding("'")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

/**
 * Parse `font-size` to USER UNITS. Absolute units convert exactly;
 * relative units (em/ex/%) resolve against the INITIAL 16 — a
 * documented best-effort (true relative sizing needs the parent's
 * resolved size, which the parser does not track).
 */
internal fun parseSvgFontSize(raw: String): Float? {
    val keyword =
        when (raw.trim()) {
            // CSS absolute-size keywords, scaled from medium = 16.
            "xx-small" -> 16f * 3f / 5f

            "x-small" -> 16f * 3f / 4f

            "small" -> 16f * 8f / 9f

            "medium" -> 16f

            "large" -> 16f * 6f / 5f

            "x-large" -> 16f * 3f / 2f

            "xx-large" -> 16f * 2f

            else -> null
        }
    if (keyword != null) return keyword
    val length = parseSvgLength(raw) ?: return null
    return length
        .resolve(
            LengthContext(viewportRefLength = 16f, fontSize = 16f),
        ).takeIf { it > 0f }
}

/** Parse `font-weight`: 1-1000 numeric, `normal`, or `bold`; else null. */
internal fun parseSvgFontWeight(raw: String): Int? =
    when (val t = raw.trim()) {
        "normal" -> 400

        "bold" -> 700

        // bolder/lighter need the parent weight; approximate from normal.
        "bolder" -> 700

        "lighter" -> 300

        else -> t.toFloatOrNull()?.toInt()?.takeIf { it in 1..1000 }
    }

/** Parse `font-style`: `oblique` lowers to italic; else null. */
internal fun parseSvgFontStyle(raw: String): FontStyle? =
    when (raw.trim().substringBefore(' ')) {
        "normal" -> FontStyle.NORMAL
        "italic", "oblique" -> FontStyle.ITALIC
        else -> null
    }

/** Parse `text-anchor`: the three spec keywords, else null. */
internal fun parseSvgTextAnchor(raw: String): TextAnchor? =
    when (raw.trim()) {
        "start" -> TextAnchor.START
        "middle" -> TextAnchor.MIDDLE
        "end" -> TextAnchor.END
        else -> null
    }

/**
 * First number of a whitespace/comma-separated list — `<text>`/`<tspan>`
 * x/y/dx/dy accept LISTS (per-glyph positioning); v1 honours the first
 * value only.
 */
internal fun parseSvgFirstNumber(raw: String): Float? =
    raw
        .trim()
        .split(' ', ',', '\t', '\n')
        .firstOrNull { it.isNotEmpty() }
        ?.toFloatOrNull()
