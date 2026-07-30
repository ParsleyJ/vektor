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
import com.parsleyj.vektor.core.model.MarkerOrient
import com.parsleyj.vektor.core.model.MarkerUnits
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.AlignmentBaseline
import com.parsleyj.vektor.core.style.BaselineShift
import com.parsleyj.vektor.core.style.BasicShape
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.ClipEdge
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.ClipValue
import com.parsleyj.vektor.core.style.Direction
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.DominantBaseline
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.FontKerning
import com.parsleyj.vektor.core.style.FontStretch
import com.parsleyj.vektor.core.style.FontStyle
import com.parsleyj.vektor.core.style.FontVariant
import com.parsleyj.vektor.core.style.GeometryBox
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.Isolation
import com.parsleyj.vektor.core.style.Overflow
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.ShapeRadius
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.TextAnchor
import com.parsleyj.vektor.core.style.TextDecoration
import com.parsleyj.vektor.core.style.UnicodeBidi
import com.parsleyj.vektor.core.style.VectorEffect
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.WritingMode
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

// ---- number parsing: the tier map ------------------------------------------
// An attribute-level numeric value parses through exactly ONE of these, picked
// by the grammar the attribute accepts — do not add another float parser:
//   * parseSvgFloat   — bare `<number>`, no units (filter-primitive numerics).
//   * parseSvgNumber  — `<number>` with the `px` alias only (geometry
//                       presentation attributes).
//   * parseSvgLength  — full `<length>` with units (%/px/pt/pc/mm/cm/in/em/ex).
//   * parseSvgOpacity — `<alpha-value>`: number or percentage, clamped [0, 1].
// Character-STREAM microgrammars deliberately own their scanners locally and
// must not be routed through the helpers above: path data
// (PathDataParser.readNumber — packed forms like `1.5.5` split by grammar),
// transform lists (TransformParser.readNumber — charset run + validation),
// CSS filter-function tokens (CssFilterFunctions), and CSS color components
// (vektor-core's CssColorParser, which cannot depend on this module).

/**
 * Parse a bare `<number>` attribute value — no unit suffixes at all.
 *
 * Used for the unitless numeric attributes (filter-primitive scalars such as
 * `stdDeviation`, `surfaceScale`, `k1..k4`, light-source coordinates). For
 * the `px`-alias form use [parseSvgNumber]; for full units use
 * [parseSvgLength]. See the tier map above.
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
 * Distinct from [parseSvgFloat] (bare numbers only) and [parseSvgLength]
 * (full unit grammar) — see the tier map above [parseSvgFloat].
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
 * Parse a `vector-effect` keyword to [VectorEffect] (issue #226, PAI-12).
 *
 * Recognises the AndroidSVG-supported subset, **case-sensitively**:
 * `non-scaling-stroke` → [VectorEffect.NonScalingStroke], `none` →
 * [VectorEffect.None]. Every other keyword (including SVG2's out-of-scope
 * `non-scaling-size`/`non-rotation`/`fixed-position`) → `null`; the caller
 * warns and leaves the attribute unset. Mirrors [parseSvgFillRule].
 */
internal fun parseSvgVectorEffect(raw: String): VectorEffect? =
    when (raw.trim()) {
        "non-scaling-stroke" -> VectorEffect.NonScalingStroke
        "none" -> VectorEffect.None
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
 * Parse an `overflow` keyword to [Overflow].
 *
 * Keyword mapping (case-insensitive, SVG/CSS):
 * - `visible` → [Overflow.VISIBLE]
 * - `hidden` → [Overflow.HIDDEN]
 * - `scroll` → [Overflow.SCROLL]
 * - `auto` → [Overflow.AUTO]
 * - blank, `inherit`, or any unrecognised keyword → `null`; the caller leaves
 *   the attribute unset so the resolved boundary defaults it to [Overflow.HIDDEN]
 *   (the viewport clip).
 */
internal fun parseSvgOverflow(raw: String): Overflow? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "visible" -> Overflow.VISIBLE
        "hidden" -> Overflow.HIDDEN
        "scroll" -> Overflow.SCROLL
        "auto" -> Overflow.AUTO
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
 * and leaves the attribute unset). For the `url(#id) <fallback>` form the
 * trailing fallback is captured on [Paint.Ref.fallback] and honored at paint
 * resolution, so there is no separate signal here.
 */
internal data class PaintParse(
    val paint: Paint?,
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
 *   `<color>`/`none` fallback after the `url(...)` is captured on
 *   [Paint.Ref.fallback] and honored when the server paints nothing.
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
    // SVG 2 context paints (issue #186): sentinels resolved at the
    // shadow-tree boundary (marker/use expansion). Keywords are
    // case-sensitive per the SVG 2 <paint> grammar.
    if (trimmed == "context-fill") return PaintParse(Paint.ContextFill)
    if (trimmed == "context-stroke") return PaintParse(Paint.ContextStroke)
    if (trimmed.startsWith("url(")) {
        val match = URL_PATTERN.matchEntire(trimmed) ?: return PaintParse(null)
        val ref = match.groups["ref"]?.value ?: return PaintParse(null)
        val trailing = match.groups["trailing"]?.value ?: ""
        if (!ref.startsWith("#")) return PaintParse(null)
        val id = ref.substring(1)
        val fallbackText = trailing.trim()
        val fallback = if (fallbackText.isEmpty()) null else parseFallbackPaint(fallbackText)
        return PaintParse(Paint.Ref(id, fallback))
    }
    return when (val color = parseSvgColor(trimmed)) {
        null -> PaintParse(null)
        Color.CurrentColor -> PaintParse(Paint.CurrentColor)
        is Color.Resolved -> PaintParse(Paint.Solid(color))
    }
}

/**
 * Parse the `<color> | none` fallback that may trail a `url(#id)` paint reference
 * (SVG `<paint>` grammar). Returns [Paint.None] for `none`, [Paint.Solid] /
 * [Paint.CurrentColor] for a color, or `null` when the token is not a valid fallback
 * (in which case the reference simply carries no fallback).
 */
