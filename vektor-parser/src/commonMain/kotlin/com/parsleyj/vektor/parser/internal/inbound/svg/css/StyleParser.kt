package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseLengthInUserUnits
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPaint
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlPull

/**
 * One CSS declaration recovered from a `style=""` attribute or from a
 * `<style>` rule body: a [property] name paired with its [value] string, both
 * ASCII-whitespace-trimmed, and whether it was marked `!important`, which is
 * not part of the [value].
 *
 * Carries no opinion about whether [property] is a known name or [value] is
 * well-formed; both are passed directly to the per-property coercion
 * functions (e.g. [parseSvgPaint], [parseLengthInUserUnits]).
 *
 * [followsDataUri] is `true` when a data URI that is not closed properly was cut before this
 * declaration, which can then be a piece of its payload: no warning may quote it.
 */
internal data class StyleDeclaration(
    val property: String,
    val value: String,
    val important: Boolean = false,
    val followsDataUri: Boolean = false,
)

/**
 * Split a `style=""` attribute body into its longhand CSS declarations, in the
 * order in which they apply: source order, but the `!important` ones last. A
 * rule body of a `<style>` sheet is split the same way: see
 * [CssScanner.readDeclarations].
 *
 * - **Longhand only**: shorthands (e.g. `font`) are not expanded — they simply
 *   arrive as unknown property names and the consumer warns.
 * - **No filtering of unknown property names**: recognising and reporting them
 *   is the consumer's job ([DeclarationFolder]).
 * - **Last-one-wins is NOT applied here**: duplicate properties are all
 *   returned; the consumer overrides as it folds them in.
 *
 * @param raw the raw `style` attribute value (already entity-decoded by [XmlPull]).
 */
internal fun parseStyleDeclarations(raw: String): List<StyleDeclaration> = CssScanner(raw).readDeclarations(isBlock = false)
