package com.parsleyj.vektor.poc.dom

import androidx.compose.ui.graphics.ImageBitmap

sealed class SvgNode {
    var parent: SvgContainerNode? = null
        internal set

    val attributes: SvgAttributes = SvgAttributes().also { it.owner = this }

    val id: String? get() = attributes["id"]

    abstract val tag: String

    fun setAttribute(name: String, value: String?) {
        attributes.setAndEmit(name, value)
    }

    open fun copyShallow(): SvgNode = error("copyShallow not implemented for $tag")

    internal fun emitChange(change: DomChange) {
        document()?.publish(change)
    }

    fun document(): SvgDocument? {
        var cur: SvgNode? = this
        while (cur != null) {
            if (cur is SvgSvg) return cur.documentRef
            cur = cur.parent
        }
        return null
    }
}

sealed class SvgContainerNode : SvgNode() {
    private val _children = mutableListOf<SvgNode>()
    val children: List<SvgNode> get() = _children

    fun appendChild(node: SvgNode) {
        require(node.parent == null) { "node already has a parent" }
        node.parent = this
        _children += node
        emitChange(DomChange.ChildAdded(this, node, _children.size - 1))
    }

    fun insertChildAt(index: Int, node: SvgNode) {
        require(node.parent == null) { "node already has a parent" }
        node.parent = this
        _children.add(index, node)
        emitChange(DomChange.ChildAdded(this, node, index))
    }

    fun removeChild(node: SvgNode): Boolean {
        val idx = _children.indexOf(node)
        if (idx < 0) return false
        _children.removeAt(idx)
        node.parent = null
        emitChange(DomChange.ChildRemoved(this, node, idx))
        return true
    }

    fun replaceChild(old: SvgNode, new: SvgNode): Boolean {
        val idx = _children.indexOf(old)
        if (idx < 0) return false
        require(new.parent == null) { "new node already has a parent" }
        _children[idx] = new
        old.parent = null
        new.parent = this
        emitChange(DomChange.ChildRemoved(this, old, idx))
        emitChange(DomChange.ChildAdded(this, new, idx))
        return true
    }

    internal fun appendChildSilently(node: SvgNode) {
        node.parent = this
        _children += node
    }
}

class SvgSvg : SvgContainerNode() {
    override val tag: String get() = "svg"
    internal var documentRef: SvgDocument? = null
}

class SvgGroup : SvgContainerNode() {
    override val tag: String get() = "g"
}

class SvgDefs : SvgContainerNode() {
    override val tag: String get() = "defs"
}

class SvgClipPath : SvgContainerNode() {
    override val tag: String get() = "clipPath"
}

class SvgRect : SvgNode() {
    override val tag: String get() = "rect"
}

class SvgCircle : SvgNode() {
    override val tag: String get() = "circle"
}

class SvgEllipse : SvgNode() {
    override val tag: String get() = "ellipse"
}

class SvgLine : SvgNode() {
    override val tag: String get() = "line"
}

class SvgPolygon : SvgNode() {
    override val tag: String get() = "polygon"
}

class SvgPolyline : SvgNode() {
    override val tag: String get() = "polyline"
}

class SvgPath : SvgNode() {
    override val tag: String get() = "path"
}

class SvgUse : SvgNode() {
    override val tag: String get() = "use"
}

class SvgStop : SvgNode() {
    override val tag: String get() = "stop"
}

class SvgLinearGradient : SvgContainerNode() {
    override val tag: String get() = "linearGradient"
}

class SvgRadialGradient : SvgContainerNode() {
    override val tag: String get() = "radialGradient"
}

class SvgText : SvgContainerNode() {
    override val tag: String get() = "text"
    var content: String? = null
        set(value) {
            if (field == value) return
            field = value
            emitChange(DomChange.ContentSet(this, value))
        }
}

class SvgTspan : SvgContainerNode() {
    override val tag: String get() = "tspan"
    var content: String? = null
        set(value) {
            if (field == value) return
            field = value
            emitChange(DomChange.ContentSet(this, value))
        }
}

class SvgImage : SvgNode() {
    override val tag: String get() = "image"
    var bitmap: ImageBitmap? = null
        set(value) {
            if (field === value) return
            field = value
            emitChange(DomChange.ContentSet(this, value))
        }
}

class SvgUnknown(override val tag: String) : SvgContainerNode()
