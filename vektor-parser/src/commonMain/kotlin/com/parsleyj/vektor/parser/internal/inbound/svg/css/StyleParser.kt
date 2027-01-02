package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgColor
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgOpacity
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlPull

/**
 * What the text of a declared value says. It is read from the text alone, so all elements can share it: what
 * depends on the element, such as `currentColor` or a value to inherit, is still open in it.
 */
internal sealed interface DeclaredValue {
    /** The value of a property that belongs to the [Style]. */
    public sealed interface OfStyle : DeclaredValue

    /** Sets or unsets its property on the style that [applyTo] gets. */
    public class StyleChange(
        public val applyTo: (Style) -> Style,
    ) : OfStyle

    /** Cannot be read. [reason] ends the message about it, with what more is known. */
    public class Unreadable(
        public val reason: String = "",
    ) : OfStyle

    /** The `transform` of an element, or `null` to unset it. */
    public class Transform(
        public val transform: Affine?,
    ) : DeclaredValue

    /** A geometry attribute of an element, or `null` to unset it. */
    public class Geometry(
        public val update: GeometryUpdate?,
    ) : DeclaredValue
}

/**
 * One CSS declaration recovered from a `style=""` attribute or from a
 * `<style>` rule body: a [property] name paired with its [value] string, both
 * ASCII-whitespace-trimmed, and whether it was marked `!important`, which is
 * not part of the [value].
 *
 * Carries no opinion about whether [property] is a known name or [value] is
 * well-formed. The [value] is read when an element first asks for it, and then
 * kept: a rule can match thousands of elements, and its value can be long. Only a
 * value measured with the font sizes or the viewport of the element is read for each of them.
 *
 * [followsDataUri] is `true` when a data URI that is not closed properly was cut before this
 * declaration, which can then be a piece of its payload: no warning may quote it.
 */
internal data class StyleDeclaration(
    val property: String,
    val value: String,
    val important: Boolean = false,
    val followsDataUri: Boolean = false,
) {
    private var declared: DeclaredValue? = null
    private var color: Parsed<Color>? = null
    private var opacity: Parsed<Float>? = null

    /** What the [value] says for an element that has a [Style] and these [sizes]; [reader] knows the [property]. */
    internal fun valueBy(
        reader: StyleAttributeReader,
        sizes: FontSizes,
    ): DeclaredValue {
        declared?.let { return it }
        var isMeasured = false
        val asked =
            FontSizes(
                ofElement = { sizes.own.also { isMeasured = true } },
                ofParent = { sizes.inherited.also { isMeasured = true } },
                ofViewport = { sizes.viewport.also { isMeasured = true } },
            )
        val read = reader.readDeclaredValue(property = property, value = value, sizes = asked)
        if (!isMeasured) {
            declared = read
        }
        return read
    }

    /** The [value] as a colour, for an element without a [Style]; `null` when it is none. */
    internal fun readColor(): Color? = (color ?: Parsed(value = parseSvgColor(raw = value)).also { color = it }).value

    /** The [value] as an opacity, for an element without a [Style]; `null` when it is none. */
    internal fun readOpacity(): Float? =
        (
            opacity ?: Parsed(value = parseSvgOpacity(raw = value)).also {
                opacity = it
            }
        ).value

    /** The result of a parse that was made, `null` too. */
    private class Parsed<T>(
        val value: T?,
    )
}

/**
 * Split a `style=""` attribute body into its longhand CSS declarations, in the
 * order in which they apply: source order, but the `!important` ones last. A
 * rule body of a `<style>` sheet is split the same way: see
 * [CssScanner.readDeclarations].
 *
 * - **Shorthands**: `font` comes as the properties it sets. `marker` and one
 *   that is not supported come as they are.
 * - **No filtering of unknown property names**: recognising and reporting them
 *   is the consumer's job ([DeclarationFolder]).
 * - **Last-one-wins is NOT applied here**: duplicate properties are all
 *   returned; the consumer overrides as it folds them in.
 *
 * @param raw the raw `style` attribute value (already entity-decoded by [XmlPull]).
 */
internal fun parseStyleDeclarations(raw: String): List<StyleDeclaration> =
    CssScanner(raw = raw).readDeclarations(isBlock = false)
