package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.geometry.Size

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

    /** Open [element], a child of the one at the cursor. */
    internal fun open(element: ElementMatchKey) {
        elements += ElementContext(element, parent = elements.lastOrNull(), precedingSibling = lastChildren.last())
        lastChildren += null
    }

    /** Close the element at the cursor. */
    internal fun close() {
        lastChildren.removeAt(lastChildren.lastIndex)
        lastChildren[lastChildren.lastIndex] = elements.removeAt(elements.lastIndex)
    }

    /** The position of the element at the cursor, which is [key] with its own declarations and measures the [viewport]. */
    internal fun contextOf(
        key: ElementMatchKey,
        viewport: Size?,
    ): ElementContext = ElementContext(key, elements.last().parent, elements.last().precedingSibling, viewport)
}
