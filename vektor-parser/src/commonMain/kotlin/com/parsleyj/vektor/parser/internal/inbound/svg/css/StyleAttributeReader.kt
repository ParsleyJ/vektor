package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.ShapeRendering
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.CSS_URL_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ClipRefParse
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.INHERIT_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.NONE_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.isBasicShapeClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseAbsoluteLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgAlignmentBaseline
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBaselineShift
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgBasicShapeClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClip
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgClipRef
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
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
import com.parsleyj.vektor.parser.internal.inbound.svg.holdsDataUri
import com.parsleyj.vektor.parser.internal.inbound.svg.issueFragment
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue

/**
 * Reads an element's style surface — the presentation attributes plus
 * the `style=""` declarations — into a [Style].
 *
 * Every stylable property is described ONCE in [styleHandlers]; both
 * surfaces iterate that single table (presentation attributes first,
 * then `style=""` overriding them per the CSS cascade). `inherit`
 * unsets a property; an otherwise-unparseable value is ignored (unset)
 * with a warning, per spec.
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
    /**
     * Every stylable presentation property, described ONCE for both the
     * presentation-attribute and the `style=""` surfaces — the single
     * source of truth that [read], [readPresentationOnly], and the CSS
     * cascade's [applyCssDeclarationsTo] iterate. Adding a property is
     * one new entry here.
     */
    private val styleHandlers: List<StyleDeclHandler> =
        listOf(
            paintProp("fill") { s, v -> s.copy(fill = v) },
            paintProp("stroke") { s, v -> s.copy(stroke = v) },
            styleProp("stroke-width", { s, v -> s.copy(strokeWidth = v) }, ::parseAbsoluteLength),
            styleProp("stroke-linecap", { s, v -> s.copy(strokeLineCap = v) }, ::parseSvgLineCap),
            styleProp("stroke-linejoin", { s, v -> s.copy(strokeLineJoin = v) }, ::parseSvgLineJoin),
            styleProp("stroke-miterlimit", { s, v -> s.copy(strokeMiterLimit = v) }, ::parseSvgFloat),
            styleProp("stroke-dasharray", { s, v -> s.copy(strokeDashArray = v) }, ::parseSvgDashArray),
            styleProp("stroke-dashoffset", { s, v -> s.copy(strokeDashOffset = v) }, ::parseAbsoluteLength),
            styleProp("fill-opacity", { s, v -> s.copy(fillOpacity = v) }, ::parseSvgOpacity),
            styleProp("stroke-opacity", { s, v -> s.copy(strokeOpacity = v) }, ::parseSvgOpacity),
            styleProp("opacity", { s, v -> s.copy(opacity = v) }, ::parseSvgOpacity),
            styleProp("fill-rule", { s, v -> s.copy(fillRule = v) }, ::parseSvgFillRule),
            // `none`/`url(...)` are not valid <color> values (they warn-unset);
            // `currentColor` is valid.
            styleProp("color", { s, v -> s.copy(color = v) }, ::parseSvgColor),
            clipPathProp("clip-path") { s, v -> s.copy(clipPath = v) },
            styleProp("clip", { s, v -> s.copy(clip = v) }, ::parseSvgClip),
            filterProp("filter") { s, v -> s.copy(filter = v) },
            // mask / mask-type: normal presentation attributes (NOT
            // cssOnly). mask is a url(#id)/none reference (dedicated maskProp);
            // mask-type cascades onto the <mask> element via parseSvgMaskType.
            maskProp("mask") { s, v -> s.copy(mask = v) },
            styleProp("mask-type", { s, v -> s.copy(maskType = v) }, ::parseSvgMaskType),
            styleProp("clip-rule", { s, v -> s.copy(clipRule = v) }, ::parseSvgFillRule),
            styleProp("font-family", { s, v -> s.copy(fontFamily = v) }, ::parseSvgFontFamily),
            styleProp("font-size", { s, v -> s.copy(fontSize = v) }, ::parseSvgFontSize),
            styleProp("font-weight", { s, v -> s.copy(fontWeight = v) }, ::parseSvgFontWeight),
            styleProp("font-style", { s, v -> s.copy(fontStyle = v) }, ::parseSvgFontStyle),
            styleProp("font-stretch", { s, v -> s.copy(fontStretch = v) }, ::parseSvgFontStretch),
            styleProp("font-variant", { s, v -> s.copy(fontVariant = v) }, ::parseSvgFontVariant),
            styleProp("font-kerning", { s, v -> s.copy(fontKerning = v) }, ::parseSvgFontKerning),
            styleProp("text-anchor", { s, v -> s.copy(textAnchor = v) }, ::parseSvgTextAnchor),
            styleProp("text-decoration", { s, v -> s.copy(textDecoration = v) }, ::parseSvgTextDecoration),
            styleProp("letter-spacing", { s, v -> s.copy(letterSpacing = v) }, ::parseSvgLetterSpacing),
            styleProp("word-spacing", { s, v -> s.copy(wordSpacing = v) }, ::parseSvgWordSpacing),
            styleProp("baseline-shift", { s, v -> s.copy(baselineShift = v) }, ::parseSvgBaselineShift),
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
            styleProp("alignment-baseline", { s, v -> s.copy(alignmentBaseline = v) }, ::parseSvgAlignmentBaseline),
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
     * Read the full presentation-attribute surface of the current
     * element into a [Style], then fold in the `style=""` declarations,
     * which **override** matching presentation attributes (CSS: a
     * `style` attribute outranks a presentation attribute).
     */
    internal fun read(): Style {
        val style = readPresentationOnly()
        val styleRaw = attribute("style") ?: return style
        return applyCssDeclarationsTo(
            style,
            parseStyleDeclarations(stripStyleAttributeComments(styleRaw)),
            this,
            warn,
        )
    }

    /**
     * Read only the presentation-attribute surface of the current element
     * into a [Style] — no `style=""` folding. Exposes the two style
     * surfaces independently, for callers that need them separately
     * (presentation attributes and `style=""` have distinct cascade priority).
     */
    internal fun readPresentationOnly(): Style {
        var style = Style()
        for (handler in styleHandlers) {
            // CSS-only properties (mix-blend-mode, isolation) have no
            // presentation-attribute form: a bare `mix-blend-mode="..."`
            // attribute must NOT set them. Skip them here; they remain in the
            // by-name lookup so the `style=""` path and the CSS cascade still
            // apply them.
            if (handler.cssOnly) {
                continue
            }
            val raw = attribute(handler.cssName) ?: continue
            // An attribute is never a piece that a splitter cut out of a longer text.
            val followsDataUri = false
            style = handler.apply(style, raw, followsDataUri) { "${handler.cssName}=\"${raw.issueValue()}\"" }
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
        return parseStyleDeclarations(stripStyleAttributeComments(styleRaw))
    }

    // Package-internal accessor for the CSS cascade (applyCssDeclarationsTo).
    internal fun lookupStyleHandler(cssName: String): StyleDeclHandler? = styleHandlersByName[cssName]

    /**
     * Folds one declared value for a single presentation property onto a
     * [Style]. [described] builds the bounded, human-readable form used in
     * warnings (`fill="red"` for a presentation attribute, `fill: red` for a
     * style declaration), so one handler serves both surfaces. With
     * [followsDataUri] set (see [StyleDeclaration]) no piece of the value may
     * be quoted either.
     *
     * Package-internal (not private) so that the package-level
     * [applyCssDeclarationsTo] can invoke handlers retrieved via
     * [lookupStyleHandler] without going through a wrapper lambda.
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
        internal val apply: (acc: Style, value: String, followsDataUri: Boolean, described: () -> String) -> Style,
    )

    /**
     * A handler whose value parses with [parse] and writes through [set].
     * `inherit` and an unparseable value both unset the property (the
     * cascade then resolves it to the parent's); only the latter warns.
     */
    private fun <T> styleProp(
        cssName: String,
        set: (Style, T?) -> Style,
        parse: (String) -> T?,
        cssOnly: Boolean = false,
    ) = StyleDeclHandler(cssName, cssOnly) { acc, value, _, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else {
            val parsed = parse(value)
            if (parsed == null) {
                warnUnparseable(described)
            }
            set(acc, parsed)
        }
    }

    /**
     * The `fill`/`stroke` paint handler — like [styleProp], but a `url(#id)`
     * reference carries its `<color>`/`none` fallback on [Paint.Ref.fallback]
     * (honored at paint resolution), so no fallback warning is emitted here.
     */
    private fun paintProp(
        cssName: String,
        set: (Style, Paint?) -> Style,
    ) = StyleDeclHandler(cssName) { acc, value, _, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else {
            val result = parseSvgPaint(value)
            if (result.paint == null) {
                warnUnparseable(described)
            }
            set(acc, result.paint)
        }
    }

    /**
     * Shared handler for generic `url(#ref)` properties: `url(#id)` keeps
     * the bare id, `none`/`inherit` unset without warning, anything else
     * warns and unsets.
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
    ) = StyleDeclHandler(cssName) { acc, value, _, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    set(acc, parsed.id)
                }

                ClipRefParse.None -> {
                    set(acc, null)
                }

                ClipRefParse.Invalid -> {
                    warnUnparseable(described)
                    set(acc, null)
                }
            }
        }
    }

    /**
     * The `marker` SHORTHAND handler: one `url(#id)` / `none`
     * value fanned out to all three of `marker-start`, `marker-mid`, and
     * `marker-end`. Reuses the shared `url(#ref)` grammar via [parseSvgClipRef]
     * (like [urlRefProp]): `url(#id)` sets all three to the bare id;
     * `none`/`inherit` unset all three (no warning for `none`); anything else
     * warns and unsets all three.
     *
     * The CSS marker shorthand has no per-vertex form — it always writes the
     * same value to the three longhands. A subsequent `marker-start`/`-mid`/
     * `-end` longhand declaration in the same `style=""` block overrides per the
     * normal last-wins cascade (the longhands are registered after this handler).
     */
    private fun markerShorthandProp(cssName: String) =
        StyleDeclHandler(cssName) { acc, value, _, described ->
            if (isInherit(value)) {
                acc.copy(markerStart = null, markerMid = null, markerEnd = null)
            } else {
                when (val parsed = parseSvgClipRef(value)) {
                    is ClipRefParse.Ref -> {
                        acc.copy(markerStart = parsed.id, markerMid = parsed.id, markerEnd = parsed.id)
                    }

                    ClipRefParse.None -> {
                        acc.copy(markerStart = null, markerMid = null, markerEnd = null)
                    }

                    ClipRefParse.Invalid -> {
                        warnUnparseable(described)
                        acc.copy(markerStart = null, markerMid = null, markerEnd = null)
                    }
                }
            }
        }

    /**
     * The `clip-path` handler. Widened from the shared `url(#ref)` path
     * so it produces a
     * [com.parsleyj.vektor.core.style.ClipPathValue]:
     * - `url(#id)` → [com.parsleyj.vektor.core.style.ClipPathValue.Ref];
     * - `none`/`inherit` → unset (null), no warning;
     * - a CSS `<basic-shape>` function (`circle(`/`ellipse(`/`inset(`/
     *   `polygon(`/`path(`) → [parseSvgBasicShapeClip], which parses the
     *   function body and optional `<geometry-box>` keyword into a
     *   [com.parsleyj.vektor.core.style.ClipPathValue.Shape]; warns and
     *   leaves the property unset on any parse failure;
     * - anything else → warn and unset.
     *
     * `filter` deliberately does NOT use this handler — see [filterProp].
     */
    private fun clipPathProp(
        cssName: String,
        set: (Style, ClipPathValue?) -> Style,
    ) = StyleDeclHandler(cssName) { acc, value, _, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else if (isBasicShapeClip(value)) {
            val parsed = parseSvgBasicShapeClip(value)
            if (parsed == null) {
                warnUnparseable(described)
            }
            set(acc, parsed)
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    set(acc, ClipPathValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    set(acc, null)
                }

                ClipRefParse.Invalid -> {
                    warnUnparseable(described)
                    set(acc, null)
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
     *   that would otherwise cascade in; no warning);
     * - `inherit` → unset (`null`), no warning;
     * - anything else → warn and unset.
     *
     * Reuses the shared `url(#ref)` grammar via [parseSvgClipRef]. The CSS
     * `mask` shorthand (image layers, position, etc.) is NOT currently
     * supported — only the SVG `url(#id)` / `none` reference forms.
     */
    private fun maskProp(
        cssName: String,
        set: (Style, MaskValue?) -> Style,
    ) = StyleDeclHandler(cssName) { acc, value, _, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    set(acc, MaskValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    set(acc, MaskValue.None)
                }

                ClipRefParse.Invalid -> {
                    warnUnparseable(described)
                    set(acc, null)
                }
            }
        }
    }

    /**
     * The `filter` property handler. Produces a
     * [com.parsleyj.vektor.core.style.FilterValue]:
     *
     * - `inherit` / `none` → unset (`null`), no warning.
     * - Value starting with `url(` → [com.parsleyj.vektor.core.style.FilterValue.Ref]
     *   carrying the bare fragment id (via [parseSvgClipRef]); an unresolvable
     *   `url()` warns and unsets.
     * - Anything else → treated as a CSS `<filter-function-list>` and passed to
     *   [parseCssFilterFunctions]; a successful parse wraps the resulting primitive
     *   list as [com.parsleyj.vektor.core.style.FilterValue.Inline]; a failed parse
     *   warns and unsets.
     *
     * **Gotcha — url-prefix dispatch:** only the leading `url(` token determines
     * the branch. A value that starts with `url(` is always treated as a `Ref`,
     * even if additional function tokens follow — mixed `url()+function` forms are
     * not currently composited.
     */
    private fun filterProp(
        cssName: String,
        set: (Style, FilterValue?) -> Style,
    ) = StyleDeclHandler(cssName) { acc, value, followsDataUri, described ->
        if (isInherit(value)) {
            set(acc, null)
        } else if (value.trim().startsWith(CSS_URL_PREFIX)) {
            when (val parsed = parseSvgClipRef(value)) {
                is ClipRefParse.Ref -> {
                    set(acc, FilterValue.Ref(parsed.id))
                }

                ClipRefParse.None -> {
                    set(acc, null)
                }

                ClipRefParse.Invalid -> {
                    warnUnparseable(described)
                    set(acc, null)
                }
            }
        } else if (value.trim() == NONE_KEYWORD) {
            set(acc, null)
        } else {
            val primitives =
                parseCssFilterFunctions(value) { message ->
                    // [message] quotes a function name or an argument, which can be a piece of a data URI's payload.
                    if (followsDataUri || value.holdsDataUri()) {
                        warn("unreadable CSS filter function in or after a data URI; ignoring whole filter")
                    } else {
                        warn(message)
                    }
                }
            if (primitives == null) {
                warnUnparseable(described)
                set(acc, null)
            } else {
                set(acc, FilterValue.Inline(primitives))
            }
        }
    }

    private fun warnUnparseable(described: () -> String) {
        warn("could not parse ${described()}; treating as unset")
    }
}

/** The `inherit` keyword unsets a property (case-sensitive, lowercase per SVG). */
internal fun isInherit(raw: String): Boolean = raw.trim() == INHERIT_KEYWORD

/**
 * Fold [decls] onto [base], coercing each value through the [reader]'s
 * handler table. Emits [warn] for any unknown property name; the
 * accumulated style is left unchanged for that declaration. Last duplicate
 * declaration wins.
 *
 * The single coercion funnel shared by the `style=""` attribute path and
 * the CSS cascade — guaranteeing parity: a CSS property value is coerced
 * exactly as the same value in a `style=""` attribute.
 *
 * @param base the starting [Style] to fold declarations on top of.
 * @param decls the ordered declarations to apply.
 * @param reader the [StyleAttributeReader] whose handler table is used.
 * @param warn called for each unknown property name.
 */
internal fun applyCssDeclarationsTo(
    base: Style,
    decls: List<StyleDeclaration>,
    reader: StyleAttributeReader,
    warn: (message: String) -> Unit,
): Style {
    var acc = base
    for (decl in decls) {
        val handler = reader.lookupStyleHandler(decl.property)
        acc =
            if (handler != null) {
                handler.apply(acc, decl.value, decl.followsDataUri) {
                    "${decl.property}: ${issueFragment(decl.value, decl.followsDataUri)}"
                }
            } else {
                warn("unknown style property '${issueFragment(decl.property, decl.followsDataUri)}'; skipped")
                acc
            }
    }
    return acc
}
