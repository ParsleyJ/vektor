package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ACCUMULATE_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.AUTO_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.COLOR_INTERPOLATION_PROPERTY
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.CSS_URL_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ClipRefParse
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.INHERIT_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.NONE_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.isBasicShapeClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseLengthInUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAlignmentBaseline
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBaselineShift
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBasicShapeClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClipRef
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColorInterpolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDashArray
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDirection
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDisplay
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgDominantBaseline
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgEnableBackground
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFillRule
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontFamily
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontKerning
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontSize
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStretch
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontStyle
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontVariant
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontWeight
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgImageRendering
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgIsolation
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLetterSpacing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLineCap
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLineJoin
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMaskType
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMixBlendMode
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOverflow
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaint
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaintOrder
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgShapeRendering
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTextAnchor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTextDecoration
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransformOrigin
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgUnicodeBidi
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgVectorEffect
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgVisibility
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgWordSpacing
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgWritingMode
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader.StyleDeclHandler
import com.parsleyj.vektor.parser.internal.inbound.svg.unreadableReason

private val filterColorSpace =
    StyleDeclHandler(cssName = FILTER_COLOR_SPACE_PROPERTY) { value, _ ->
        when (value.trim().lowercase()) {
            SRGB_KEYWORD -> DeclaredValue.StyleChange { it.copy(colorInterpolationLinear = false) }
            LINEAR_RGB_KEYWORD, AUTO_KEYWORD -> DeclaredValue.StyleChange { it.copy(colorInterpolationLinear = true) }
            INHERIT_KEYWORD -> DeclaredValue.StyleChange { it.copy(colorInterpolationLinear = null) }
            else -> DeclaredValue.Unreadable()
        }
    }

/**
 * Every stylable presentation property, described ONCE for both the
 * presentation-attribute and the `style=""` surfaces — the single
 * source of truth that [StyleAttributeReader.readPresentationOnly] and the
 * [DeclarationFolder] share. Adding a property is one new entry here.
 */
