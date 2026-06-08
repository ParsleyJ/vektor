package com.parsleyj.vektor.poc.parse

internal enum class XmlEvent { START, END, TEXT, EOF }

internal class XmlAttr(val name: String, val value: String)

internal class XmlPull(private val src: String) {
    var event: XmlEvent = XmlEvent.EOF
        private set
    var name: String = ""
        private set
    var text: String = ""
        private set
    private val attrList = ArrayList<XmlAttr>(8)
    val attributeCount: Int get() = attrList.size
    fun attributeName(i: Int): String = attrList[i].name
    fun attributeValue(i: Int): String = attrList[i].value

    private var pos: Int = 0
    private val pendingEnds = ArrayDeque<String>()

    fun next(): XmlEvent {
        attrList.clear()
        if (pendingEnds.isNotEmpty()) {
            event = XmlEvent.END
            name = pendingEnds.removeLast()
            return event
        }
        while (pos < src.length) {
            val c = src[pos]
            if (c == '<') {
                val n = src.getOrNull(pos + 1)
                when {
                    n == '?' -> { skipUntil("?>"); continue }
                    n == '!' -> {
                        if (src.startsWith("<!--", pos)) { pos += 4; skipUntil("-->"); continue }
                        if (src.startsWith("<![CDATA[", pos)) {
                            pos += 9
                            val end = src.indexOf("]]>", pos)
                            text = if (end < 0) {
                                val t = src.substring(pos); pos = src.length; t
                            } else {
                                val t = src.substring(pos, end); pos = end + 3; t
                            }
                            event = XmlEvent.TEXT
                            return event
                        }
                        // <!DOCTYPE ... > or other declaration
                        skipUntil(">")
                        continue
                    }
                    n == '/' -> {
                        // end tag
                        pos += 2
                        val ne = readName()
                        skipSpaces()
                        if (pos < src.length && src[pos] == '>') pos++
                        event = XmlEvent.END
                        name = ne
                        return event
                    }
                    else -> {
                        // start tag
                        pos++
                        val ne = readName()
                        readAttributes()
                        var selfClose = false
                        if (pos < src.length && src[pos] == '/') {
                            selfClose = true
                            pos++
                        }
                        if (pos < src.length && src[pos] == '>') pos++
                        if (selfClose) pendingEnds.addLast(ne)
                        event = XmlEvent.START
                        name = ne
                        return event
                    }
                }
            } else {
                // text run until next '<'
                val end = src.indexOf('<', pos)
                val raw = if (end < 0) {
                    val t = src.substring(pos); pos = src.length; t
                } else {
                    val t = src.substring(pos, end); pos = end; t
                }
                text = decodeEntities(raw)
                event = XmlEvent.TEXT
                return event
            }
        }
        event = XmlEvent.EOF
        return event
    }

    private fun skipUntil(needle: String) {
        val idx = src.indexOf(needle, pos)
        pos = if (idx < 0) src.length else idx + needle.length
    }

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
                    // unquoted — read until whitespace or '>'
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
                if (semi < 0) { out.append(c); i++; continue }
                val ent = s.substring(i + 1, semi)
                val replacement: String? = when (ent) {
                    "amp" -> "&"
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    else -> if (ent.startsWith("#")) {
                        val codeStr = ent.substring(1)
                        val code = if (codeStr.startsWith("x") || codeStr.startsWith("X"))
                            codeStr.substring(1).toIntOrNull(16)
                        else codeStr.toIntOrNull()
                        if (code != null && code in 0..0x10FFFF) buildString {
                            if (code <= 0xFFFF) append(code.toChar())
                            else {
                                val n = code - 0x10000
                                append(((n shr 10) + 0xD800).toChar())
                                append(((n and 0x3FF) + 0xDC00).toChar())
                            }
                        } else null
                    } else null
                }
                if (replacement != null) {
                    out.append(replacement)
                    i = semi + 1
                } else {
                    out.append(c); i++
                }
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }
}
