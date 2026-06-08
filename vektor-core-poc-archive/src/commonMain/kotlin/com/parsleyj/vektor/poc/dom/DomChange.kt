package com.parsleyj.vektor.poc.dom

sealed class DomChange {
    abstract val node: SvgNode

    data class AttrSet(
        override val node: SvgNode,
        val name: String,
        val old: String?,
        val new: String?,
    ) : DomChange()

    data class ChildAdded(
        val parent: SvgContainerNode,
        val child: SvgNode,
        val index: Int,
    ) : DomChange() {
        override val node: SvgNode get() = parent
    }

    data class ChildRemoved(
        val parent: SvgContainerNode,
        val child: SvgNode,
        val index: Int,
    ) : DomChange() {
        override val node: SvgNode get() = parent
    }

    data class ContentSet(
        override val node: SvgNode,
        val payload: Any?,
    ) : DomChange()
}