private fun parseFallbackPaint(text: String): Paint? {
    if (text.equals("none", ignoreCase = true)) return Paint.None
    return when (val color = parseSvgColor(text)) {
        null -> null
        Color.CurrentColor -> Paint.CurrentColor
        is Color.Resolved -> Paint.Solid(color)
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
 * Parse the `maskUnits` attribute keyword (the `<mask>` REGION coordinate
 * system). Case-sensitive per the SVG enumeration. Returns `null` on
 * anything else; the caller warns and keeps the default
 * ([MaskUnits.OBJECT_BOUNDING_BOX]).
 */
internal fun parseSvgMaskUnits(raw: String): MaskUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> MaskUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> MaskUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse the `maskContentUnits` attribute keyword (the `<mask>` CHILD
 * geometry coordinate system). Case-sensitive per the SVG enumeration.
 * Returns `null` on anything else; the caller warns and keeps the default
 * ([MaskContentUnits.USER_SPACE_ON_USE]).
 */
internal fun parseSvgMaskContentUnits(raw: String): MaskContentUnits? =
    when (raw.trim()) {
        "userSpaceOnUse" -> MaskContentUnits.USER_SPACE_ON_USE
        "objectBoundingBox" -> MaskContentUnits.OBJECT_BOUNDING_BOX
        else -> null
    }

/**
 * Parse the `mask-type` property keyword. Case-sensitive per the SVG
 * enumeration. Returns `null` on anything else; the caller warns and
 * leaves the property unset (resolving to [MaskType.LUMINANCE]).
 */
internal fun parseSvgMaskType(raw: String): MaskType? =
    when (raw.trim()) {
        "luminance" -> MaskType.LUMINANCE
        "alpha" -> MaskType.ALPHA
        else -> null
    }

/**
 * Parse the `markerUnits` attribute keyword (issue #185). Case-sensitive per the
 * SVG enumeration. Returns `null` on anything else; the caller warns and keeps
 * the default ([MarkerUnits.STROKE_WIDTH]). Mirrors [parseSvgMaskUnits].
 */
internal fun parseSvgMarkerUnits(raw: String): MarkerUnits? =
    when (raw.trim()) {
        "strokeWidth" -> MarkerUnits.STROKE_WIDTH
        "userSpaceOnUse" -> MarkerUnits.USER_SPACE_ON_USE
        else -> null
    }

/**
 * Parse the `orient` attribute of a `<marker>` (issue #185) into a [MarkerOrient].
 * Returns `null` only when the value cannot be interpreted at all; per SVG §11.6.2
 * the absent/unparseable lacuna is [MarkerOrient.Angle] of `0f`, applied by the
 * caller, NOT here.
 *
 * Dispatch: `"auto"` → [MarkerOrient.Auto]; `"auto-start-reverse"` →
 * [MarkerOrient.AutoStartReverse]; an `<angle>` (via [parseSvgAngle]) →
 * [MarkerOrient.Angle]; else `null`.
 */
internal fun parseSvgOrient(raw: String): MarkerOrient? {
    val trimmed = raw.trim()
    return when (trimmed) {
        "auto" -> {
            MarkerOrient.Auto
        }

        "auto-start-reverse" -> {
            MarkerOrient.AutoStartReverse
        }

        else -> {
            val deg = parseSvgAngle(trimmed) ?: return null
            MarkerOrient.Angle(deg)
        }
    }
}

/**
 * Parse an SVG `<angle>` value (issue #185) into a magnitude in DEGREES.
 *
 * Accepts the four CSS angle units (case-insensitive suffix):
 * - bare number or `deg` suffix → value as-is (already in degrees)
 * - `rad` → value × 180/π
 * - `grad` → value × 0.9 (400 grad = 360°)
 * - `turn` → value × 360
 *
 * Returns `null` when the numeric part is missing or non-numeric, or the unit
 * suffix is not one of the above. Sign is preserved.
 */
internal fun parseSvgAngle(raw: String): Float? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val (numStr, unit) = splitAngleUnit(trimmed)
    val num = numStr.toFloatOrNull() ?: return null
    return when (unit.lowercase()) {
        "", "deg" -> num
        "rad" -> (num * 180.0 / kotlin.math.PI).toFloat()
        "grad" -> num * 0.9f
        "turn" -> num * 360f
        else -> null
    }
}

/**
 * Split a trimmed angle string into its numeric prefix and unit suffix.
 *
 * Scans backwards from the end of [s] consuming ASCII letters to find the
 * unit suffix; the remainder is the numeric part. A string with no trailing
 * letters returns the whole string as the numeric part with an empty unit.
 */
private fun splitAngleUnit(s: String): Pair<String, String> {
    var unitStart = s.length
    while (unitStart > 0 && s[unitStart - 1].isLetter()) {
        unitStart--
    }
    return s.substring(0, unitStart) to s.substring(unitStart)
}

/**
 * Outcome of parsing a `clip-path` property value via the `url(#ref)`
 * grammar. CSS basic shapes (`circle(...)`, `ellipse(...)`, etc.) are
 * handled upstream by the `isBasicShapeClip` branch in
 * [StyleAttributeReader] before this parser is reached.
 *
 * [Ref] carries the bare id from `url(#id)`; [None] is the explicit
 * `none` keyword (valid, no warning — same stored value as unset);
 * [Invalid] is anything not matched by the above — the caller warns and
 * leaves the property unset.
 */
internal sealed interface ClipRefParse {
    data class Ref(
        val id: String,
    ) : ClipRefParse

    data object None : ClipRefParse

    data object Invalid : ClipRefParse
}

/**
 * The CSS `<basic-shape>` function names valid in `clip-path`
 * (`circle()`, `ellipse()`, `inset()`, `polygon()`, `path()`). A
 * `clip-path` value whose trimmed form starts with one of these (before
 * the `(`) is routed to [parseSvgBasicShapeClip] rather than the
 * `url(#ref)` grammar.
 */
private val BASIC_SHAPE_CLIP_FUNCTIONS: List<String> =
    listOf("circle", "ellipse", "inset", "polygon", "path")

/**
 * Whether [raw] is a CSS `<basic-shape>` function value (`circle(...)`,
 * `ellipse(...)`, `inset(...)`, `polygon(...)`, `path(...)`) as opposed
 * to a `url(#ref)` / `none` clip-path. Matches the function token up to
 * the first `(`; the body is parsed (or stubbed) by
 * [parseSvgBasicShapeClip].
 */
internal fun isBasicShapeClip(raw: String): Boolean {
    val trimmed = raw.trim()
    val paren = trimmed.indexOf('(')
    if (paren <= 0) return false
    val fn = trimmed.substring(0, paren).trim().lowercase()
    return fn in BASIC_SHAPE_CLIP_FUNCTIONS
}

/**
 * Parse a CSS `<basic-shape>` `clip-path` value
 * (`circle()`/`ellipse()`/`inset()`/`polygon()`/`path()`, with an
 * optional trailing `<geometry-box>`) into a [ClipPathValue.Shape].
 *
 * Returns `null` on any parse failure so the caller can warn and leave
 * the property unset.
 */
internal fun parseSvgBasicShapeClip(raw: String): ClipPathValue? {
    val trimmed = raw.trim()
    val parenOpen = trimmed.indexOf('(')
    if (parenOpen <= 0) return null
    val parenClose = trimmed.lastIndexOf(')')
    if (parenClose <= parenOpen) return null

    val fn = trimmed.substring(0, parenOpen).trim().lowercase()
    val body = trimmed.substring(parenOpen + 1, parenClose).trim()
    val after = trimmed.substring(parenClose + 1).trim()

    val referenceBox = parseGeometryBox(after)

    val shape =
        when (fn) {
            "circle" -> parseBasicShapeCircle(body)
            "ellipse" -> parseBasicShapeEllipse(body)
            "inset" -> parseBasicShapeInset(body)
            "polygon" -> parseBasicShapePolygon(body)
            "path" -> parseBasicShapePath(body)
            else -> null
        } ?: return null

    return ClipPathValue.Shape(shape, referenceBox ?: GeometryBox.BorderBox)
}

/** Parse an optional trailing `<geometry-box>` keyword; `null` if absent or unrecognised. */
private fun parseGeometryBox(after: String): GeometryBox? =
    when (after.trim().lowercase()) {
        "border-box" -> GeometryBox.BorderBox
        "fill-box" -> GeometryBox.FillBox
        "stroke-box" -> GeometryBox.StrokeBox
        "view-box" -> GeometryBox.ViewBox
        "" -> null
        else -> null
    }

/**
 * Parse `circle( <radius>? (at <cx> <cy>)? )`.
 * Radius: length | `%` | `closest-side` | `farthest-side`; defaults to ClosestSide.
 * `at` position defaults to 50% 50%.
 *
 * Accepted forms: `circle()`, `circle(at <cx> <cy>)`,
 * `circle(<radius> at <cx> <cy>)`.
 * A radius without `at` (e.g. `circle(40%)`) is not accepted; return null.
 */
private fun parseBasicShapeCircle(body: String): BasicShape.Circle? {
    val tokens = tokeniseShapeArgs(body)
    val atIdx = tokens.indexOfFirst { it.equals("at", ignoreCase = true) }
    val radius: ShapeRadius
    var idx: Int
    when {
        tokens.isEmpty() -> {
            // circle() — all defaults
            radius = ShapeRadius.ClosestSide
            idx = 0
        }

        atIdx == 0 -> {
            // circle(at <cx> <cy>) — default radius, explicit position
            radius = ShapeRadius.ClosestSide
            idx = 1
        }

        atIdx > 0 -> {
            // circle(<radius> at <cx> <cy>)
            radius = parseShapeRadius(tokens[0]) ?: return null
            if (atIdx != 1) return null // unexpected tokens before "at"
            idx = atIdx + 1
        }

        else -> {
            // No "at" and non-empty body — unsupported form (e.g. circle(40%))
            return null
        }
    }
    val cx: Length
    val cy: Length
    if (idx < tokens.size) {
        if (tokens.size - idx < 2) return null
        cx = parseSvgLength(tokens[idx++]) ?: return null
        cy = parseSvgLength(tokens[idx++]) ?: return null
    } else {
        cx = Length(50f, LengthUnit.PERCENT)
        cy = Length(50f, LengthUnit.PERCENT)
    }
    if (idx != tokens.size) return null
    return BasicShape.Circle(radius, cx, cy)
}

/**
 * Parse `ellipse( (<rx> <ry>)? (at <cx> <cy>)? )`.
 * Defaults: rx/ry = ClosestSide; cx/cy = 50% 50%.
 */
private fun parseBasicShapeEllipse(body: String): BasicShape.Ellipse? {
    val tokens = tokeniseShapeArgs(body)
    val atIdx = tokens.indexOfFirst { it.equals("at", ignoreCase = true) }
    val rx: ShapeRadius
    val ry: ShapeRadius
    val cx: Length
    val cy: Length
    if (atIdx < 0) {
        when (tokens.size) {
            0 -> {
                rx = ShapeRadius.ClosestSide
                ry = ShapeRadius.ClosestSide
                cx = Length(50f, LengthUnit.PERCENT)
                cy = Length(50f, LengthUnit.PERCENT)
            }

            2 -> {
                rx = parseShapeRadius(tokens[0]) ?: return null
                ry = parseShapeRadius(tokens[1]) ?: return null
                cx = Length(50f, LengthUnit.PERCENT)
                cy = Length(50f, LengthUnit.PERCENT)
            }

            else -> {
                return null
            }
        }
    } else {
        val radialPart = tokens.subList(0, atIdx)
        val positionPart = tokens.subList(atIdx + 1, tokens.size)
        when (radialPart.size) {
            0 -> {
                rx = ShapeRadius.ClosestSide
                ry = ShapeRadius.ClosestSide
            }

            2 -> {
                rx = parseShapeRadius(radialPart[0]) ?: return null
                ry = parseShapeRadius(radialPart[1]) ?: return null
            }

            else -> {
                return null
            }
        }
        if (positionPart.size != 2) return null
        cx = parseSvgLength(positionPart[0]) ?: return null
        cy = parseSvgLength(positionPart[1]) ?: return null
    }
    return BasicShape.Ellipse(rx, ry, cx, cy)
}

/**
 * Parse `inset( <t> <r>? <b>? <l>? (round <rx> <ry>?)? )`.
 * 1-4 edge shorthand expansion; optional `round <rx> [<ry>]`.
 */
private fun parseBasicShapeInset(body: String): BasicShape.Inset? {
    val tokens = tokeniseShapeArgs(body)
    val roundIdx = tokens.indexOfFirst { it.equals("round", ignoreCase = true) }
    val edgeTokens = if (roundIdx < 0) tokens else tokens.subList(0, roundIdx)
    val roundTokens = if (roundIdx < 0) emptyList() else tokens.subList(roundIdx + 1, tokens.size)

    if (edgeTokens.isEmpty() || edgeTokens.size > 4) return null
    val lengths = edgeTokens.map { parseSvgLength(it) ?: return null }
    val top = lengths[0]
    val right = if (lengths.size > 1) lengths[1] else top
    val bottom = if (lengths.size > 2) lengths[2] else top
    val left = if (lengths.size > 3) lengths[3] else right

    val rx: Length
    val ry: Length
    when (roundTokens.size) {
        0 -> {
            rx = Length(0f, LengthUnit.USER)
            ry = Length(0f, LengthUnit.USER)
        }

        1 -> {
            rx = parseSvgLength(roundTokens[0]) ?: return null
            ry = rx
        }

        2 -> {
            rx = parseSvgLength(roundTokens[0]) ?: return null
            ry = parseSvgLength(roundTokens[1]) ?: return null
        }

        else -> {
            return null
        }
    }
    return BasicShape.Inset(top, right, bottom, left, rx, ry)
}

/**
 * Parse `polygon( (<fill-rule>)? x1 y1, x2 y2, … )`.
 * Optional leading `nonzero`/`evenodd`; defaults NonZero.
 * Points are comma-separated pairs.
 */
private fun parseBasicShapePolygon(body: String): BasicShape.Polygon? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return null

    var rule = FillRule.NonZero
    var rest = trimmed
    val lcTrimmed = trimmed.lowercase()
    if (lcTrimmed.startsWith("evenodd")) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring("evenodd".length)
                .trimStart()
                .removePrefix(",")
                .trimStart()
    } else if (lcTrimmed.startsWith("nonzero")) {
        rest =
            trimmed
                .substring("nonzero".length)
                .trimStart()
                .removePrefix(",")
                .trimStart()
    }

    if (rest.isEmpty()) return null
    val pointPairs = rest.split(",")
    val points = mutableListOf<Pair<Length, Length>>()
    for (pair in pointPairs) {
        val parts = pair.trim().split(LIST_SEPARATORS_WS).filter { it.isNotEmpty() }
        if (parts.size != 2) return null
        val x = parseSvgLength(parts[0]) ?: return null
        val y = parseSvgLength(parts[1]) ?: return null
        points.add(x to y)
    }
    if (points.isEmpty()) return null
    return BasicShape.Polygon(rule, points.toPersistentList())
}

