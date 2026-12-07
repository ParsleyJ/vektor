package com.parsleyj.vektor.parser.internal

/**
 * The set of events emitted by [XmlPull].
 *
 * Note that the original POC also reused `END` to signal the
 * synthetic end of a self-closing element. The port drops that
 * pattern: self-closing tags emit `START` with `selfClose = true`
 * and no follow-up `END` is fabricated — the caller is responsible
 * for not stacking the element when [XmlPull.selfClose] is set.
 */
internal enum class XmlEvent { START, END, TEXT, EOF }

/** One attribute (name + already-entity-decoded value) on a start tag. */
internal class XmlAttr(
    val name: String,
    val value: String,
)

/**
 * A tiny pull-style XML tokenizer, ported from the POC with two
 * fixes:
 *
 * 1. **Self-close pop bug fixed at the source.** The POC's pop-on-END
 *    invariant was easy to break (and did break) because XmlPull
 *    fabricated `END` events for `<foo/>` to "balance" the start.
 *    The driver then had to defensively check whether the END
 *    matched the top-of-stack. This port instead exposes
 *    [selfClose] on the START itself, so the driver decides at
 *    START time whether to push or finalize. No synthetic ENDs
 *    flow downstream.
 *
 * 2. **Entity table hoisted.** Named XML entities are looked up via
 *    the module-level [NAMED_ENTITIES] map rather than the
 *    POC's per-call `when` ladder.
 */