internal val styleHandlers: List<StyleDeclHandler> =
    listOf(
        paintProp(cssName = "fill") { s, v -> s.copy(fill = v) },
        paintProp(cssName = "stroke") { s, v -> s.copy(stroke = v) },
        fontRelativeProp(cssName = "stroke-width", set = {
            s,
            v,
            ->
            s.copy(strokeWidth = v)
        }, parse = ::parseSizeInUserUnits),
        styleProp(cssName = "stroke-linecap", set = { s, v -> s.copy(strokeLineCap = v) }, parse = ::parseSvgLineCap),
        styleProp(cssName = "stroke-linejoin", set = {
            s,
            v,
            ->
            s.copy(strokeLineJoin = v)
        }, parse = ::parseSvgLineJoin),
        styleProp(cssName = "stroke-miterlimit", set = {
            s,
            v,
            ->
            s.copy(strokeMiterLimit = v)
        }, parse = ::parseSvgFloat),
        fontRelativeProp(cssName = "stroke-dasharray", set = {
            s,
            v,
            ->
            s.copy(strokeDashArray = v)
        }, parse = ::parseSvgDashArray),
        fontRelativeProp(cssName = "stroke-dashoffset", set = {
            s,
            v,
            ->
            s.copy(strokeDashOffset = v)
        }, parse = ::parseLengthInUserUnits),
        styleProp(cssName = "fill-opacity", set = { s, v -> s.copy(fillOpacity = v) }, parse = ::parseSvgOpacity),
        styleProp(cssName = "stroke-opacity", set = { s, v -> s.copy(strokeOpacity = v) }, parse = ::parseSvgOpacity),
        styleProp(cssName = "opacity", set = { s, v -> s.copy(opacity = v) }, parse = ::parseSvgOpacity),
        styleProp(cssName = "fill-rule", set = { s, v -> s.copy(fillRule = v) }, parse = ::parseSvgFillRule),
        // `none`/`url(...)` are not valid <color> values (they warn);
        // `currentColor` is valid.
        styleProp(cssName = "color", set = { s, v -> s.copy(color = v) }, parse = ::parseSvgColor),
        clipPathProp(cssName = "clip-path") { s, v -> s.copy(clipPath = v) },
        styleProp(cssName = "clip", set = { s, v -> s.copy(clip = v) }, parse = ::parseSvgClip),
        filterProp(cssName = "filter") { s, v -> s.copy(filter = v) },
        filterColorSpace,
        // mask / mask-type: normal presentation attributes (NOT
        // cssOnly). mask is a url(#id)/none reference (dedicated maskProp);
        // mask-type cascades onto the <mask> element via parseSvgMaskType.
        maskProp(cssName = "mask") { s, v -> s.copy(mask = v) },
        styleProp(cssName = "mask-type", set = { s, v -> s.copy(maskType = v) }, parse = ::parseSvgMaskType),
        styleProp(cssName = "clip-rule", set = { s, v -> s.copy(clipRule = v) }, parse = ::parseSvgFillRule),
        // Only an unreadable shorthand gets here: a readable one comes as the properties it sets.
        styleProp(cssName = FONT_PROPERTY, set = { s, _ -> s }, parse = { null }, cssOnly = true),
        styleProp(cssName = "font-family", set = { s, v -> s.copy(fontFamily = v) }, parse = ::parseSvgFontFamily),
        fontRelativeProp(cssName = "font-size", set = { s, v -> s.copy(fontSize = v) }, parse = ::parseSvgFontSize),
        styleProp(cssName = "font-weight", set = { s, v -> s.copy(fontWeight = v) }, parse = ::parseSvgFontWeight),
        styleProp(cssName = "font-style", set = { s, v -> s.copy(fontStyle = v) }, parse = ::parseSvgFontStyle),
        styleProp(cssName = "font-stretch", set = { s, v -> s.copy(fontStretch = v) }, parse = ::parseSvgFontStretch),
        styleProp(cssName = "font-variant", set = { s, v -> s.copy(fontVariant = v) }, parse = ::parseSvgFontVariant),
        styleProp(cssName = "font-kerning", set = { s, v -> s.copy(fontKerning = v) }, parse = ::parseSvgFontKerning),
        styleProp(cssName = "text-anchor", set = { s, v -> s.copy(textAnchor = v) }, parse = ::parseSvgTextAnchor),
        styleProp(cssName = "text-decoration", set = {
            s,
            v,
            ->
            s.copy(textDecoration = v)
        }, parse = ::parseSvgTextDecoration),
        fontRelativeProp(cssName = "letter-spacing", set = {
            s,
            v,
            ->
            s.copy(letterSpacing = v)
        }, parse = ::parseSvgLetterSpacing),
        fontRelativeProp(cssName = "word-spacing", set = {
            s,
            v,
            ->
            s.copy(wordSpacing = v)
        }, parse = ::parseSvgWordSpacing),
        fontRelativeProp(cssName = "baseline-shift", set = {
            s,
            v,
            ->
            s.copy(baselineShift = v)
        }, parse = ::parseSvgBaselineShift),
        // mix-blend-mode + isolation are CSS-only (cssOnly = true): present in
        // the by-name map for `style=""`/CSS, but skipped by
        // readPresentationOnly so a bare attribute never sets them.
        styleProp(
            cssName = "mix-blend-mode",
            set = { s, v -> s.copy(mixBlendMode = v) },
            parse = ::parseSvgMixBlendMode,
            cssOnly = true,
        ),
        styleProp(
            cssName = "isolation",
            set = { s, v -> s.copy(isolation = v) },
            parse = ::parseSvgIsolation,
            cssOnly = true,
        ),
        // overflow is a NORMAL presentation attribute (NOT cssOnly, unlike
        // mix-blend-mode/isolation): honoured as a bare overflow="..."
        // attribute AND via style=""/CSS.
        styleProp(cssName = "overflow", set = { s, v -> s.copy(overflow = v) }, parse = ::parseSvgOverflow),
        // enable-background is a NORMAL presentation attribute (NOT cssOnly,
        // like overflow): honoured as a bare enable-background="..."
        // attribute AND via style=""/CSS. SVG 1.1 defines it on container
        // elements; this shared table reads it on every stylable element
        // (the table is uniform by design) and the projection acts on it
        // only on containers — backdrop roots for shader effects
        // (ADR-0037, Decision 4). `accumulate` is the clearing keyword: it
        // unsets the property without a warning (unset resolves to
        // accumulate), so the writer writes nothing for it and the
        // round-trip stays equal. Invalid values warn and stay unset.
        styleProp(
            cssName = "enable-background",
            set = { s, v -> s.copy(enableBackground = v) },
            parse = ::parseSvgEnableBackground,
            clearingKeyword = ACCUMULATE_KEYWORD,
        ),
        // direction + unicode-bidi are NORMAL presentation attributes (NOT
        // cssOnly, unlike mix-blend-mode/isolation): honoured both as bare
        // direction="..."/unicode-bidi="..." attributes AND via style=""/CSS.
        styleProp(cssName = "direction", set = { s, v -> s.copy(direction = v) }, parse = ::parseSvgDirection),
        styleProp(cssName = "writing-mode", set = { s, v -> s.copy(writingMode = v) }, parse = ::parseSvgWritingMode),
        styleProp(cssName = "dominant-baseline", set = {
            s,
            v,
            ->
            s.copy(dominantBaseline = v)
        }, parse = ::parseSvgDominantBaseline),
        styleProp(
            cssName = "alignment-baseline",
            set = { s, v -> s.copy(alignmentBaseline = v) },
            parse = ::parseSvgAlignmentBaseline,
            clearingKeyword = AUTO_KEYWORD,
        ),
        styleProp(cssName = "unicode-bidi", set = { s, v -> s.copy(unicodeBidi = v) }, parse = ::parseSvgUnicodeBidi),
        styleProp(cssName = "display", set = { s, v -> s.copy(display = v) }, parse = ::parseSvgDisplay),
        styleProp(cssName = "visibility", set = { s, v -> s.copy(visibility = v) }, parse = ::parseSvgVisibility),
        styleProp(cssName = "paint-order", set = { s, v -> s.copy(paintOrder = v) }, parse = ::parseSvgPaintOrder),
        // marker shorthand: registered BEFORE the longhands so a later
        // marker-start/-mid/-end in the same block overrides per last-wins.
        markerShorthandProp(cssName = "marker"),
        urlRefProp(cssName = "marker-start") { s, v -> s.copy(markerStart = v) },
        urlRefProp(cssName = "marker-mid") { s, v -> s.copy(markerMid = v) },
        urlRefProp(cssName = "marker-end") { s, v -> s.copy(markerEnd = v) },
        styleProp(cssName = COLOR_INTERPOLATION_PROPERTY, set = {
            s,
            v,
            ->
            s.copy(colorInterpolation = v)
        }, parse = ::parseSvgColorInterpolation),
        styleProp(cssName = "image-rendering", set = {
            s,
            v,
            ->
            s.copy(imageRendering = v)
        }, parse = ::parseSvgImageRendering),
        styleProp(cssName = "shape-rendering", set = {
            s,
            v,
            ->
            s.copy(shapeRendering = v)
        }, parse = ::parseSvgShapeRendering),
        styleProp(cssName = "transform-origin", set = {
            s,
            v,
            ->
            s.copy(transformOrigin = v)
        }, parse = ::parseSvgTransformOrigin),
        // vector-effect: normal presentation attribute (NOT cssOnly).
        styleProp(cssName = "vector-effect", set = {
            s,
            v,
            ->
            s.copy(vectorEffect = v)
        }, parse = ::parseSvgVectorEffect),
        // viewport-fill / viewport-fill-opacity: normal presentation
        // attributes (NOT cssOnly). viewport-fill is a paint (reuses paintProp
        // like fill/stroke); viewport-fill-opacity reuses parseSvgOpacity.
        paintProp(cssName = "viewport-fill") { s, v -> s.copy(viewportFill = v) },
        styleProp(cssName = "viewport-fill-opacity", set = {
            s,
            v,
            ->
            s.copy(viewportFillOpacity = v)
        }, parse = ::parseSvgOpacity),
    )