/**
 * Parse `path( (<fill-rule>,)? "<d>" )`.
 * Optional leading `nonzero`/`evenodd` followed by comma and quoted d-string.
 */
private fun parseBasicShapePath(body: String): BasicShape.Path? {
    val trimmed = body.trim()
    if (trimmed.isEmpty()) return null

    var rule = FillRule.NonZero
    var rest = trimmed
    val lcTrimmed = trimmed.lowercase()
    if (lcTrimmed.startsWith("evenodd")) {
        rule = FillRule.EvenOdd
        rest =
            trimmed
                .substring("evenodd".length)
                .trim()
                .removePrefix(",")
                .trim()
    } else if (lcTrimmed.startsWith("nonzero")) {
        rest =
            trimmed
                .substring("nonzero".length)
                .trim()
                .removePrefix(",")
                .trim()
    }

    // The d-string must be quoted (single or double quotes)
    val dStr =
        rest.removeSurrounding("'").let {
            if (it != rest) it else rest.removeSurrounding("\"")
        }
    if (dStr == rest && (rest.startsWith("'") || rest.startsWith("\""))) return null
    if (dStr == rest) return null // No quotes found

    val parsed = parseSvgPathData(dStr)
    if (parsed.data.commands.isEmpty()) return null
    return BasicShape.Path(rule, parsed.data)
}

