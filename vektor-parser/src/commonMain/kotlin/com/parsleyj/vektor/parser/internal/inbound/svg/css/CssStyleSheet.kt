package com.parsleyj.vektor.parser.internal.inbound.svg.css

private const val MEDIA_AT_RULE = "@media"
private const val CHILD_COMBINATOR = ">"
private const val ADJACENT_SIBLING_COMBINATOR = "+"
private const val UNIVERSAL_SELECTOR = "*"
private const val SELECTOR_END = ","

// =============================================================================
// CSS stylesheet parser
// =============================================================================

/**
 * Parse the text of an inline `<style>` block into its [CssRule]s.
 *
 * - Comments, and the `<!--` and `-->` around a sheet, are skipped.
 * - `@media print { … }` is dropped; the rules in every other at-rule block are
 *   read like those outside it (VeKTor renders to a screen-like surface). An
 *   at-rule without a block, such as `@import`, ends at its `;` and is dropped.
 * - Comma-separated selector lists are expanded into one [CssRule] per
 *   selector so that each rule has a single [CssSelector].
 * - Complex selectors (descendant, child, adjacent-sibling combinators) are
 *   parsed into [CssSelector.Complex]; see [parseComplexSelector].
 * - Declarations are split as in a `style=""` attribute: see
 *   [CssScanner.readDeclarations].
 * - A rule with a bad selector is silently skipped — no exception is thrown.
 *   The end of the sheet closes the blocks that are still open.
 * - [sourceOrder][CssRule.sourceOrder] is assigned to each expanded rule
 *   starting at [startOrder], incrementing once per emitted rule.
 *
 * @param text the raw text content of one `<style>` block.
 * @param startOrder the first [CssRule.sourceOrder] to assign; subsequent
 *   rules get [startOrder]+1, [startOrder]+2, etc.
 * @param levelsLeft how many levels of nested at-rule blocks are read; a
 *   deeper block is skipped.
 * @param onTooDeep called for each block skipped for its depth.
 */
internal fun parseStyleSheet(
    text: String,
    startOrder: Int,
    levelsLeft: Int,
    onTooDeep: () -> Unit,
): List<CssRule> = StyleSheetReader(text, startOrder, onTooDeep).read(levelsLeft)

/** Reads the rules of one style sheet, for [parseStyleSheet]. */
private class StyleSheetReader(
    text: String,
    private val startOrder: Int,
    private val onTooDeep: () -> Unit,
) {
    private val scanner = CssScanner(text)
    private val rules = mutableListOf<CssRule>()

    fun read(levelsLeft: Int): List<CssRule> {
        readRules(end = "", levelsLeft)
        return rules
    }

    /** Read rules up to the end of the sheet, or up to and with the closing brace that is the [end] of their block. */
    private fun readRules(
        end: String,
        levelsLeft: Int,
    ) {
        while (scanner.skipBlanks()) {
            val isAtRule = scanner.peek() == '@'
            val preludeEnd =
                if (isAtRule) {
                    "{;$end"
                } else {
                    "{$end"
                }
            val prelude = scanner.readUntil(preludeEnd, preserveWhitespace = !isAtRule)
            when (scanner.readDelimiter()) {
                '{' -> {
                    if (isAtRule) {
                        readAtRuleBlock(prelude, levelsLeft)
                    } else {
                        addRules(prelude, scanner.readDeclarations(isBlock = true))
                    }
                }

                '}' -> {
                    return
                }
            }
        }
    }

    private fun readAtRuleBlock(
        prelude: String,
        levelsLeft: Int,
    ) {
        val isPrint = resolveMediaType(prelude) == MediaType.Print
        if (!isPrint && levelsLeft > 0) {
            readRules(end = BLOCK_END, levelsLeft - 1)
            return
        }
        if (!isPrint) {
            onTooDeep()
        }
        scanner.skipUntil(BLOCK_END)
        scanner.readDelimiter()
    }

    private fun addRules(
        selectors: String,
        declarations: List<StyleDeclaration>,
    ) {
        val list = CssScanner(selectors)
        do {
            val selector = list.readUntil(SELECTOR_END, preserveWhitespace = true)
            parseComplexSelector(selector)?.let { rules += CssRule(it, declarations, startOrder + rules.size) }
        } while (list.readDelimiter() != null)
    }
}

