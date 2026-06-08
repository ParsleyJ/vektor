package com.parsleyj.vektor.poc.dom

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

class SvgDocument(val root: SvgSvg) {

    private val _changes = MutableSharedFlow<DomChange>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val changes: SharedFlow<DomChange> = _changes

    init {
        root.documentRef = this
    }

    internal fun publish(change: DomChange) {
        _changes.tryEmit(change)
    }

    fun getElementById(id: String): SvgNode? = findById(root, id)

    private fun findById(node: SvgNode, id: String): SvgNode? {
        if (node.id == id) return node
        if (node is SvgContainerNode) {
            for (child in node.children) {
                val found = findById(child, id)
                if (found != null) return found
            }
        }
        return null
    }

    fun walk(visit: (SvgNode) -> Unit) {
        walkInternal(root, visit)
    }

    private fun walkInternal(node: SvgNode, visit: (SvgNode) -> Unit) {
        visit(node)
        if (node is SvgContainerNode) node.children.forEach { walkInternal(it, visit) }
    }
}