/** Parse a `<shape-radius>`: `closest-side`, `farthest-side`, or a `<length>`. */
private fun parseShapeRadius(token: String): ShapeRadius? =
    when (token.trim().lowercase()) {
        "closest-side" -> {
            ShapeRadius.ClosestSide
        }

        "farthest-side" -> {
            ShapeRadius.FarthestSide
        }

        else -> {
            val len = parseSvgLength(token) ?: return null
            ShapeRadius.Fixed(len)
        }
    }

/**
 * Split a shape function body into whitespace-separated tokens,
 * preserving commas as token separators but NOT as separate tokens
 * (commas are treated as whitespace between coordinate pairs for
 * everything except polygon, which handles its own comma splitting).
 */
private val LIST_SEPARATORS_WS = Regex("[\\s]+")

private fun tokeniseShapeArgs(body: String): List<String> = body.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }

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
 * Parse the deprecated `clip` property value (`auto` or
 * `rect(top, right, bottom, left)`) into a [ClipValue], or `null` on a
 * parse failure so the caller can warn and leave the property unset.
 *
 * The `rect(...)` body accepts comma- or whitespace-separated edges, each
 * of which is `auto` or an SVG `<length>`.
 *
 * Note: `none` is accepted as a lenient synonym for `auto` (not strict CSS grammar).
 */