/**
 * Resolve the media type from an `@media …` at-rule preamble string.
 *
 * Recognises only the bare media-type keywords `screen`, `print`, and `all`
 * (case-insensitively, after stripping `@media` and surrounding whitespace).
 * Anything else resolves to [MediaType.All] (the conservative fallback — unknown
 * media types are treated as applying, matching browser behaviour for CSS
 * forward-compatibility).
 */
private fun resolveMediaType(atRule: String): MediaType {
    val keyword = atRule.removePrefix(MEDIA_AT_RULE).trim().lowercase()
    return when (keyword) {
        "screen" -> MediaType.Screen

        "print" -> MediaType.Print

        // "all", blank, and any unrecognised keyword all apply (forward-compat).
        else -> MediaType.All
    }
}

/**
 * Parse a complex-selector string into a [CssSelector], splitting on
 * combinator tokens (`>`, `+`, or whitespace sequences) from right to left.
 *
 * Returns `null` when the string is empty or any compound part is malformed.
 */
private fun parseComplexSelector(selector: String): CssSelector? {
    // Tokenize the selector into simple-selector atoms and combinators.
    val tokens = tokenizeSelectorTokens(selector)
    if (tokens.isEmpty()) {
        return null
    }

    // Build right-to-left: evaluate the last compound as the immediate subject,
    // then prepend each combinator+compound pair to form Complex nodes.
    // tokens alternates: compound, combinator, compound, combinator, compound …
    // We build a list of (CssCombinator?, compoundText) pairs, left-to-right,
    // then fold into the CssSelector tree.
    val compounds = mutableListOf<Pair<CssCombinator?, String>>()
    var i = 0
    var pendingCombinator: CssCombinator? = null
    while (i < tokens.size) {
        val token = tokens[i]
        when {
            token == CHILD_COMBINATOR -> {
                pendingCombinator = CssCombinator.Child
            }

            token == ADJACENT_SIBLING_COMBINATOR -> {
                pendingCombinator = CssCombinator.AdjacentSibling
            }

            token == " " -> {
                if (pendingCombinator == null) {
                    pendingCombinator = CssCombinator.Descendant
                }
            }

            else -> {
                compounds.add(Pair(pendingCombinator, token))
                pendingCombinator = null
            }
        }
        i++
    }
    if (compounds.isEmpty()) {
        return null
    }

    // The first compound has no leading combinator.
    val firstCompound = parseCssCompoundSelector(compounds[0].second) ?: return null
    var result: CssSelector = CssSelector.Compound(firstCompound)
    for (idx in 1 until compounds.size) {
        val compound = compounds[idx]
        val combinator = compound.first
        val compText = compound.second
        val right = parseCssCompoundSelector(compText) ?: return null
        val comb = combinator ?: CssCombinator.Descendant
        result = CssSelector.Complex(result, comb, right)
    }
    return result
}

/**
 * Tokenize a CSS selector string into a list of alternating compound-selector
 * tokens and combinator tokens (`">"`, `"+"`, `" "`).
 *
 * Whitespace between non-combinator characters is emitted as a single `" "`
 * token (descendant combinator). An explicit `>` or `+` is its own token and
 * any surrounding whitespace is consumed.
 */
