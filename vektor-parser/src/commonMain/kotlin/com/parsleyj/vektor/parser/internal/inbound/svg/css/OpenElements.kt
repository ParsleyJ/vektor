package com.parsleyj.vektor.parser.internal.inbound.svg.css

/** The elements that are open at the cursor, with what selectors see of them. */
internal class OpenElements {
    /** From the root to the element at the cursor. */
    private val elements = mutableListOf<ElementContext>()

    /** The child that was closed last: of the document, then of each of [elements]. */
    private val lastChildren = mutableListOf<ElementContext?>(null)

    /** The key of the element at the cursor. */
    internal val current: ElementMatchKey get() = elements.last().key

    /** Run [read] with [element] open. */
    internal fun <T> inside(
        element: ElementMatchKey,
        read: () -> T,
    ): T {
        val context = ElementContext(element, parent = elements.lastOrNull(), precedingSibling = lastChildren.last())
        elements += context
        lastChildren += null
        val result = read()
        elements.removeAt(elements.lastIndex)
        lastChildren.removeAt(lastChildren.lastIndex)
        lastChildren[lastChildren.lastIndex] = context
        return result
    }

    /** The position of the element at the cursor, which is [key] with its own declarations. */
    internal fun contextOf(key: ElementMatchKey): ElementContext =
        ElementContext(key, elements.last().parent, elements.last().precedingSibling)
}
