package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Style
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
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue
import com.parsleyj.vektor.parser.internal.inbound.svg.unreadableReason

/**
 * Reads an element's style surface — the presentation attributes plus
 * the `style=""` declarations — into a [Style].
 *
 * Every stylable property is described ONCE in [styleHandlers]; both
 * surfaces iterate that single table (presentation attributes first,
 * then `style=""` overriding them per the CSS cascade). A keyword that
 * [clearsProperty] unsets a property; a value that cannot be read is reported
 * and changes nothing, so the value of a weaker declaration or attribute stays.
 *
 * Decoupled from the pull-parser: [attribute] looks up a raw attribute
 * value by name and [warn] records a parse Warning at the parser's
 * current source location. The value coercers are the package-level
 * `parseSvg*` functions.
 */
internal class StyleAttributeReader(
    private val attribute: (name: String) -> String?,
    private val warn: (message: String) -> Unit,
) {
    private val filterColorSpace =
        StyleDeclHandler(FILTER_COLOR_SPACE_PROPERTY) { value, _ ->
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
     * source of truth that [readPresentationOnly] and the
     * [DeclarationFolder] share. Adding a property is one new entry here.
     */
    private val styleHandlers: List<StyleDeclHandler> =
        listOf(
            paintProp("fill") { s, v -> s.copy(fill = v) },
            paintProp("stroke") { s, v -> s.copy(stroke = v) },
            fontRelativeProp("stroke-width", { s, v -> s.copy(strokeWidth = v) }, ::parseSizeInUserUnits),
            styleProp("stroke-linecap", { s, v -> s.copy(strokeLineCap = v) }, ::parseSvgLineCap),
            styleProp("stroke-linejoin", { s, v -> s.copy(strokeLineJoin = v) }, ::parseSvgLineJoin),
            styleProp("stroke-miterlimit", { s, v -> s.copy(strokeMiterLimit = v) }, ::parseSvgFloat),
            fontRelativeProp("stroke-dasharray", { s, v -> s.copy(strokeDashArray = v) }, ::parseSvgDashArray),
            fontRelativeProp("stroke-dashoffset", { s, v -> s.copy(strokeDashOffset = v) }, ::parseLengthInUserUnits),
            styleProp("fill-opacity", { s, v -> s.copy(fillOpacity = v) }, ::parseSvgOpacity),
            styleProp("stroke-opacity", { s, v -> s.copy(strokeOpacity = v) }, ::parseSvgOpacity),
            styleProp("opacity", { s, v -> s.copy(opacity = v) }, ::parseSvgOpacity),
            styleProp("fill-rule", { s, v -> s.copy(fillRule = v) }, ::parseSvgFillRule),
            // `none`/`url(...)` are not valid <color> values (they warn);
            // `currentColor` is valid.
            styleProp("color", { s, v -> s.copy(color = v) }, ::parseSvgColor),
            clipPathProp("clip-path") { s, v -> s.copy(clipPath = v) },
            styleProp("clip", { s, v -> s.copy(clip = v) }, ::parseSvgClip),
            filterProp("filter") { s, v -> s.copy(filter = v) },
            filterColorSpace,
            // mask / mask-type: normal presentation attributes (NOT
            // cssOnly). mask is a url(#id)/none reference (dedicated maskProp);
            // mask-type cascades onto the <mask> element via parseSvgMaskType.
            maskProp("mask") { s, v -> s.copy(mask = v) },
            styleProp("mask-type", { s, v -> s.copy(maskType = v) }, ::parseSvgMaskType),
            styleProp("clip-rule", { s, v -> s.copy(clipRule = v) }, ::parseSvgFillRule),
            // Only an unreadable shorthand gets here: a readable one comes as the properties it sets.
            styleProp(FONT_PROPERTY, { s, _ -> s }, { null }, cssOnly = true),
            styleProp("font-family", { s, v -> s.copy(fontFamily = v) }, ::parseSvgFontFamily),
            fontRelativeProp("font-size", { s, v -> s.copy(fontSize = v) }, ::parseSvgFontSize),
            styleProp("font-weight", { s, v -> s.copy(fontWeight = v) }, ::parseSvgFontWeight),
            styleProp("font-style", { s, v -> s.copy(fontStyle = v) }, ::parseSvgFontStyle),
            styleProp("font-stretch", { s, v -> s.copy(fontStretch = v) }, ::parseSvgFontStretch),
            styleProp("font-variant", { s, v -> s.copy(fontVariant = v) }, ::parseSvgFontVariant),
            styleProp("font-kerning", { s, v -> s.copy(fontKerning = v) }, ::parseSvgFontKerning),
            styleProp("text-anchor", { s, v -> s.copy(textAnchor = v) }, ::parseSvgTextAnchor),
            styleProp("text-decoration", { s, v -> s.copy(textDecoration = v) }, ::parseSvgTextDecoration),
            fontRelativeProp("letter-spacing", { s, v -> s.copy(letterSpacing = v) }, ::parseSvgLetterSpacing),
            fontRelativeProp("word-spacing", { s, v -> s.copy(wordSpacing = v) }, ::parseSvgWordSpacing),
            fontRelativeProp("baseline-shift", { s, v -> s.copy(baselineShift = v) }, ::parseSvgBaselineShift),
            // mix-blend-mode + isolation are CSS-only (cssOnly = true): present in
            // the by-name map for `style=""`/CSS, but skipped by
            // readPresentationOnly so a bare attribute never sets them.
            styleProp(
                "mix-blend-mode",
                { s, v -> s.copy(mixBlendMode = v) },
                ::parseSvgMixBlendMode,
                cssOnly = true,
            ),
            styleProp(
                "isolation",
                { s, v -> s.copy(isolation = v) },
                ::parseSvgIsolation,
                cssOnly = true,
            ),
            // overflow is a NORMAL presentation attribute (NOT cssOnly, unlike
            // mix-blend-mode/isolation): honoured as a bare overflow="..."
            // attribute AND via style=""/CSS.
            styleProp("overflow", { s, v -> s.copy(overflow = v) }, ::parseSvgOverflow),
            // direction + unicode-bidi are NORMAL presentation attributes (NOT
            // cssOnly, unlike mix-blend-mode/isolation): honoured both as bare
            // direction="..."/unicode-bidi="..." attributes AND via style=""/CSS.
            styleProp("direction", { s, v -> s.copy(direction = v) }, ::parseSvgDirection),
            styleProp("writing-mode", { s, v -> s.copy(writingMode = v) }, ::parseSvgWritingMode),
            styleProp("dominant-baseline", { s, v -> s.copy(dominantBaseline = v) }, ::parseSvgDominantBaseline),
            styleProp(
                "alignment-baseline",
                { s, v -> s.copy(alignmentBaseline = v) },
                ::parseSvgAlignmentBaseline,
                clearingKeyword = AUTO_KEYWORD,
            ),
            styleProp("unicode-bidi", { s, v -> s.copy(unicodeBidi = v) }, ::parseSvgUnicodeBidi),
            styleProp("display", { s, v -> s.copy(display = v) }, ::parseSvgDisplay),
            styleProp("visibility", { s, v -> s.copy(visibility = v) }, ::parseSvgVisibility),
            styleProp("paint-order", { s, v -> s.copy(paintOrder = v) }, ::parseSvgPaintOrder),
            // marker shorthand: registered BEFORE the longhands so a later
            // marker-start/-mid/-end in the same block overrides per last-wins.
            markerShorthandProp("marker"),
            urlRefProp("marker-start") { s, v -> s.copy(markerStart = v) },
            urlRefProp("marker-mid") { s, v -> s.copy(markerMid = v) },
            urlRefProp("marker-end") { s, v -> s.copy(markerEnd = v) },
            styleProp(COLOR_INTERPOLATION_PROPERTY, { s, v -> s.copy(colorInterpolation = v) }, ::parseSvgColorInterpolation),
            styleProp("image-rendering", { s, v -> s.copy(imageRendering = v) }, ::parseSvgImageRendering),
            styleProp("shape-rendering", { s, v -> s.copy(shapeRendering = v) }, ::parseSvgShapeRendering),
            styleProp("transform-origin", { s, v -> s.copy(transformOrigin = v) }, ::parseSvgTransformOrigin),
            // vector-effect: normal presentation attribute (NOT cssOnly).
            styleProp("vector-effect", { s, v -> s.copy(vectorEffect = v) }, ::parseSvgVectorEffect),
            // viewport-fill / viewport-fill-opacity: normal presentation
            // attributes (NOT cssOnly). viewport-fill is a paint (reuses paintProp
            // like fill/stroke); viewport-fill-opacity reuses parseSvgOpacity.
            paintProp("viewport-fill") { s, v -> s.copy(viewportFill = v) },
            styleProp("viewport-fill-opacity", { s, v -> s.copy(viewportFillOpacity = v) }, ::parseSvgOpacity),
        )

    private val styleHandlersByName: Map<String, StyleDeclHandler> =
        styleHandlers.associateBy { it.cssName }

    /**
     * Fold the `style=""` [declarations] of the current element onto the
     * [presentation] style, which they **override** (CSS: a `style`
     * attribute outranks a presentation attribute), and report those that
     * have no effect. [tag] and [sizes] are as in [DeclarationFolder].
     */
    internal fun readInlineOnto(
        presentation: Style,
        declarations: List<StyleDeclaration>,
        tag: String?,
        sizes: FontSizes = FontSizes(),
    ): Style {
        if (declarations.isEmpty()) {
            return presentation
        }
        val folder = DeclarationFolder(presentation, tag, this, sizes)
        for (declaration in declarations) {
            folder.fold(declaration, warn)
        }
        return folder.result().style
    }

    /** Read this property alone for `<filter>` and primitive elements, which have no [Style] field. */
    internal fun readFilterColorSpace(declarations: List<StyleDeclaration>): Boolean? {
        val authored = attribute(FILTER_COLOR_SPACE_PROPERTY)
        val relevant = declarations.filter { it.property == FILTER_COLOR_SPACE_PROPERTY }
        if (authored == null && relevant.isEmpty()) {
            return null
        }
        val presentation = authored?.let { readPresentationProperty(Style(), filterColorSpace, it, FontSizes()) } ?: Style()
        return readInlineOnto(presentation, relevant, tag = null).colorInterpolationLinear
    }

    /**
     * Read only the presentation-attribute surface of the current element
     * into a [Style] — no `style=""` folding. The two style surfaces are
     * read separately because they have distinct cascade priority.
     */
    internal fun readPresentationOnly(sizes: FontSizes = FontSizes()): Style {
        var style = Style()
        for (handler in styleHandlers) {
            // CSS-only properties (mix-blend-mode, isolation) have no
            // presentation-attribute form: a bare `mix-blend-mode="..."`
            // attribute must NOT set them. Skip them here; they remain in the
            // by-name lookup so the [DeclarationFolder] still applies them.
            if (handler.cssOnly) {
                continue
            }
            val raw = attribute(handler.cssName) ?: continue
            style = readPresentationProperty(style, handler, raw, sizes)
        }
        return style
    }

    /**
     * Read the raw `style=""` declarations of the current element without
     * applying them. Returns an empty list when the attribute is absent.
     * CSS block comments (`/* ... */`) are stripped before declaration
     * splitting, matching the treatment of `<style>` block content.
     * Used by the CSS cascade to keep inline declarations separate from the
     * presentation-attribute surface.
     */
    internal fun readInlineDeclarations(): List<StyleDeclaration> {
        val styleRaw = attribute("style") ?: return emptyList()
        return parseStyleDeclarations(styleRaw)
    }

    // Package-internal accessor for the DeclarationFolder.
    internal fun lookupStyleHandler(cssName: String): StyleDeclHandler? = styleHandlersByName[cssName]

    /** Read the [value] of [property], which is in the table or a node-level one. */
    internal fun readDeclaredValue(
        property: String,
        value: String,
        sizes: FontSizes,
    ): DeclaredValue {
        val whole = withEndClosed(value)
        return lookupStyleHandler(property)?.read?.invoke(whole, sizes) ?: readNodeLevelValue(property, whole, sizes)
    }

    private fun readPresentationProperty(
        style: Style,
        handler: StyleDeclHandler,
        raw: String,
        sizes: FontSizes,
    ): Style =
        when (val value = handler.read(withEndClosed(raw), sizes)) {
            is DeclaredValue.StyleChange -> {
                value.applyTo(style)
            }

            is DeclaredValue.Unreadable -> {
                warn("could not parse ${handler.cssName}=\"${raw.issueValue()}\"; treating as unset${value.reason}")
                style
            }
        }

    /**
     * Reads the values of a single presentation property, whose lengths can
     * need the font sizes of the element. The caller words the warning for an
     * unreadable one, so one handler serves presentation attributes and
     * declarations.
     */
    internal class StyleDeclHandler(
        internal val cssName: String,
        /**
         * `true` for a **CSS-only** property (`mix-blend-mode`, `isolation`):
         * one that has NO presentation-attribute form and must be honoured only
         * via `style=""`/CSS. [readPresentationOnly] skips these handlers so a
         * bare `mix-blend-mode="..."` attribute never sets the property, while
         * the by-name lookup ([lookupStyleHandler] / [styleHandlersByName])
         * still contains them so the `style=""` path and the CSS cascade apply
         * them normally. Defaults to `false` (a normal presentation property).
         */
        internal val cssOnly: Boolean = false,
        internal val read: (value: String, sizes: FontSizes) -> DeclaredValue.OfStyle,
    )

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
    ) = StyleDeclHandler(cssName, cssOnly) { value, _ ->
        if (value.trim().equals(clearingKeyword, ignoreCase = true)) {
            changeWith(set, null)
        } else {
            readWith(parse, value, set)
        }
    }

    /** A [styleProp] whose lengths can be measured with the font sizes of the element. */
    private fun <T> fontRelativeProp(
        cssName: String,
        set: (Style, T?) -> Style,
        parse: (String, FontSizes) -> T?,
    ) = StyleDeclHandler(cssName) { value, sizes ->
        readWith({ parse(it, sizes) }, value, set)
    }

    private fun <T> readWith(
        parse: (String) -> T?,
        value: String,
        set: (Style, T?) -> Style,
    ): DeclaredValue.OfStyle =
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else {
            parse(value)?.let { changeWith(set, it) } ?: DeclaredValue.Unreadable()
        }

    /**
     * The `fill`/`stroke` paint handler — like [styleProp], but a `url(#id)`
     * reference carries its `<color>`/`none` fallback on [Paint.Ref.fallback]
     * (honored at paint resolution), so no fallback warning is emitted here.
     */
    private fun paintProp(
        cssName: String,
        set: (Style, Paint?) -> Style,
    ) = StyleDeclHandler(cssName) { value, _ ->
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else {
            val paint = parseSvgPaint(value).paint
            if (paint == null) {
                DeclaredValue.Unreadable()
            } else {
                changeWith(set, paint)
            }
        }
    }

    /**
     * Shared handler for generic `url(#ref)` properties: `url(#id)` keeps
     * the bare id, `none` an empty string, and what [clearsProperty] unset;
     * anything else is unreadable.
     *
     * NOTE: neither `clip-path` nor `filter` uses this handler anymore.
     * `clip-path` widened to [com.parsleyj.vektor.core.style.ClipPathValue]
     * for CSS basic shapes; `filter` widened to
     * [com.parsleyj.vektor.core.style.FilterValue] for CSS filter functions.
     * Both have dedicated handlers ([clipPathProp]/[filterProp]).
     */
    private fun urlRefProp(
        cssName: String,
        set: (Style, String?) -> Style,
    ) = StyleDeclHandler(cssName) { value, _ ->
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    changeWith(set, parsed.id)
                }

                ClipRefParse.None -> {
                    changeWith(set, "")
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
        StyleDeclHandler(cssName) { value, _ ->
            if (clearsProperty(value)) {
                DeclaredValue.StyleChange { it.copy(markerStart = null, markerMid = null, markerEnd = null) }
            } else {
                when (val parsed = parseSvgClipRef(value)) {
                    is ClipRefParse.Ref -> {
                        DeclaredValue.StyleChange { it.copy(markerStart = parsed.id, markerMid = parsed.id, markerEnd = parsed.id) }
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
     * [com.parsleyj.vektor.core.style.ClipPathValue]:
     * - `url(#id)` → [com.parsleyj.vektor.core.style.ClipPathValue.Ref];
     * - `none` and what [clearsProperty] → unset (null);
     * - a CSS `<basic-shape>` function (`circle(`/`ellipse(`/`inset(`/
     *   `polygon(`/`path(`) → [parseSvgBasicShapeClip], which parses the
     *   function body and optional `<geometry-box>` keyword into a
     *   [com.parsleyj.vektor.core.style.ClipPathValue.Shape];
     * - anything else → unreadable.
     *
     * `filter` deliberately does NOT use this handler — see [filterProp].
     */
    private fun clipPathProp(
        cssName: String,
        set: (Style, ClipPathValue?) -> Style,
    ) = StyleDeclHandler(cssName) { value, _ ->
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else if (isBasicShapeClip(value)) {
            val parsed = parseSvgBasicShapeClip(value)
            if (parsed == null) {
                DeclaredValue.Unreadable()
            } else {
                changeWith(set, parsed)
            }
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    changeWith(set, ClipPathValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    changeWith(set, null)
                }

                ClipRefParse.Invalid -> {
                    DeclaredValue.Unreadable()
                }
            }
        }
    }

    /**
     * The `mask` handler. Produces a
     * [com.parsleyj.vektor.core.style.MaskValue]:
     * - `url(#id)` → [com.parsleyj.vektor.core.style.MaskValue.Ref];
     * - `none` → [com.parsleyj.vektor.core.style.MaskValue.None] (the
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
    ) = StyleDeclHandler(cssName) { value, _ ->
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    changeWith(set, MaskValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    changeWith(set, MaskValue.None)
                }

                ClipRefParse.Invalid -> {
                    DeclaredValue.Unreadable()
                }
            }
        }
    }

    /**
     * The `filter` property handler. Produces a
     * [com.parsleyj.vektor.core.style.FilterValue]:
     *
     * - `none` and what [clearsProperty] → unset (`null`).
     * - Value starting with `url(` → [com.parsleyj.vektor.core.style.FilterValue.Ref]
     *   carrying the bare fragment id (via [parseSvgClipRef]).
     * - Anything else → treated as a CSS `<filter-function-list>` and passed to
     *   [parseCssFilterFunctions]; a successful parse wraps the resulting primitive
     *   list as [com.parsleyj.vektor.core.style.FilterValue.Inline]; a failed parse
     *   says which function could not be read.
     *
     * **Gotcha — url-prefix dispatch:** only the leading `url(` token determines
     * the branch. A list that mixes `url()` with functions is not supported: like
     * any other value that cannot be read, it leaves the property as it was.
     */
    private fun filterProp(
        cssName: String,
        set: (Style, FilterValue?) -> Style,
    ) = StyleDeclHandler(cssName) { value, sizes ->
        if (clearsProperty(value)) {
            changeWith(set, null)
        } else if (value.trim().startsWith(CSS_URL_PREFIX, ignoreCase = true)) {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    changeWith(set, FilterValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    changeWith(set, null)
                }

                ClipRefParse.Invalid -> {
                    DeclaredValue.Unreadable()
                }
            }
        } else if (value.trim().equals(NONE_KEYWORD, ignoreCase = true)) {
            changeWith(set, null)
        } else {
            var detail: String? = null
            val primitives = parseCssFilterFunctions(value, sizes) { detail = it }
            if (primitives == null) {
                DeclaredValue.Unreadable(unreadableReason(value, detail))
            } else {
                changeWith(set, FilterValue.Inline(primitives))
            }
        }
    }
}

/** The change that [set]s [value] on every style it is applied to. */
private fun <T> changeWith(
    set: (Style, T?) -> Style,
    value: T?,
): DeclaredValue.StyleChange = DeclaredValue.StyleChange { set(it, value) }

/** The keywords besides `inherit` that CSS has for every property. */
private const val RESET_KEYWORD_NAMES = "initial unset revert revert-layer"
private const val FILTER_COLOR_SPACE_PROPERTY = "color-interpolation-filters"
private const val SRGB_KEYWORD = "srgb"
private const val LINEAR_RGB_KEYWORD = "linearrgb"
private val RESET_KEYWORDS = RESET_KEYWORD_NAMES.split(' ')

/**
 * Whether [raw] is a keyword that unsets any property: `inherit`, `initial`, `unset`, `revert` or `revert-layer`, in any case.
 *
 * What is unset takes the value of the parent if the property is inherited, else the initial value. So
 * `initial` on an inherited property takes the parent's value, where CSS asks for the initial one.
 * Node-level `inherit` uses the initial value rather than a parent's computed geometry or transform.
 * Node-level `revert-layer` clears the current declaration rather than restoring the previous cascade layer.
 */
internal fun clearsProperty(raw: String): Boolean {
    val keyword = raw.trim()
    return keyword.equals(INHERIT_KEYWORD, ignoreCase = true) || RESET_KEYWORDS.any { keyword.equals(it, ignoreCase = true) }
}