internal val styleHandlersByName: Map<String, StyleDeclHandler> =
    styleHandlers.associateBy { it.cssName }

/**
 * A handler whose value parses with [parse] and writes through [set].
 * What [clearsProperty] names, and the property's own [clearingKeyword],
 * unset the property.
 */
private fun <T> styleProp(
    cssName: String,
    set: (Style, T?) -> Style,
    parse: (String) -> T?,
    cssOnly: Boolean = false,
    clearingKeyword: String? = null,
) = StyleDeclHandler(cssName = cssName, cssOnly = cssOnly) { value, _ ->
    if (value.trim().equals(other = clearingKeyword, ignoreCase = true)) {
        changeWith(set = set, value = null)
    } else {
        readWith(parse = parse, value = value, set = set)
    }
}

/** A [styleProp] whose lengths can be measured with the font sizes of the element. */
private fun <T> fontRelativeProp(
    cssName: String,
    set: (Style, T?) -> Style,
    parse: (String, FontSizes) -> T?,
) = StyleDeclHandler(cssName = cssName) { value, sizes ->
    readWith(parse = { parse(it, sizes) }, value = value, set = set)
}

private fun <T> readWith(
    parse: (String) -> T?,
    value: String,
    set: (Style, T?) -> Style,
): DeclaredValue.OfStyle =
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else {
        parse(value)?.let { changeWith(set = set, value = it) } ?: DeclaredValue.Unreadable()
    }

