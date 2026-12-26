package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParser
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseAbsoluteLength
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaint
import com.parsleyj.vektor.parser.internal.inbound.svg.dataUriStart
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlPull

/**
 * One CSS declaration recovered from a `style=""` attribute: a [property]
 * name paired with its [value] string, both ASCII-whitespace-trimmed.
 *
 * Carries no opinion about whether [property] is a known name or [value] is
 * well-formed; both are passed directly to the per-property coercion
 * functions (e.g. [parseSvgPaint], [parseAbsoluteLength]).
 *
 * [followsDataUri] is `true` when a data URI starts in an earlier declaration of the
 * same text. The splitter also cuts at a `;` inside the URI, so this declaration can
 * be a piece of its payload, and no warning may quote it.
 */
internal data class StyleDeclaration(
    val property: String,
    val value: String,
    val followsDataUri: Boolean,
)

/**
 * Split a `style=""` attribute body into its longhand CSS declarations,
 * in source order.
 *
 * Contract:
 * - Declarations are separated by `;`; each declaration is `name : value`,
 *   split on the **first** `:` only (values may themselves contain `:`,
 *   e.g. `url(...)` has none today but the split must not be greedy).
 * - Both `name` and `value` are trimmed of surrounding ASCII whitespace.
 * - Empty declarations (blank between two `;`, or a trailing `;`) are skipped.
 * - A declaration with no `:` is malformed; it is **dropped here** and the
 *   consumer never sees it (no property/value pair to act on).
 * - **Longhand only**: shorthands (e.g. `font`, `marker`) are not expanded —
 *   they simply arrive as unknown property names and the consumer warns.
 * - **No filtering of unknown property names**: every well-formed `name:value`
 *   pair is returned. Recognising/warning on unknown properties is the
 *   consumer's job ([SvgParser.readStyleAttrs]).
 * - **Last-one-wins is NOT applied here**: duplicate properties are returned
 *   in order; the consumer overrides as it folds them in.
 *
 * @param raw the raw `style` attribute value (already entity-decoded by [XmlPull]).
 * @return the declarations in source order; empty when [raw] is blank.
 */
internal fun parseStyleDeclarations(raw: String): List<StyleDeclaration> {
    val dataUriStart = raw.dataUriStart()
    var chunkStart = 0
    return raw
        .split(';')
        .mapNotNull { chunk ->
            val followsDataUri = chunkStart > dataUriStart
            chunkStart += chunk.length + 1
            val colonIndex = chunk.indexOf(':')
            if (colonIndex < 0) {
                return@mapNotNull null
            }
            val name = chunk.substring(0, colonIndex).trim()
            val value = chunk.substring(colonIndex + 1).trim()
            if (name.isEmpty()) {
                return@mapNotNull null
            }
            StyleDeclaration(name, value, followsDataUri)
        }
}
