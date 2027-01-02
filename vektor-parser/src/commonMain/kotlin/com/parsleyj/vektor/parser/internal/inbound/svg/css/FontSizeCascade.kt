package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFontSize

internal const val FONT_SIZE_PROPERTY: String = "font-size"
private const val STYLE_ATTRIBUTE = "style"

/**
 * The font size of the element [context] describes, in user units: from the attributes, the `style=""`
 * and the [rules] of the element and its ancestors. A value that cannot be read changes nothing.
 *
 * Each [ElementContext] keeps its font size, so [rules] must be the same in every call for a document.
 */
internal fun fontSizeOf(
    context: ElementContext,
    rules: List<CssRule>,
): Float {
    val unsized = generateSequence(seed = context) { it.parent }.takeWhile { it.fontSize == null }.toList()
    var size = unsized.lastOrNull()?.parent?.fontSize ?: context.fontSize ?: DEFAULT_FONT_SIZE
    for (element in unsized.asReversed()) {
        size = ownFontSize(element = element, rules = rules, inherited = size)
        element.fontSize = size
    }
    return size
}

/** The font size of the [element] itself, whose parent has the size [inherited]. */
private fun ownFontSize(
    element: ElementContext,
    rules: List<CssRule>,
    inherited: Float,
): Float {
    val inline =
        element.key.rawAttributes[STYLE_ATTRIBUTE]
            ?.let(block = ::parseStyleDeclarations)
            .orEmpty()
    val styled =
        ElementContext(
            key = element.key.copy(inlineDeclarations = inline),
            parent = element.parent,
            precedingSibling = element.precedingSibling,
        )
    val sizingRules = rules.filter { rule -> rule.setsFontSize }
    val declared =
        cascadedDeclarations(rules = sizingRules, context = styled).map { it.declaration }.filter {
            it.property ==
                FONT_SIZE_PROPERTY
        }
    val sizes = FontSizes(ofParent = { inherited })
    var size = inherited
    for (value in listOfNotNull(element = element.key.rawAttributes[FONT_SIZE_PROPERTY]) + declared.map { it.value }) {
        size =
            if (clearsProperty(raw = value)) {
                inherited
            } else {
                parseSvgFontSize(raw = value, sizes = sizes) ?: size
            }
    }
    return size
}