/**
 * The `fill`/`stroke` paint handler — like [styleProp], but a `url(#id)`
 * reference carries its `<color>`/`none` fallback on [Paint.Ref.fallback]
 * (honored at paint resolution), so no fallback warning is emitted here.
 */
private fun paintProp(
    cssName: String,
    set: (Style, Paint?) -> Style,
) = StyleDeclHandler(cssName = cssName) { value, _ ->
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else {
        val paint = parseSvgPaint(raw = value).paint
        if (paint == null) {
            DeclaredValue.Unreadable()
        } else {
            changeWith(set = set, value = paint)
        }
    }
}

/**
 * Shared handler for generic `url(#ref)` properties: `url(#id)` keeps
 * the bare id, `none` an empty string, and what [clearsProperty] unset;
 * anything else is unreadable.
 *
 * NOTE: neither `clip-path` nor `filter` uses this handler anymore.
 * `clip-path` widened to [com.parsleyj.vektor.document.style.ClipPathValue]
 * for CSS basic shapes; `filter` widened to
 * [com.parsleyj.vektor.document.style.FilterValue] for CSS filter functions.
 * Both have dedicated handlers ([clipPathProp]/[filterProp]).
 */
private fun urlRefProp(
    cssName: String,
    set: (Style, String?) -> Style,
) = StyleDeclHandler(cssName = cssName) { value, _ ->
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else {
        when (val parsed = parseSvgClipRef(raw = value)) {
            is ClipRefParse.Ref -> {
                changeWith(set = set, value = parsed.id)
            }

            ClipRefParse.None -> {
                changeWith(set = set, value = "")
            }

            ClipRefParse.Invalid -> {
                DeclaredValue.Unreadable()
            }
        }
    }
}

/**
 * The `marker` SHORTHAND handler: one `url(#id)` / `none`
 * value fanned out to all three of `marker-start`, `marker-mid`, and
 * `marker-end`. Reuses the shared `url(#ref)` grammar via [parseSvgClipRef]
 * (like [urlRefProp]): `url(#id)` sets all three to the bare id;
 * `none` sets all three to empty strings; what [clearsProperty] unsets them.
 * Anything else is unreadable.
 *
 * The CSS marker shorthand has no per-vertex form — it always writes the
 * same value to the three longhands. A subsequent `marker-start`/`-mid`/
 * `-end` longhand declaration in the same `style=""` block overrides per the
 * normal last-wins cascade (the longhands are registered after this handler).
 */
private fun markerShorthandProp(cssName: String) =
    StyleDeclHandler(cssName = cssName) { value, _ ->
        if (clearsProperty(raw = value)) {
            DeclaredValue.StyleChange { it.copy(markerStart = null, markerMid = null, markerEnd = null) }
        } else {
            when (val parsed = parseSvgClipRef(raw = value)) {
                is ClipRefParse.Ref -> {
                    DeclaredValue.StyleChange {
                        it.copy(
                            markerStart = parsed.id,
                            markerMid = parsed.id,
                            markerEnd = parsed.id,
                        )
                    }
                }

                ClipRefParse.None -> {
                    DeclaredValue.StyleChange { it.copy(markerStart = "", markerMid = "", markerEnd = "") }
                }

                ClipRefParse.Invalid -> {
                    DeclaredValue.Unreadable()
                }
            }
        }
    }

/**
 * The `clip-path` handler. Widened from the shared `url(#ref)` path
 * so it produces a
 * [com.parsleyj.vektor.document.style.ClipPathValue]:
 * - `url(#id)` → [com.parsleyj.vektor.document.style.ClipPathValue.Ref];
 * - `none` and what [clearsProperty] → unset (null);
 * - a CSS `<basic-shape>` function (`circle(`/`ellipse(`/`inset(`/
 *   `polygon(`/`path(`) → [parseSvgBasicShapeClip], which parses the
 *   function body and optional `<geometry-box>` keyword into a
 *   [com.parsleyj.vektor.document.style.ClipPathValue.Shape];
 * - anything else → unreadable.
 *
 * `filter` deliberately does NOT use this handler — see [filterProp].
 */