private fun tokenizeSelectorTokens(selector: String): List<String> {
    val tokens = mutableListOf<String>()
    val acc = StringBuilder()
    var i = 0
    while (i < selector.length) {
        val c = selector[i]
        when {
            c == '>' || c == '+' -> {
                if (acc.isNotEmpty()) {
                    tokens.add(acc.toString())
                    acc.clear()
                }
                tokens.add(c.toString())
                // Consume surrounding whitespace (don't emit a separate " " token).
                i++
                while (i < selector.length && selector[i].isWhitespace()) {
                    i++
                }
            }

            c.isWhitespace() -> {
                if (acc.isNotEmpty()) {
                    tokens.add(acc.toString())
                    acc.clear()
                    tokens.add(" ")
                }
                i++
                while (i < selector.length && selector[i].isWhitespace()) {
                    i++
                }
            }

            c == '[' -> {
                // Consume the entire [...] attribute selector as one token.
                val end = closingBracketOf(selector, i)
                if (end < 0) {
                    acc.append(selector.substring(i))
                    i = selector.length
                } else {
                    acc.append(selector.substring(i, end + 1))
                    i = end + 1
                }
            }

            c == '\\' -> {
                val end = consumeCssEscape(selector, i)
                acc.append(selector, i, end)
                i = end
            }

            else -> {
                acc.append(c)
                i++
            }
        }
    }
    if (acc.isNotEmpty()) {
        tokens.add(acc.toString())
    }
    return tokens
}

/**
 * Parse a single compound-selector token (no combinators, no commas) into a
 * [CssCompoundSelector].
 *
 * Supported simple-selector atoms:
 * - `*` → [UniversalSelector]
 * - `tag` → [TypeSelector]
 * - `.class` → [ClassSelector]
 * - `#id` → [IdSelector]
 * - `[attr]` → [AttributeSelector] with [AttrOp.Exists]
 * - `[attr=value]` → [AttributeSelector] with [AttrOp.Equals]; `~=`, `|=`,
 *   `^=`, `$=` and `*=` map to the matching [AttrOp]
 * - `:pseudo` → [PseudoClassSelector]
 * - Combinations like `rect.a#b[x]:first-child` are parsed left-to-right.
 *
 * Returns `null` for an empty or malformed token.
 */
private fun parseCssCompoundSelector(selector: String): CssCompoundSelector? {
    if (selector.isEmpty()) {
        return null
    }
    if (selector == UNIVERSAL_SELECTOR) {
        return CssCompoundSelector(listOf(UniversalSelector))
    }

    val parts = mutableListOf<CssSimpleSelector>()
    val scanner = SelectorScanner(selector)
    while (scanner.hasMore()) {
        val part = scanner.nextSimpleSelector() ?: return null
        parts.add(part)
    }
    return if (parts.isEmpty()) {
        null
    } else {
        CssCompoundSelector(parts)
    }
}

/**
 * Scans a compound-selector string left-to-right, extracting one
 * [CssSimpleSelector] per [nextSimpleSelector] call.
 *
 * Handles `#id`, `.class`, `tag`, `*`, `[attr]`, `[attr=val]`, and `:pseudo`.
 * A small private class (accumulator pattern) rather than a closure over
 * a mutable position variable, per the no-closure-over-mutable-`var`s rule.
 */
