package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.Size

private const val SPACE_ATTRIBUTE = "xml:space"
private const val PRESERVE = "preserve"

/** The elements that are open at the cursor, with what selectors see of them. */
internal class OpenElements {
    /** From the root to the element at the cursor. */
    private val elements = mutableListOf<ElementContext>()

    /** The child that was closed last: of the document, then of each of [elements]. */
    private val lastChildren = mutableListOf<ElementContext?>(null)

    /** The key of the element at the cursor. */
    internal val current: ElementMatchKey get() = elements.last().key

    /** The position of the element at the cursor. */
    internal val currentContext: ElementContext get() = elements.last()

    /** What the nearest `xml:space` says about the character data at the cursor. */
    internal val keepsSpaces: Boolean
        get() =
            generateSequence(seed = currentContext) { it.parent }
                .firstNotNullOfOrNull { it.key.rawAttributes[SPACE_ATTRIBUTE] } == PRESERVE

    /** Open [element], a child of the one at the cursor. */
    internal fun open(element: ElementMatchKey) {
        elements +=
            ElementContext(key = element, parent = elements.lastOrNull(), precedingSibling = lastChildren.last())
        lastChildren += null
    }

    /** Close the element at the cursor. */
    internal fun close() {
        lastChildren.removeAt(index = lastChildren.lastIndex)
        lastChildren[lastChildren.lastIndex] = elements.removeAt(index = elements.lastIndex)
    }

    /** The position of the element at the cursor, which is [key] with its own declarations and measures the [viewport]. */
    internal fun contextOf(
        key: ElementMatchKey,
        viewport: Size?,
    ): ElementContext =
        ElementContext(
            key = key,
            parent = elements.last().parent,
            precedingSibling = elements.last().precedingSibling,
            viewport = viewport,
        )
}