internal fun parseSvgClip(raw: String): ClipValue? {
    val trimmed = raw.trim().lowercase()
    if (trimmed == "auto" || trimmed == "none") return ClipValue.Auto
    if (!trimmed.startsWith("rect(") || !trimmed.endsWith(")")) return null
    val body = trimmed.substring("rect(".length, trimmed.length - 1).trim()
    val tokens = body.split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
    if (tokens.size != 4) return null
    val edges = tokens.map { parseSvgClipEdge(it) ?: return null }
    return ClipValue.Rect(top = edges[0], right = edges[1], bottom = edges[2], left = edges[3])
}

private fun parseSvgClipEdge(token: String): ClipEdge? =
    if (token == "auto") {
        ClipEdge.Auto
    } else {
        parseSvgLength(token)?.let { ClipEdge.Offset(it) }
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
 *
 * The widest tier of the number parsers — see the tier map above
 * [parseSvgFloat]; use the narrower [parseSvgNumber] / [parseSvgFloat]
 * when the attribute's grammar does not admit units.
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

/**
 * Parse a `font-stretch` attribute/property value into a [FontStretch].
 *
 * Grammar (CSS Fonts Level 4, case-insensitive keywords):
 * `normal | ultra-condensed | extra-condensed | condensed | semi-condensed |
 * semi-expanded | expanded | extra-expanded | ultra-expanded | <percentage>`.
 *
 * - `normal` → [FontStretch.Normal].
 * - Each named width keyword → its matching [FontStretch] singleton.
 * - A value ending with `%` → [FontStretch.Percentage] with
 *   `fraction = numericPart / 100` (e.g. `"50%"` → `Percentage(0.5f)`); a
 *   negative percentage is invalid per CSS → `null`.
 * - `inherit` → `null` (unset; handled by the style-property plumbing, no
 *   special inherit path).
 * - Blank or unrecognised input → `null`; the caller leaves the attribute
 *   unset so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontStretch], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontStretch(raw: String): FontStretch? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.endsWith("%")) {
        val pct = trimmed.dropLast(1).toFloatOrNull() ?: return null
        if (!pct.isFinite() || pct < 0f) return null
        return FontStretch.Percentage(fraction = pct / 100f)
    }
    return when (trimmed.lowercase()) {
        "normal" -> FontStretch.Normal
        "ultra-condensed" -> FontStretch.UltraCondensed
        "extra-condensed" -> FontStretch.ExtraCondensed
        "condensed" -> FontStretch.Condensed
        "semi-condensed" -> FontStretch.SemiCondensed
        "semi-expanded" -> FontStretch.SemiExpanded
        "expanded" -> FontStretch.Expanded
        "extra-expanded" -> FontStretch.ExtraExpanded
        "ultra-expanded" -> FontStretch.UltraExpanded
        else -> null
    }
}

/**
 * Parse a `font-variant` attribute/property value into a [FontVariant].
 *
 * Grammar (supported subset, case-insensitive): `normal | small-caps`.
 *
 * - `normal` → [FontVariant.NORMAL].
 * - `small-caps` → [FontVariant.SMALL_CAPS].
 * - `inherit` → `null` (unset).
 * - Blank or any other keyword → `null`; the caller leaves the attribute unset
 *   so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontVariant], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontVariant(raw: String): FontVariant? =
    when (raw.trim().lowercase()) {
        "normal" -> FontVariant.NORMAL
        "small-caps" -> FontVariant.SMALL_CAPS
        else -> null
    }

/**
 * Parse a `paint-order` attribute/property value into an ordered list of
 * [PaintOrderSlot] (a 3-permutation of fill, stroke, markers).
 *
 * Grammar (CSS / SVG2, case-insensitive, whitespace-separated):
 * `normal | [ fill || stroke || markers ]`.
 *
 * - `normal` → the canonical order `FILL, STROKE, MARKERS`.
 * - A SUBSET of slots (e.g. `stroke`, `stroke fill`) → the listed slots in the
 *   given order, then the remaining canonical slots appended in canonical order
 *   (`stroke` → `STROKE, FILL, MARKERS`).
 * - A duplicate slot (e.g. `fill fill`) → `null` (invalid).
 * - An unknown keyword (anything other than `fill`/`stroke`/`markers`/`normal`)
 *   → `null` (invalid).
 * - `inherit` / blank → `null` (unset); the caller leaves the property unset so
 *   the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The completed canonical ordering, or `null` on unset/duplicate/unknown input.
 */
internal fun parseSvgPaintOrder(raw: String): ImmutableList<PaintOrderSlot>? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val lower = trimmed.lowercase()
    if (lower == "normal") return CANONICAL_PAINT_ORDER
    if (lower == "inherit") return null
    val tokens = lower.split(Regex("\\s+")).filter { it.isNotEmpty() }
    val slots = mutableListOf<PaintOrderSlot>()
    // Only three valid keywords exist, so the unknown-token and duplicate guards
    // below transitively cap the result at exactly three distinct slots: a 4th
    // token is necessarily either a duplicate or unknown and rejects the whole list.
    for (token in tokens) {
        val slot = paintOrderTokenToSlot(token) ?: return null
        if (slot in slots) return null // duplicate
        slots.add(slot)
    }
    // Append missing canonical slots in FILL, STROKE, MARKERS order.
    for (canonical in CANONICAL_PAINT_ORDER) {
        if (canonical !in slots) slots.add(canonical)
    }
    return slots.toPersistentList()
}