private class SelectorScanner(
    private val input: String,
) {
    private var pos: Int = 0

    fun hasMore(): Boolean = pos < input.length

    /**
     * Extract the next simple selector from the current position.
     * Returns `null` on a malformed token (e.g. a stray `.` or `#` with no
     * following name), signalling that the whole compound is unparseable.
     */
    fun nextSimpleSelector(): CssSimpleSelector? {
        if (pos >= input.length) {
            return null
        }
        return when (val c = input[pos]) {
            '#' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) {
                    null
                } else {
                    IdSelector(name)
                }
            }

            '.' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) {
                    null
                } else {
                    ClassSelector(name)
                }
            }

            '*' -> {
                pos++
                UniversalSelector
            }

            '[' -> {
                readAttributeSelector()
            }

            ':' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) {
                    null
                } else {
                    PseudoClassSelector(name)
                }
            }

            else -> {
                if (c.isLetter() || c == '_' || c == '-' || c == '\\') {
                    val name = readName()
                    if (name.isEmpty()) {
                        null
                    } else {
                        TypeSelector(name)
                    }
                } else {
                    null
                }
            }
        }
    }

    /**
     * Read an `[attr]` or `[attr=value]` attribute selector from the current
     * position (which must point at the `[`). Returns `null` on malformed input.
     */
    private fun readAttributeSelector(): AttributeSelector? {
        val closeIdx = closingBracketOf(input, pos)
        pos++ // consume '['
        if (closeIdx < 0) {
            return null
        }
        val body = input.substring(pos, closeIdx).trimStart()
        pos = closeIdx + 1
        if (body.isEmpty()) {
            return null
        }
        val eqIdx = body.indexOf('=')
        return if (eqIdx < 0) {
            AttributeSelector(attr = body.trim(), op = AttrOp.Exists, value = null)
        } else {
            // [attr=value], or [attr~=value] etc. when '=' follows an operator char.
            val op = OPERATOR_CHARS[body.getOrNull(eqIdx - 1)] ?: AttrOp.Equals
            val nameEnd =
                if (op == AttrOp.Equals) {
                    eqIdx
                } else {
                    eqIdx - 1
                }
            val attr = body.substring(0, nameEnd).trim()
            val value = readAttributeValue(body.substring(eqIdx + 1).trimStart()) ?: return null
            if (attr.isEmpty()) {
                null
            } else {
                AttributeSelector(attr = attr, op = op, value = value)
            }
        }
    }

    /** Read a name at [pos], decoding escaped characters before matching. */
    private fun readName(): String {
        val start = pos
        pos = identifierEnd(input, start)
        return decodeCssEscapes(input.substring(start, pos))
    }
}

private fun readAttributeValue(raw: String): String? {
    val first = raw.firstOrNull() ?: return null
    if (first in QUOTES) {
        val end = endOfString(raw, start = 0, spansLines = false)
        if (raw.getOrNull(end) != first || raw.substring(end + 1).isNotBlank()) {
            return null
        }
        return decodeCssEscapes(raw.substring(1, end))
    }
    val end = identifierEnd(raw, start = 0)
    if (end == 0 || raw.substring(end).isNotBlank()) {
        return null
    }
    return decodeCssEscapes(raw.substring(0, end))
}

/** CSS name characters and valid escapes, including whitespace consumed by a hex escape. */
private fun identifierEnd(
    text: String,
    start: Int,
): Int {
    var pos = start
    while (pos < text.length) {
        pos =
            when (text[pos]) {
                in 'a'..'z', in 'A'..'Z', in '0'..'9', in '\u0080'..Char.MAX_VALUE, '-', '_' -> {
                    pos + 1
                }

                '\\' -> {
                    if (cssNewlineLength(text, pos + 1) > 0) {
                        return pos
                    }
                    consumeCssEscape(text, pos)
                }

                else -> {
                    return pos
                }
            }
    }
    return pos
}

private fun decodeCssEscapes(text: String): String {
    val firstEscape = text.indexOf('\\')
    if (firstEscape < 0) {
        return text
    }
    return buildString {
        append(text, 0, firstEscape)
        var pos = firstEscape
        while (pos < text.length) {
            if (text[pos] == '\\') {
                pos = consumeCssEscape(text, pos, this)
            } else {
                append(text[pos++])
            }
        }
    }
}

/** Where the `]` for the `[` at [open] is, which may hold others in quotes; -1 without one. */
private fun closingBracketOf(
    selector: String,
    open: Int,
): Int {
    var pos = open + 1
    while (pos < selector.length) {
        val c = selector[pos]
        when {
            c in QUOTES -> {
                val end = endOfString(selector, pos, spansLines = false)
                if (selector.getOrNull(end) != c) {
                    return -1
                }
                pos = end + 1
            }

            c == '\\' -> {
                pos = consumeCssEscape(selector, pos)
            }

            c == ']' -> {
                return pos
            }

            else -> {
                pos++
            }
        }
    }
    return -1
}

/** The character before `=` that turns `[attr=value]` into another [AttrOp]. */
private val OPERATOR_CHARS: Map<Char?, AttrOp> =
    mapOf(
        '~' to AttrOp.Includes,
        '|' to AttrOp.DashMatch,
        '^' to AttrOp.Prefix,
        '$' to AttrOp.Suffix,
        '*' to AttrOp.Substring,
    )
