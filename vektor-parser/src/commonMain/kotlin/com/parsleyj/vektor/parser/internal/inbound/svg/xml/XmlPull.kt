package com.parsleyj.vektor.parser.internal.inbound.svg.xml

import com.parsleyj.vektor.parser.internal.inbound.svg.issueName

private const val INITIAL_ATTRIBUTE_CAPACITY = 8
private const val XMLNS_DECLARATION_PREFIX = "xmlns:"
private const val CLOSING_TAG_OPEN = "</"
private const val DOCTYPE_OPEN = "<!DOCTYPE"
private const val DECLARATION_OPEN = "<!"
private const val DECLARATION_END = ">"
private const val PROCESSING_INSTRUCTION_OPEN = "<?"
private const val PROCESSING_INSTRUCTION_END = "?>"
private const val COMMENT_OPEN = "<!--"
private const val COMMENT_END = "-->"
private const val CDATA_OPEN = "<![CDATA["
private const val CDATA_END = "]]>"
private const val HEX_RADIX = 16
private const val MAX_UNICODE_CODE_POINT = 0x10FFFF
private const val MAX_BMP_CODE_POINT = 0xFFFF
private const val FIRST_SUPPLEMENTARY_CODE_POINT = 0x10000
private const val SURROGATE_PAYLOAD_BITS = 10
private const val SURROGATE_PAYLOAD_MASK = 0x3FF
private const val HIGH_SURROGATE_BASE = 0xD800
private const val LOW_SURROGATE_BASE = 0xDC00
private const val ENTITY_DECLARATION_KEYWORD = "ENTITY"
private const val ENTITY_DECLARATION_MIN_TOKENS = 3
private const val PARAMETER_ENTITY_MARKER = "%"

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
    internal val name: String,
    internal val value: String,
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
 *    flow downstream for it.
 *
 * 2. **Entity table hoisted.** Named XML entities are looked up via
 *    the module-level [NAMED_ENTITIES] map rather than the
 *    POC's per-call `when` ladder.
 *
 * Every START that is not self-closing gets exactly one END of its name, in the right order, also in a
 * file whose tags do not match. A closing tag that is one too many gives no event, a misspelt one ends the
 * element that lacks its own, and one of an outer element, like the end of the file, first ends what is
 * open inside it. [onError] is told about each fault, with [eventOffset] at its place.
 */
