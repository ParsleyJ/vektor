package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.INHERIT_KEYWORD
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader.StyleDeclHandler
import com.parsleyj.vektor.parser.internal.inbound.svg.issueValue

/**
 * Reads an element's style surface — the presentation attributes plus
 * the `style=""` declarations — into a [Style].
 *
 * Every stylable property is described ONCE in the shared [styleHandlers] table; both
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
        val folder = DeclarationFolder(style = presentation, tag = tag, reader = this, sizes = sizes)
        for (declaration in declarations) {
            folder.fold(declaration = declaration, warn = warn)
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
        val presentation =
            authored?.let {
                readPresentationProperty(
                    style = Style(),
                    handler = styleHandlersByName.getValue(key = FILTER_COLOR_SPACE_PROPERTY),
                    raw = it,
                    sizes = FontSizes(),
                )
            }
                ?: Style()
        return readInlineOnto(presentation = presentation, declarations = relevant, tag = null).colorInterpolationLinear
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
            style = readPresentationProperty(style = style, handler = handler, raw = raw, sizes = sizes)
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
        return parseStyleDeclarations(raw = styleRaw)
    }

    // Package-internal accessor for the DeclarationFolder.
    internal fun lookupStyleHandler(cssName: String): StyleDeclHandler? = styleHandlersByName[cssName]

    /** Read the [value] of [property], which is in the table or a node-level one. */
    internal fun readDeclaredValue(
        property: String,
        value: String,
        sizes: FontSizes,
    ): DeclaredValue {
        val whole = withEndClosed(value = value)
        return lookupStyleHandler(cssName = property)?.read?.invoke(whole, sizes)
            ?: readNodeLevelValue(property = property, raw = whole, sizes = sizes)
    }

    private fun readPresentationProperty(
        style: Style,
        handler: StyleDeclHandler,
        raw: String,
        sizes: FontSizes,
    ): Style =
        when (val value = handler.read(withEndClosed(value = raw), sizes)) {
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
}

/** The keywords besides `inherit` that CSS has for every property. */
private const val RESET_KEYWORD_NAMES = "initial unset revert revert-layer"
internal const val FILTER_COLOR_SPACE_PROPERTY: String = "color-interpolation-filters"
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
    return keyword.equals(other = INHERIT_KEYWORD, ignoreCase = true) ||
        RESET_KEYWORDS.any { keyword.equals(other = it, ignoreCase = true) }
}