/** Canonical `paint-order` initial value: fill, stroke, markers. */
private val CANONICAL_PAINT_ORDER: ImmutableList<PaintOrderSlot> =
    persistentListOf(PaintOrderSlot.FILL, PaintOrderSlot.STROKE, PaintOrderSlot.MARKERS)

/** Map a lowercase paint-order token to its [PaintOrderSlot], or `null` for unknown tokens. */
private fun paintOrderTokenToSlot(token: String): PaintOrderSlot? =
    when (token) {
        "fill" -> PaintOrderSlot.FILL
        "stroke" -> PaintOrderSlot.STROKE
        "markers" -> PaintOrderSlot.MARKERS
        else -> null
    }

/**
 * Parse a `font-kerning` attribute/property value into a [FontKerning].
 *
 * Grammar (CSS Fonts, case-insensitive): `auto | normal | none`.
 *
 * - `auto` → [FontKerning.AUTO].
 * - `normal` → [FontKerning.NORMAL].
 * - `none` → [FontKerning.NONE].
 * - `inherit` → `null` (unset).
 * - Blank or any other keyword → `null`; the caller leaves the attribute unset
 *   so the cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [FontKerning], or `null` on `inherit`/blank/unrecognised input.
 */
internal fun parseSvgFontKerning(raw: String): FontKerning? =
    when (raw.trim().lowercase()) {
        "auto" -> FontKerning.AUTO
        "normal" -> FontKerning.NORMAL
        "none" -> FontKerning.NONE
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

/** Valid `text-decoration` keyword tokens (including vestigial `blink`). */
private val TEXT_DECORATION_KEYWORDS = listOf("underline", "overline", "line-through", "none", "blink")

/**
 * Parse a `text-decoration` attribute value into a [TextDecoration].
 *
 * Accepts a space-separated list of the keywords `underline`, `overline`,
 * `line-through`, `none`, and `blink` (case-insensitive). Sets the
 * corresponding boolean(s) on [TextDecoration]; the three line flags
 * compose — any combination is valid. `none` contributes no bits.
 * Returns `null` on blank input or input that contains none of the
 * recognised keywords even as substrings; the caller leaves the attribute
 * unset so the cascade supplies the value.
 *
 * **Gotcha — comma separation and concatenated tokens:** comma is NOT a valid
 * separator per the SVG spec. A token such as `"underline,overline"` or
 * `"underlineoverline"` is not itself a valid keyword; if the raw input
 * contains a recognised keyword anywhere as a substring, this function
 * returns [TextDecoration.NONE] instead of `null` (the "attempted but
 * malformed" signal). If no recognised keyword appears even as a substring,
 * `null` is returned (completely unrelated value — caller warns).
 *
 * **Gotcha — `blink`:** the CSS2 vestigial `blink` keyword is
 * parsed-and-silently-ignored. It contributes no bits; the remaining
 * valid keywords on the same value still take effect.
 *
 * @return the parsed [TextDecoration], or `null` on blank/unrecognised input.
 */
internal fun parseSvgTextDecoration(raw: String): TextDecoration? {
    val s = raw.trim().lowercase()
    if (s.isEmpty()) return null

    val hasKnownKeyword = TEXT_DECORATION_KEYWORDS.any { s.contains(it) }

    val tokens = s.split(Regex("\\s+")).filter { it.isNotEmpty() }
    var underline = false
    var overline = false
    var lineThrough = false

    for (token in tokens) {
        when (token) {
            "underline" -> underline = true
            "overline" -> overline = true
            "line-through" -> lineThrough = true
            "none" -> Unit
            "blink" -> Unit
            else -> return if (hasKnownKeyword) TextDecoration.NONE else null
        }
    }

    return TextDecoration(underline = underline, overline = overline, lineThrough = lineThrough)
}

/**
 * Parse a `letter-spacing` attribute or property value into a user-unit scalar
 * (SVG §10.10 / CSS Text Level 3 `letter-spacing`).
 *
 * Grammar: `normal | <length>`. `normal` lowers to `0f`; a `<length>` is
 * resolved to user units at parse time via [parseSvgLength] with a fixed
 * 16-unit [LengthContext] (the same best-effort basis as [parseSvgFontSize] —
 * a correct `em`/`%` resolution needs the parent's computed font size, which
 * the parser does not track).
 *
 * Negative values are valid per the SVG spec and are NOT clamped — negative
 * letter-spacing tightens inter-character gaps.
 *
 * Returns `null` on blank or unrecognised input so the caller leaves the
 * attribute unset and the cascade supplies the value.
 *
 * **Gotcha — `%` resolution:** a percentage is resolved against the fixed 16-unit
 * base, NOT the element's computed font size. Results diverge from a
 * spec-compliant renderer (e.g. resvg) when `%` is used with a non-default font size.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The spacing in user units (`0f` for `normal`), or `null` on
 *   blank/unrecognised input.
 */
internal fun parseSvgLetterSpacing(raw: String): Float? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.equals("normal", ignoreCase = true)) return 0f
    val length = parseSvgLength(trimmed) ?: return null
    return length.resolve(LengthContext(viewportRefLength = 16f, fontSize = 16f))
}

/**
 * Parse a `word-spacing` attribute or property value into a user-unit scalar
 * (SVG §10.10 / CSS Text Level 3 `word-spacing`).
 *
 * Grammar: `normal | <length>`. `normal` lowers to `0f`; a `<length>` is
 * resolved to user units at parse time via [parseSvgLength] with a fixed
 * 16-unit [LengthContext] (the same best-effort basis as [parseSvgLetterSpacing]
 * / [parseSvgFontSize] — a correct `em`/`%` resolution needs the parent's
 * computed font size, which the parser does not track).
 *
 * Negative values are valid per the SVG spec and are NOT clamped — negative
 * word-spacing tightens the gaps at space characters.
 *
 * Returns `null` on blank or unrecognised input so the caller leaves the
 * attribute unset and the cascade supplies the value.
 *
 * **Gotcha — `%` resolution:** a percentage is resolved against the fixed 16-unit
 * base, NOT the element's computed font size. Results diverge from a
 * spec-compliant renderer (e.g. resvg) when `%` is used with a non-default font size.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The spacing in user units (`0f` for `normal`), or `null` on
 *   blank/unrecognised input.
 */