internal class XmlPull(
    private val src: String,
    private val onError: (message: String) -> Unit,
) {
    private val tags = TagMatcher()
    internal var event: XmlEvent = XmlEvent.EOF
        private set
    internal var name: String = ""
        private set
    internal var text: String = ""
        private set

    /**
     * `true` after a [XmlEvent.START] whose source tag was
     * self-closing (`<foo/>`). Reset on every call to [next].
     * Always `false` for non-START events.
     */
    internal var selfClose: Boolean = false
        private set

    /**
     * Byte offset (into the source string) at which the most recent
     * event begins. Used by the driver to derive [com.parsleyj.vektor.document.SourceLoc].
     */
    internal var eventOffset: Int = 0
        private set

    /**
     * Byte offset just past the most recent event — i.e. where the
     * next [next] call starts scanning. Paired with [eventOffset],
     * lets the driver slice the raw source of a span of events (used
     * for verbatim `<metadata>` capture).
     */
    internal val scanOffset: Int get() = pos

    private val attrList = ArrayList<XmlAttr>(INITIAL_ATTRIBUTE_CAPACITY)

    /**
     * The in-scope `xmlns:prefix` bindings, one entry per open start tag,
     * innermost last. An entry is pushed for every START (self-closing
     * included, whose bindings apply to its own attributes) and popped when
     * that element's END arrives — or at the next [next] call for a
     * self-closing START, which gets no END. [TagMatcher] emits exactly one
     * END per non-self-closing START, innermost first, so the stack stays
     * aligned with the element nesting even in a file whose tags mismatch.
     */
    private val mutableNamespaceScopes: MutableList<Map<String, String>> = mutableListOf()
    internal val namespaceScopes: List<Map<String, String>> get() = mutableNamespaceScopes
    internal val attributeCount: Int get() = attrList.size

    private var pos: Int = 0

    private val entities = HashMap<String, String>()

    private var doctypeSeen = false

    /**
     * Characters still allowed to come from declared-entity expansion,
     * shared by declaration and use, so amplification (billion laughs, or
     * one big entity referenced many times) stays bounded. Once spent,
     * references are left literal.
     */
    private var expansionBudget: Int = EXPANSION_BUDGET

    internal fun attributeName(i: Int): String = attrList[i].name

    internal fun attributeValue(i: Int): String = attrList[i].value

    /** Look up an attribute by name on the current START event. */
    internal fun attribute(name: String): String? {
        for (i in 0 until attrList.size) {
            if (attrList[i].name == name) {
                return attrList[i].value
            }
        }
        return null
    }

    internal fun next(): XmlEvent {
        // The previous event closed its element (an END, or a self-closing
        // START that gets no END): its namespace scope goes out of scope
        // before the next tag is read.
        if ((event == XmlEvent.END || (event == XmlEvent.START && selfClose)) && mutableNamespaceScopes.isNotEmpty()) {
            mutableNamespaceScopes.removeAt(index = mutableNamespaceScopes.lastIndex)
        }
        attrList.clear()
        selfClose = false
        val next = tags.next()
        if (next == XmlEvent.START) {
            mutableNamespaceScopes.add(
                element =
                    attrList
                        .filter { it.name.startsWith(prefix = XMLNS_DECLARATION_PREFIX) }
                        .associate { it.name.removePrefix(prefix = XMLNS_DECLARATION_PREFIX) to it.value },
            )
        }
        return next
    }

    private fun skipUntil(needle: String) {
        val idx = src.indexOf(string = needle, startIndex = pos)
        pos =
            if (idx < 0) {
                src.length
            } else {
                idx + needle.length
            }
    }

    /**
     * Skips a `<!DOCTYPE ...>` declaration, recording the internal
     * subset's general `<!ENTITY name "value">` declarations so later
     * `&name;` references in attribute values and text expand (Illustrator
     * exports put `style="&st0;"` on every shape).
     */
    private fun readDoctype() {
        // Only the first DOCTYPE is scanned, so repeated ones can't rescan to EOF each.
        val bracket =
            if (doctypeSeen) {
                -1
            } else {
                findSubsetStart(src = src, from = pos + DOCTYPE_OPEN.length)
            }
        doctypeSeen = true
        val subset =
            if (bracket < 0) {
                null
            } else {
                scanSubset(src = src, from = bracket + 1)
            }
        if (subset == null) {
            // No internal subset, or an unterminated one: skip as before.
            skipUntil(needle = DECLARATION_END)
            return
        }
        for (entry in subset.entities) {
            val name = entry.first
            val raw = entry.second
            // XML: the first declaration binds. Not yet bound while its own
            // value decodes, so a self-reference stays literal.
            if (name !in entities) {
                entities[name] = decodeEntities(s = withLineFeeds(raw = raw), inAttribute = false)
            }
        }
        pos = subset.end
    }

    private fun skipSpaces() {
        while (pos < src.length && src[pos].isWhitespace()) {
            pos++
        }
    }

    private fun readName(): String {
        val start = pos
        while (pos < src.length) {
            val c = src[pos]
            if (c.isWhitespace() || c == '/' || c == '>' || c == '=') {
                break
            }
            pos++
        }
        return src.substring(startIndex = start, endIndex = pos)
    }

    private fun readAttributes() {
        while (true) {
            skipSpaces()
            if (pos >= src.length) {
                return
            }
            val c = src[pos]
            if (c == '/' || c == '>') {
                return
            }
            val n = readName()
            skipSpaces()
            if (pos < src.length && src[pos] == '=') {
                pos++
                skipSpaces()
                val quote =
                    if (pos < src.length) {
                        src[pos]
                    } else {
                        ' '
                    }
                if (quote == '"' || quote == '\'') {
                    pos++
                    val vStart = pos
                    while (pos < src.length && src[pos] != quote) {
                        pos++
                    }
                    val raw = src.substring(startIndex = vStart, endIndex = pos)
                    if (pos < src.length) {
                        pos++
                    }
                    attrList +=
                        XmlAttr(
                            name = n,
                            value =
                                decodeEntities(
                                    s = spacesForBreaks(text = withLineFeeds(raw = raw)),
                                    inAttribute = true,
                                ),
                        )
                } else {
                    // Unquoted — read to next whitespace, '/' or '>'.
                    val vStart = pos
                    while (pos < src.length && !src[pos].isWhitespace() && src[pos] != '>' && src[pos] != '/') {
                        pos++
                    }
                    attrList +=
                        XmlAttr(
                            name = n,
                            value =
                                decodeEntities(
                                    s = src.substring(startIndex = vStart, endIndex = pos),
                                    inAttribute = true,
                                ),
                        )
                }
            } else {
                attrList += XmlAttr(name = n, value = "")
            }
        }
    }

    /** Decode the references in [s]. The text of a declared entity gets [spacesForBreaks] when it is used [inAttribute]. */
    private fun decodeEntities(
        s: String,
        inAttribute: Boolean,
    ): String {
        if ('&' !in s) {
            return s
        }
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '&') {
                val semi = findReferenceEnd(s = s, from = i + 1)
                if (semi < 0) {
                    out.append(c)
                    i++
                    continue
                }
                val ent = s.substring(startIndex = i + 1, endIndex = semi)
                val declared = withinExpansionBudget(value = entities[ent], budget = expansionBudget)
                if (declared != null) {
                    expansionBudget -= declared.length
                }
                val text =
                    if (inAttribute) {
                        declared?.let(block = ::spacesForBreaks)
                    } else {
                        declared
                    }
                val replacement = NAMED_ENTITIES[ent] ?: text ?: decodeCharRef(ent = ent)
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

    /** Makes events that match from the tags as they stand in the file. */
    private inner class TagMatcher {
        private val reader = EventReader()
        private val open = OpenTags()
        private var isCutOff = false
        private var isOutsideReported = false

        /**
         * For each name how many closing tags the file has too many, or too few when negative, less the faults
         * that were settled before. Only the first fault makes it count, in a second reading of the tags.
         */
        private val surplus: MutableMap<String, Int> by lazy { XmlPull(src = src) {}.tags.count() }

        fun next(): XmlEvent {
            while (true) {
                val tag = reader.closing
                val found =
                    when {
                        tag != null -> close(tag = tag)
                        pos >= src.length -> endOfInput()
                        else -> reader.read()
                    }
                if (found == XmlEvent.START && !selfClose) {
                    open.add(name = name)
                }
                if (found != null) {
                    return found
                }
            }
        }

        private fun count(): MutableMap<String, Int> {
            val counts = HashMap<String, Int>()
            while (pos < src.length) {
                if (reader.read() == XmlEvent.START && !selfClose) {
                    counts.add(name = name, difference = -1)
                }
                reader.closing?.let { counts.add(name = it, difference = 1) }
                reader.closing = null
            }
            return counts
        }

        /** The next END that the closing tag [tag] gives, or `null` when it ends nothing (more). */
        private fun close(tag: String): XmlEvent? {
            val inner = open.innermost
            if (inner == null) {
                skipOutside(tag = tag)
                return null
            }
            if (inner == tag && !isRootEndTooEarly(tag = tag)) {
                reader.closing = null
                return endInnermost(inner = inner)
            }
            val isInnerUnclosed = surplusOf(name = inner) < 0
            if (open.holds(name = tag) && (isInnerUnclosed || surplusOf(name = tag) <= 0)) {
                onError("<${inner.issueName()}> is not closed before </${tag.issueName()}>")
                surplus.add(name = inner, difference = 1)
                return endInnermost(inner = inner)
            }
            reader.closing = null
            surplus.add(name = tag, difference = -1)
            if (!isInnerUnclosed) {
                onError("skipping </${tag.issueName()}>: no element is left for it to close")
                return null
            }
            onError("</${tag.issueName()}> closes <${inner.issueName()}>, which has no closing tag of its own")
            surplus.add(name = inner, difference = 1)
            return endInnermost(inner = inner)
        }

        private fun surplusOf(name: String): Int = surplus.getOrElse(key = name) { 0 }

        /** Whether [tag] would end the root although a later one can. The search spares sound files the count. */
        private fun isRootEndTooEarly(tag: String): Boolean =
            open.isRootInnermost && src.indexOf(string = "$CLOSING_TAG_OPEN$tag", startIndex = pos) >= 0 &&
                surplusOf(name = tag) > 0

        /** [tag] stands before or after the root, where one report says it all. */
        private fun skipOutside(tag: String) {
            reader.closing = null
            if (!isOutsideReported) {
                isOutsideReported = true
                onError("skipping </${tag.issueName()}>: no element is left for it to close")
            }
        }

        private fun endOfInput(): XmlEvent {
            eventOffset = pos
            val inner = open.innermost
            if (inner == null) {
                event = XmlEvent.EOF
                return event
            }
            if (!isCutOff) {
                isCutOff = true
                onError("reached end of input without closing <${inner.issueName()}>")
            }
            return endInnermost(inner = inner)
        }

        private fun endInnermost(inner: String): XmlEvent {
            open.removeInnermost()
            name = inner
            event = XmlEvent.END
            return event
        }
    }

    /** Reads what stands at [pos], one thing at a time. */
    private inner class EventReader {
        /** The name in the closing tag that was read last, until it has ended what it ends. */
        var closing: String? = null

        fun read(): XmlEvent? {
            if (src[pos] != '<') {
                return readTextEvent()
            }
            return when (src.getOrNull(index = pos + 1)) {
                '?' -> {
                    skipUntil(needle = PROCESSING_INSTRUCTION_END)
                    null
                }

                '!' -> {
                    if (src.startsWith(prefix = CDATA_OPEN, startIndex = pos)) {
                        readCdataEvent()
                    } else {
                        skipDeclaration()
                        null
                    }
                }

                '/' -> {
                    readClosingTag()
                    null
                }

                else -> {
                    readStartEvent()
                }
            }
        }

        private fun skipDeclaration() {
            when {
                src.startsWith(prefix = COMMENT_OPEN, startIndex = pos) -> {
                    pos += COMMENT_OPEN.length
                    skipUntil(needle = COMMENT_END)
                }

                src.startsWith(prefix = DOCTYPE_OPEN, startIndex = pos) -> {
                    readDoctype()
                }

                else -> {
                    // Other declaration: skip.
                    skipUntil(needle = DECLARATION_END)
                }
            }
        }

        private fun readCdataEvent(): XmlEvent {
            eventOffset = pos
            pos += CDATA_OPEN.length
            val end = src.indexOf(string = CDATA_END, startIndex = pos)
            text =
                if (end < 0) {
                    val t = src.substring(startIndex = pos)
                    pos = src.length
                    t
                } else {
                    val t = src.substring(startIndex = pos, endIndex = end)
                    pos = end + CDATA_END.length
                    t
                }
            event = XmlEvent.TEXT
            return event
        }

        private fun readClosingTag() {
            // </name>
            eventOffset = pos
            pos += 2
            val ne = readName()
            skipSpaces()
            if (pos < src.length) {
                closing = ne
                if (src[pos] == '>') {
                    pos++
                }
            }
        }

        private fun readStartEvent(): XmlEvent {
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
            if (pos < src.length && src[pos] == '>') {
                pos++
            }
            event = XmlEvent.START
            name = ne
            selfClose = isSelfClose
            return event
        }

        private fun readTextEvent(): XmlEvent {
            // Text run until next '<'.
            eventOffset = pos
            val end = src.indexOf(char = '<', startIndex = pos)
            val raw =
                if (end < 0) {
                    val t = src.substring(startIndex = pos)
                    pos = src.length
                    t
                } else {
                    val t = src.substring(startIndex = pos, endIndex = end)
                    pos = end
                    t
                }
            text = decodeEntities(s = raw, inAttribute = false)
            event = XmlEvent.TEXT
            return event
        }
    }
}

/** The names of the elements that are open, which can be many: a file may nest them without end. */
private class OpenTags {
    private val names = ArrayList<String>()
    private val counts = HashMap<String, Int>()

    val innermost: String? get() = names.lastOrNull()
    val isRootInnermost: Boolean get() = names.size == 1

    fun holds(name: String): Boolean = counts.getOrElse(key = name) { 0 } > 0

    fun add(name: String) {
        names += name
        counts.add(name = name, difference = 1)
    }

    fun removeInnermost() {
        counts.add(name = names.removeAt(names.lastIndex), difference = -1)
    }
}

private fun MutableMap<String, Int>.add(
    name: String,
    difference: Int,
) {
    this[name] = getOrElse(key = name) { 0 } + difference
}

/** [raw] text of the file with one line feed for each CR LF (XML 1.0, section 2.11); [raw] itself when it holds none. */
private fun withLineFeeds(raw: String): String =
    if ('\r' in raw) {
        raw.replace(oldValue = "\r\n", newValue = "\n")
    } else {
        raw
    }

/**
 * [text] of an attribute value with a space for each line break and tab in it (XML 1.0, section 3.3.3); [text]
 * itself when it holds none. A line break or tab written as a character reference is no concern of this: it stays.
 */
internal fun spacesForBreaks(text: String): String =
    if (text.none { it < ' ' }) {
        text
    } else {
        buildString(capacity = text.length) {
            for (c in text) {
                append(
                    when (c) {
                        '\n', '\r', '\t' -> ' '
                        else -> c
                    },
                )
            }
        }
    }

/** Longest entity / char-ref name considered; anything longer stays literal. */
private const val MAX_REFERENCE_NAME_LENGTH: Int = 256

/**
 * Index of the `;` closing a reference whose name starts at [from], or -1
 * when another `&`, the end of [s], or more than [MAX_REFERENCE_NAME_LENGTH]
 * characters come first. Bounded so `&&&…&;` stays linear.
 */
private fun findReferenceEnd(
    s: String,
    from: Int,
): Int {
    val limit = minOf(a = s.length, b = from + MAX_REFERENCE_NAME_LENGTH + 1)
    for (j in from until limit) {
        when (s[j]) {
            ';' -> return j
            '&' -> return -1
        }
    }
    return -1
}

private fun decodeCharRef(ent: String): String? {
    if (!ent.startsWith(char = '#')) {
        return null
    }
    val codeStr = ent.substring(startIndex = 1)
    val code =
        if (codeStr.startsWith(char = 'x') || codeStr.startsWith(char = 'X')) {
            codeStr.substring(startIndex = 1).toIntOrNull(radix = HEX_RADIX)
        } else {
            codeStr.toIntOrNull()
        } ?: return null
    if (code !in 0..MAX_UNICODE_CODE_POINT) {
        return null
    }
    return buildString {
        if (code <= MAX_BMP_CODE_POINT) {
            append(code.toChar())
        } else {
            val n = code - FIRST_SUPPLEMENTARY_CODE_POINT
            append(((n shr SURROGATE_PAYLOAD_BITS) + HIGH_SURROGATE_BASE).toChar())
            append(((n and SURROGATE_PAYLOAD_MASK) + LOW_SURROGATE_BASE).toChar())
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

/** Upper bound on characters produced by declared-entity expansion per document. */
private const val EXPANSION_BUDGET = 4_000_000

/** The declared entity [value] when it fits the remaining expansion [budget], otherwise `null`. */
private fun withinExpansionBudget(
    value: String?,
    budget: Int,
): String? =
    if (value != null && value.length <= budget) {
        value
    } else {
        null
    }

/** The internal general entities (name to raw literal value) of a DOCTYPE, and the offset just past it. */
private class InternalSubset(
    val entities: List<Pair<String, String>>,
    val end: Int,
)

/** A declaration token: a quoted literal (quotes stripped) or a bare word. */
private class DeclToken(
    val text: String,
    val quoted: Boolean,
)

/** Index of the `[` opening the internal subset, scanning the DOCTYPE header from [from]; -1 if none. */
private fun findSubsetStart(
    src: String,
    from: Int,
): Int {
    var i = from
    while (i < src.length) {
        when (src[i]) {
            '"', '\'' -> {
                val close = src.indexOf(char = src[i], startIndex = i + 1)
                if (close < 0) {
                    return -1
                }
                i = close
            }

            '[' -> {
                return i
            }

            '>' -> {
                return -1
            }
        }
        i++
    }
    return -1
}

/**
 * Linear scan of an internal subset starting at [from] (just past `[`) up
 * to its closing `]>`. Returns `null` when the subset is unterminated.
 */
private fun scanSubset(
    src: String,
    from: Int,
): InternalSubset? {
    val found = ArrayList<Pair<String, String>>()
    var i = from
    while (i < src.length) {
        when {
            src[i] == ']' -> {
                var j = i + 1
                while (j < src.length && src[j].isWhitespace()) {
                    j++
                }
                if (j < src.length && src[j] == '>') {
                    return InternalSubset(entities = found, end = j + 1)
                }
                i++
            }

            src.startsWith(prefix = COMMENT_OPEN, startIndex = i) -> {
                val close = src.indexOf(string = COMMENT_END, startIndex = i + COMMENT_OPEN.length)
                if (close < 0) {
                    return null
                }
                i = close + COMMENT_END.length
            }

            src.startsWith(prefix = DECLARATION_OPEN, startIndex = i) ||
                src.startsWith(prefix = PROCESSING_INSTRUCTION_OPEN, startIndex = i) -> {
                val tokens = ArrayList<DeclToken>()
                i = scanDecl(src = src, from = i + 2, out = tokens)
                if (i < 0) {
                    return null
                }
                entityOf(tokens = tokens)?.let(block = found::add)
            }

            else -> {
                i++
            }
        }
    }
    return null
}

/** Tokenizes one markup declaration from [from] into [out]; returns the offset past its `>`, or -1. */
private fun scanDecl(
    src: String,
    from: Int,
    out: MutableList<DeclToken>,
): Int {
    var i = from
    while (i < src.length) {
        val c = src[i]
        when {
            c == '>' -> {
                return i + 1
            }

            c == '"' || c == '\'' -> {
                val close = src.indexOf(char = c, startIndex = i + 1)
                if (close < 0) {
                    return -1
                }
                out += DeclToken(text = src.substring(startIndex = i + 1, endIndex = close), quoted = true)
                i = close + 1
            }

            c.isWhitespace() -> {
                i++
            }

            else -> {
                val start = i
                while (i < src.length && !src[i].isWhitespace() && src[i] != '>' && src[i] != '"' && src[i] != '\'') {
                    i++
                }
                out += DeclToken(text = src.substring(startIndex = start, endIndex = i), quoted = false)
            }
        }
    }
    return -1
}

/** `ENTITY name "value"` as a pair; parameter (`%`) and external (`SYSTEM`/`PUBLIC`) entities give null. */
private fun entityOf(tokens: List<DeclToken>): Pair<String, String>? {
    if (tokens.size < ENTITY_DECLARATION_MIN_TOKENS || tokens[0].quoted ||
        tokens[0].text != ENTITY_DECLARATION_KEYWORD
    ) {
        return null
    }
    val name = tokens[1]
    val value = tokens[2]
    if (name.quoted || name.text == PARAMETER_ENTITY_MARKER || !value.quoted) {
        return null
    }
    return name.text to value.text
}