private fun clipPathProp(
    cssName: String,
    set: (Style, ClipPathValue?) -> Style,
) = StyleDeclHandler(cssName = cssName) { value, _ ->
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else if (isBasicShapeClip(raw = value)) {
        val parsed = parseSvgBasicShapeClip(raw = value)
        if (parsed == null) {
            DeclaredValue.Unreadable()
        } else {
            changeWith(set = set, value = parsed)
        }
    } else {
        when (val parsed = parseSvgClipRef(raw = value)) {
            is ClipRefParse.Ref -> {
                changeWith(set = set, value = ClipPathValue.Ref(id = parsed.id))
            }

            ClipRefParse.None -> {
                changeWith(set = set, value = null)
            }

            ClipRefParse.Invalid -> {
                DeclaredValue.Unreadable()
            }
        }
    }
}

/**
 * The `mask` handler. Produces a
 * [com.parsleyj.vektor.document.style.MaskValue]:
 * - `url(#id)` → [com.parsleyj.vektor.document.style.MaskValue.Ref];
 * - `none` → [com.parsleyj.vektor.document.style.MaskValue.None] (the
 *   EXPLICIT none keyword — distinct from unset, it defeats a value
 *   that would otherwise cascade in);
 * - what [clearsProperty] → unset (`null`);
 * - anything else → unreadable.
 *
 * Reuses the shared `url(#ref)` grammar via [parseSvgClipRef]. The CSS
 * `mask` shorthand (image layers, position, etc.) is NOT currently
 * supported — only the SVG `url(#id)` / `none` reference forms.
 */
private fun maskProp(
    cssName: String,
    set: (Style, MaskValue?) -> Style,
) = StyleDeclHandler(cssName = cssName) { value, _ ->
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else {
        when (val parsed = parseSvgClipRef(raw = value)) {
            is ClipRefParse.Ref -> {
                changeWith(set = set, value = MaskValue.Ref(id = parsed.id))
            }

            ClipRefParse.None -> {
                changeWith(set = set, value = MaskValue.None)
            }

            ClipRefParse.Invalid -> {
                DeclaredValue.Unreadable()
            }
        }
    }
}

/**
 * The `filter` property handler. Produces a
 * [com.parsleyj.vektor.document.style.FilterValue]:
 *
 * - `none` and what [clearsProperty] → unset (`null`).
 * - Value starting with `url(` → [com.parsleyj.vektor.document.style.FilterValue.Ref]
 *   carrying the bare fragment id (via [parseSvgClipRef]).
 * - Anything else → treated as a CSS `<filter-function-list>` and passed to
 *   [parseCssFilterFunctions]; a successful parse wraps the resulting primitive
 *   list as [com.parsleyj.vektor.document.style.FilterValue.Inline]; a failed parse
 *   says which function could not be read.
 *
 * **Gotcha — url-prefix dispatch:** only the leading `url(` token determines
 * the branch. A list that mixes `url()` with functions is not supported: like
 * any other value that cannot be read, it leaves the property as it was.
 */
private fun filterProp(
    cssName: String,
    set: (Style, FilterValue?) -> Style,
) = StyleDeclHandler(cssName = cssName) { value, sizes ->
    if (clearsProperty(raw = value)) {
        changeWith(set = set, value = null)
    } else if (value.trim().startsWith(prefix = CSS_URL_PREFIX, ignoreCase = true)) {
        when (val parsed = parseSvgClipRef(raw = value)) {
            is ClipRefParse.Ref -> {
                changeWith(set = set, value = FilterValue.Ref(id = parsed.id))
            }

            ClipRefParse.None -> {
                changeWith(set = set, value = null)
            }

            ClipRefParse.Invalid -> {
                DeclaredValue.Unreadable()
            }
        }
    } else if (value.trim().equals(other = NONE_KEYWORD, ignoreCase = true)) {
        changeWith(set = set, value = null)
    } else {
        var detail: String? = null
        val primitives = parseCssFilterFunctions(raw = value, sizes = sizes) { detail = it }
        if (primitives == null) {
            DeclaredValue.Unreadable(reason = unreadableReason(value = value, detail = detail))
        } else {
            changeWith(set = set, value = FilterValue.Inline(primitives = primitives))
        }
    }
}

/** The change that [set]s [value] on every style it is applied to. */
private fun <T> changeWith(
    set: (Style, T?) -> Style,
    value: T?,
): DeclaredValue.StyleChange = DeclaredValue.StyleChange { set(it, value) }

private const val SRGB_KEYWORD = "srgb"
private const val LINEAR_RGB_KEYWORD = "linearrgb"
