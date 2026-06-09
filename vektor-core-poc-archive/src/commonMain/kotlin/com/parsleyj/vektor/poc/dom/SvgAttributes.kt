package com.parsleyj.vektor.poc.dom

class SvgAttributes internal constructor(initial: Map<String, String> = emptyMap()) {
    private val map = LinkedHashMap<String, String>(initial)
    internal var owner: SvgNode? = null

    operator fun get(name: String): String? = map[name]
    fun contains(name: String): Boolean = map.containsKey(name)
    val names: Set<String> get() = map.keys
    fun snapshot(): Map<String, String> = map.toMap()

    internal fun setSilently(name: String, value: String?) {
        if (value == null) map.remove(name) else map[name] = value
    }

    internal fun setAndEmit(name: String, value: String?) {
        val old = map[name]
        if (old == value) return
        if (value == null) map.remove(name) else map[name] = value
        owner?.let { it.emitChange(DomChange.AttrSet(it, name, old, value)) }
    }
}