internal fun parseSvgWordSpacing(raw: String): Float? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.equals("normal", ignoreCase = true)) return 0f
    val length = parseSvgLength(trimmed) ?: return null
    return length.resolve(LengthContext(viewportRefLength = 16f, fontSize = 16f))
}

/**
 * Parse a `baseline-shift` attribute/property value into a [BaselineShift].
 *
 * Grammar: `baseline | sub | super | <percentage> | <length>` (case-insensitive
 * for the keywords).
 *
 * - `baseline` → [BaselineShift.Baseline].
 * - `sub` → [BaselineShift.Sub].
 * - `super` → [BaselineShift.Super].
 * - A value ending with `%` → [BaselineShift.Percentage] with
 *   `fraction = numericPart / 100` (e.g. `"50%"` → `Percentage(0.5f)`,
 *   `"-25%"` → `Percentage(-0.25f)`). Resolution against the element's
 *   font-size is deferred to layout time.
 * - Any other non-empty token → [BaselineShift.Length] resolved to user units
 *   via [parseSvgLength] at a fixed 16-unit [LengthContext] (same best-effort
 *   basis as [parseSvgFontSize]: unitless values and absolute units resolve
 *   correctly; `em`-suffixed lengths diverge when the font size is not 16 —
 *   known limitation).
 * - `inherit` → `null`. `baseline-shift` is NOT inherited; explicit `inherit`
 *   on a non-inherited property is treated as unset — there is no
 *   special inherit path in the style-property plumbing. This is why
 *   `inheritance-3.svg` is skipped in the test suite.
 * - Unrecognised input → `null`; the caller leaves the attribute unset so the
 *   cascade/initial value applies.
 *
 * @param raw The raw attribute/property string as it appears in the SVG source.
 * @return The parsed [BaselineShift], or `null` on `inherit` or unrecognised input.
 */
internal fun parseSvgBaselineShift(raw: String): BaselineShift? {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase()
    return when (lower) {
        "baseline" -> {
            BaselineShift.Baseline
        }

        "sub" -> {
            BaselineShift.Sub
        }

        "super" -> {
            BaselineShift.Super
        }

        "inherit" -> {
            null
        }

        else -> {
            if (lower.endsWith("%")) {
                val num = lower.dropLast(1).toFloatOrNull() ?: return null
                BaselineShift.Percentage(num / 100f)
            } else {
                val length = parseSvgLength(trimmed) ?: return null
                BaselineShift.Length(length.resolve(LengthContext(viewportRefLength = 16f, fontSize = 16f)))
            }
        }
    }
}

/**
 * First number of a whitespace/comma-separated list — `<text>`/`<tspan>`
 * x/y/dx/dy accept LISTS (per-glyph positioning); the parser honours the first
 * value only.
 */
internal fun parseSvgFirstNumber(raw: String): Float? =
    raw
        .trim()
        .split(' ', ',', '\t', '\n')
        .firstOrNull { it.isNotEmpty() }
        ?.toFloatOrNull()

/**
 * Parse a `writing-mode` keyword (issue #205): the CSS values plus the
 * SVG 1.1 legacy aliases (`lr`/`lr-tb`/`rl`/`rl-tb` are horizontal —
 * inline direction is the separate `direction` property; `tb`/`tb-rl`
 * alias `vertical-rl`). Unknown keywords return `null` (initial applies).
 */
internal fun parseSvgWritingMode(raw: String): WritingMode? =
    when (raw.trim()) {
        "horizontal-tb", "lr", "lr-tb", "rl", "rl-tb" -> WritingMode.HORIZONTAL_TB
        "vertical-rl", "tb", "tb-rl" -> WritingMode.VERTICAL_RL
        "vertical-lr" -> WritingMode.VERTICAL_LR
        else -> null
    }

/**
 * Parse a `dominant-baseline` keyword (issue #195). Returns `null` on
 * unknown keywords (the cascade/initial value applies).
 */
internal fun parseSvgDominantBaseline(raw: String): DominantBaseline? =
    when (raw.trim()) {
        "auto" -> DominantBaseline.AUTO
        "use-script" -> DominantBaseline.USE_SCRIPT
        "no-change" -> DominantBaseline.NO_CHANGE
        "reset-size" -> DominantBaseline.RESET_SIZE
        "ideographic" -> DominantBaseline.IDEOGRAPHIC
        "alphabetic" -> DominantBaseline.ALPHABETIC
        "hanging" -> DominantBaseline.HANGING
        "mathematical" -> DominantBaseline.MATHEMATICAL
        "central" -> DominantBaseline.CENTRAL
        "middle" -> DominantBaseline.MIDDLE
        "text-before-edge", "text-top" -> DominantBaseline.TEXT_BEFORE_EDGE
        "text-after-edge", "text-bottom" -> DominantBaseline.TEXT_AFTER_EDGE
        else -> null
    }

/**
 * Parse an `alignment-baseline` keyword (issue #195). Returns `null` on
 * unknown keywords (the initial value applies).
 */
