package com.parsleyj.vektor.parser.internal.inbound.svg.css

/**
 * The elements that are open at the cursor, with what selectors see of them. Rules reach the nodes of the
 * tree after it is built. An element that is no node of it, such as a gradient stop or a text run, takes
 * its rules while it is read, and its position from here.
 */
internal class OpenElements {
    /** From the root to the element at the cursor. */
    private val elements = mutableListOf<ElementMatchKey>()

    /** The child that was closed last: of the document, then of each of [elements]. */
    private val lastChildren = mutableListOf<ElementMatchKey?>(null)

    /** The element at the cursor. */
    internal val current: ElementMatchKey get() = elements.last()

    /** All of them, the element at the cursor first. */
    internal fun path(): List<ElementMatchKey> = elements.reversed()

    /** Run [read] with [element] open. */
    internal fun <T> inside(
        element: ElementMatchKey,
        read: () -> T,
    ): T {
        elements += element
        lastChildren += null
        val result = read()
        elements.removeAt(elements.lastIndex)
        lastChildren.removeAt(lastChildren.lastIndex)
        lastChildren[lastChildren.lastIndex] = element
        return result
    }

    /** The position of the element at the cursor, which is [key] with its own declarations. */
    internal fun contextOf(key: ElementMatchKey): ElementContext =
        ElementContext(
            key = key,
            ancestors = elements.dropLast(1).asReversed(),
            precedingSibling = lastChildren[elements.lastIndex],
        )
}