internal class XmlPull(
    private val src: String,
) {
    var event: XmlEvent = XmlEvent.EOF
        private set
    var name: String = ""
        private set
    var text: String = ""
        private set

    /**
     * `true` after a [XmlEvent.START] whose source tag was
     * self-closing (`<foo/>`). Reset on every call to [next].
     * Always `false` for non-START events.
     */
    var selfClose: Boolean = false
        private set

    /**
     * Byte offset (into the source string) at which the most recent
     * event begins. Used by the driver to derive [com.parsleyj.vektor.core.SourceLoc].
     */
    var eventOffset: Int = 0
        private set

    /**
     * Byte offset just past the most recent event — i.e. where the
     * next [next] call starts scanning. Paired with [eventOffset],
     * lets the driver slice the raw source of a span of events (used
     * for verbatim `<metadata>` capture).
     */
    val scanOffset: Int get() = pos

    private val attrList = ArrayList<XmlAttr>(8)
    val attributeCount: Int get() = attrList.size

    fun attributeName(i: Int): String = attrList[i].name

    fun attributeValue(i: Int): String = attrList[i].value

    /** Look up an attribute by name on the current START event. */
    fun attribute(name: String): String? {
        for (i in 0 until attrList.size) {
            if (attrList[i].name == name) return attrList[i].value
        }
        return null
    }

    private var pos: Int = 0

    fun next(): XmlEvent {
        attrList.clear()
        selfClose = false
        while (pos < src.length) {
            val c = src[pos]
            if (c == '<') {
                val n = src.getOrNull(pos + 1)
                when {
                    n == '?' -> {
                        skipUntil("?>")
                        continue
                    }

                    n == '!' -> {
                        if (src.startsWith("<!--", pos)) {
                            pos += 4
                            skipUntil("-->")
                            continue
                        }
                        if (src.startsWith("<![CDATA[", pos)) {
                            eventOffset = pos
                            pos += 9
                            val end = src.indexOf("]]>", pos)
                            text =
                                if (end < 0) {
                                    val t = src.substring(pos)
                                    pos = src.length
                                    t
                                } else {
                                    val t = src.substring(pos, end)
                                    pos = end + 3
                                    t
                                }
                            event = XmlEvent.TEXT
                            return event
                        }
                        if (src.startsWith("<!DOCTYPE", pos)) {
                            readDoctype()
                            continue
                        }
                        // Other declaration: skip.
                        skipUntil(">")
                        continue
                    }

                    n == '/' -> {
                        // </name>
                        eventOffset = pos
                        pos += 2
                        val ne = readName()
                        skipSpaces()
                        if (pos < src.length && src[pos] == '>') pos++
                        event = XmlEvent.END
                        name = ne
                        return event
                    }

                    else -> {
                        // <name ...> or <name .../>
                        eventOffset = pos
                        pos++
                        val ne = readName()
                        readAttributes()
                        var isSelfClose = false
                        if (pos < src.length && src[pos] == '/') {
                            isSelfClose = true
                            pos++
                        }
                        if (pos < src.length && src[pos] == '>') pos++
                        event = XmlEvent.START
                        name = ne
                        selfClose = isSelfClose
                        return event
                    }
                }
            } else {
                // Text run until next '<'.
                eventOffset = pos
                val end = src.indexOf('<', pos)
                val raw =
                    if (end < 0) {
                        val t = src.substring(pos)
                        pos = src.length
                        t
                    } else {
                        val t = src.substring(pos, end)
                        pos = end
                        t
                    }
                text = decodeEntities(raw)
                event = XmlEvent.TEXT
                return event
            }
        }
        event = XmlEvent.EOF
        eventOffset = pos
        return event
    }

    private fun skipUntil(needle: String) {
        val idx = src.indexOf(needle, pos)
        pos = if (idx < 0) src.length else idx + needle.length
    }

    /**
     * Skips a `<!DOCTYPE ...>` declaration, recording the internal
     * subset's general `<!ENTITY name "value">` declarations so later
     * `&name;` references in attribute values and text expand (Illustrator
     * exports put `style="&st0;"` on every shape, issue #358).
     */
    private fun readDoctype() {
        val bracket = src.indexOf('[', pos)
        val close = src.indexOf('>', pos)
        if (bracket < 0 || close in 0 until bracket) {
            skipUntil(">")
            return
        }
        // ponytail: a "]>" inside an entity value ends the subset early; fine for real exports.
        val subsetEnd = SUBSET_END.find(src, bracket)
        val subset = src.substring(bracket + 1, subsetEnd?.range?.first ?: src.length)
        for (m in ENTITY_DECL.findAll(subset)) {
            val name = m.groupValues[1]
            if (name in entities) continue // XML: the first declaration binds.
            val value = decodeEntities(m.groupValues[3])
            // Values are stored expanded; the cap stops nested declarations exhausting memory.
            if (value.length <= MAX_ENTITY_LENGTH) entities[name] = value
        }
        pos = subsetEnd?.let { it.range.last + 1 } ?: src.length
    }

    private val entities = HashMap<String, String>()

    private fun skipSpaces() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun readName(): String {
        val start = pos
        while (pos < src.length) {
            val c = src[pos]
            if (c.isWhitespace() || c == '/' || c == '>' || c == '=') break
            pos++
        }
        return src.substring(start, pos)
    }

    private fun readAttributes() {
        while (true) {
            skipSpaces()
            if (pos >= src.length) return
            val c = src[pos]
            if (c == '/' || c == '>') return
            val n = readName()
            skipSpaces()
            if (pos < src.length && src[pos] == '=') {
                pos++
                skipSpaces()
                val quote = if (pos < src.length) src[pos] else ' '
                if (quote == '"' || quote == '\'') {
                    pos++
                    val vStart = pos
                    while (pos < src.length && src[pos] != quote) pos++
                    val raw = src.substring(vStart, pos)
                    if (pos < src.length) pos++
                    attrList += XmlAttr(n, decodeEntities(raw))
                } else {
                    // Unquoted — read to next whitespace, '/' or '>'.
                    val vStart = pos
                    while (pos < src.length && !src[pos].isWhitespace() && src[pos] != '>' && src[pos] != '/') pos++
                    attrList += XmlAttr(n, decodeEntities(src.substring(vStart, pos)))
                }
            } else {
                attrList += XmlAttr(n, "")
            }
        }
    }

    private fun decodeEntities(s: String): String {
        if ('&' !in s) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val semi = s.indexOf(';', i + 1)
                if (semi < 0) {
                    out.append(c)
                    i++
                    continue
                }
                val ent = s.substring(i + 1, semi)
                val replacement = NAMED_ENTITIES[ent] ?: entities[ent] ?: decodeCharRef(ent)
                if (replacement != null) {
                    out.append(replacement)
                    i = semi + 1
                } else {
                    out.append(c)
                    i++
                }
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}

private fun decodeCharRef(ent: String): String? {
    if (!ent.startsWith("#")) return null
    val codeStr = ent.substring(1)
    val code =
        if (codeStr.startsWith("x") || codeStr.startsWith("X")) {
            codeStr.substring(1).toIntOrNull(16)
        } else {
            codeStr.toIntOrNull()
        } ?: return null
    if (code !in 0..0x10FFFF) return null
    return buildString {
        if (code <= 0xFFFF) {
            append(code.toChar())
        } else {
            val n = code - 0x10000
            append(((n shr 10) + 0xD800).toChar())
            append(((n and 0x3FF) + 0xDC00).toChar())
        }
    }
}

/**
 * The XML 1.0 predefined entity set. Module-level (hoisted out of
 * the per-call `when` ladder the POC used).
 */
private val NAMED_ENTITIES: Map<String, String> =
    mapOf(
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "quot" to "\"",
        "apos" to "'",
    )

/** A general entity declaration in a DOCTYPE internal subset (parameter entities don't match). */
private val ENTITY_DECL = Regex("""<!ENTITY\s+([^\s%"']+)\s+(["'])([\s\S]*?)\2\s*>""")

private val SUBSET_END = Regex("""\]\s*>""")

private const val MAX_ENTITY_LENGTH = 65_536