internal fun parseSvgAlignmentBaseline(raw: String): AlignmentBaseline? =
    when (raw.trim()) {
        "baseline" -> AlignmentBaseline.BASELINE
        "before-edge" -> AlignmentBaseline.BEFORE_EDGE
        "text-before-edge", "text-top" -> AlignmentBaseline.TEXT_BEFORE_EDGE
        "middle" -> AlignmentBaseline.MIDDLE
        "central" -> AlignmentBaseline.CENTRAL
        "after-edge" -> AlignmentBaseline.AFTER_EDGE
        "text-after-edge", "text-bottom" -> AlignmentBaseline.TEXT_AFTER_EDGE
        "ideographic" -> AlignmentBaseline.IDEOGRAPHIC
        "alphabetic" -> AlignmentBaseline.ALPHABETIC
        "hanging" -> AlignmentBaseline.HANGING
        "mathematical" -> AlignmentBaseline.MATHEMATICAL
        else -> null
    }

/**
 * Full whitespace/comma-separated number list — `<text>`/`<tspan>`
 * `x`/`y`/`dx`/`dy`/`rotate` per-character lists (issue #201). Parsing stops
 * at the first unparseable token (best-effort prefix, mirroring SVG's
 * error-recovery for list attributes); an empty/blank attribute yields an
 * empty list. The first entry always agrees with [parseSvgFirstNumber].
 */
internal fun parseSvgNumberList(raw: String): List<Float> {
    val out = mutableListOf<Float>()
    for (token in raw.trim().split(' ', ',', '\t', '\n')) {
        if (token.isEmpty()) continue
        out += token.toFloatOrNull() ?: break
    }
    return out
}

/**
 * Parse a `mix-blend-mode` keyword to [BlendMode].
 *
 * `mix-blend-mode` is **CSS-only** — it reaches this coercer solely via the
 * `style=""`/CSS surface (the presentation-attribute loop skips it; see the
 * `cssOnly` handler registration in `StyleAttributeReader`).
 *
 * Intended grammar (GREEN #181): one of the 16 CSS keywords, case-insensitive —
 * `normal | multiply | screen | overlay | darken | lighten | color-dodge |
 * color-burn | hard-light | soft-light | difference | exclusion | hue |
 * saturation | color | luminosity` (the four hyphenated keywords lower to
 * [BlendMode.ColorDodge]/[BlendMode.ColorBurn]/[BlendMode.HardLight]/
 * [BlendMode.SoftLight]). Blank, `inherit`, or any unrecognised keyword → `null`
 * (caller leaves the property unset so the initial [BlendMode.Normal] applies).
 *
 * @return the parsed [BlendMode], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgMixBlendMode(raw: String): BlendMode? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "normal" -> BlendMode.Normal
        "multiply" -> BlendMode.Multiply
        "screen" -> BlendMode.Screen
        "overlay" -> BlendMode.Overlay
        "darken" -> BlendMode.Darken
        "lighten" -> BlendMode.Lighten
        "color-dodge" -> BlendMode.ColorDodge
        "color-burn" -> BlendMode.ColorBurn
        "hard-light" -> BlendMode.HardLight
        "soft-light" -> BlendMode.SoftLight
        "difference" -> BlendMode.Difference
        "exclusion" -> BlendMode.Exclusion
        "hue" -> BlendMode.Hue
        "saturation" -> BlendMode.Saturation
        "color" -> BlendMode.Color
        "luminosity" -> BlendMode.Luminosity
        else -> null
    }
}

/**
 * Parse an `isolation` keyword to [Isolation].
 *
 * `isolation` is **CSS-only** — it reaches this coercer solely via the
 * `style=""`/CSS surface (the presentation-attribute loop skips it; see the
 * `cssOnly` handler registration in `StyleAttributeReader`).
 *
 * Intended grammar (GREEN #181): `auto | isolate`, case-insensitive — `auto` →
 * [Isolation.AUTO], `isolate` → [Isolation.ISOLATE]. Blank, `inherit`, or any
 * unrecognised keyword → `null` (caller leaves the property unset so the initial
 * [Isolation.AUTO] applies).
 *
 * @return the parsed [Isolation], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgIsolation(raw: String): Isolation? {
    val trimmed = raw.trim().lowercase()
    if (trimmed.isEmpty()) return null
    return when (trimmed) {
        "auto" -> Isolation.AUTO
        "isolate" -> Isolation.ISOLATE
        else -> null
    }
}

/**
 * Parse a `direction` attribute/property value into a [Direction].
 *
 * Grammar: `ltr | rtl`, case-insensitive — `ltr` → [Direction.LTR], `rtl` →
 * [Direction.RTL]. Blank, `inherit`, or any unrecognised keyword → `null`
 * (caller leaves the property unset so it inherits from the cascade; the
 * resolved boundary defaults to [Direction.LTR]).
 *
 * @return the parsed [Direction], or `null` on blank/`inherit`/unrecognised input.
 */
internal fun parseSvgDirection(raw: String): Direction? =
    when (raw.trim().lowercase()) {
        "ltr" -> Direction.LTR
        "rtl" -> Direction.RTL
        else -> null
    }

/**
 * Parse a `unicode-bidi` attribute/property value into a [UnicodeBidi].
 *
 * Grammar (supported subset, case-insensitive): `normal | embed | bidi-override` map
 * to [UnicodeBidi.NORMAL]/[UnicodeBidi.EMBED]/[UnicodeBidi.BIDI_OVERRIDE]. The
 * deferred keywords `isolate`, `isolate-override`, and `plaintext` parse to
 * `null` (treated as unset — isolation is deferred; see [UnicodeBidi]).
 * Blank, `inherit`, or any unrecognised keyword → `null` (caller leaves the
 * property unset so the resolved boundary defaults to [UnicodeBidi.NORMAL]).
 *
 * @return the parsed [UnicodeBidi], or `null` on blank/deferred/`inherit`/unrecognised input.
 */
internal fun parseSvgUnicodeBidi(raw: String): UnicodeBidi? =
    when (raw.trim().lowercase()) {
        "normal" -> UnicodeBidi.NORMAL
        "embed" -> UnicodeBidi.EMBED
        "bidi-override" -> UnicodeBidi.BIDI_OVERRIDE
        else -> null
    }
