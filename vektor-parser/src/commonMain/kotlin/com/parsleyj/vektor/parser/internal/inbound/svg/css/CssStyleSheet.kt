package com.parsleyj.vektor.parser.internal.inbound.svg.css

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
 * - A block of `@media` whose condition isn't true is dropped; the rules in every
 *   other at-rule block are read like those outside it. An at-rule without a
 *   block, such as `@import`, ends at its `;` and is dropped.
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
 * @param media checks the conditions of `@media`.
 * @param levelsLeft how many levels of nested at-rule blocks are read; a
 *   deeper block is skipped.
 * @param onTooDeep called for each block skipped for its depth.
 */
internal fun parseStyleSheet(
    text: String,
    startOrder: Int,
    media: MediaConditions,
    levelsLeft: Int,
    onTooDeep: () -> Unit,
): List<CssRule> =
    StyleSheetReader(
        text = text,
        startOrder = startOrder,
        media = media,
        onTooDeep = onTooDeep,
    ).read(levelsLeft = levelsLeft)

/** Reads the rules of one style sheet, for [parseStyleSheet]. */
private class StyleSheetReader(
    text: String,
    private val startOrder: Int,
    private val media: MediaConditions,
    private val onTooDeep: () -> Unit,
) {
    private val scanner = CssScanner(raw = text)
    private val rules = mutableListOf<CssRule>()

    fun read(levelsLeft: Int): List<CssRule> {
        readRules(end = "", levelsLeft = levelsLeft)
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
            val prelude = scanner.readUntil(delimiters = preludeEnd, preserveWhitespace = !isAtRule)
            when (scanner.readDelimiter()) {
                '{' -> {
                    if (isAtRule) {
                        readAtRuleBlock(prelude = prelude, levelsLeft = levelsLeft)
                    } else {
                        addRules(selectors = prelude, declarations = scanner.readDeclarations(isBlock = true))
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
        val isAllowed = media.allowBlock(prelude = prelude, followsDataUri = scanner.isDataUriCut)
        if (isAllowed && levelsLeft > 0) {
            readRules(end = BLOCK_END, levelsLeft = levelsLeft - 1)
            return
        }
        if (isAllowed) {
            onTooDeep()
        }
        scanner.skipUntil(delimiters = BLOCK_END)
        scanner.readDelimiter()
    }

    private fun addRules(
        selectors: String,
        declarations: List<StyleDeclaration>,
    ) {
        val list = CssScanner(raw = selectors)
        do {
            val selector = list.readUntil(delimiters = SELECTOR_END, preserveWhitespace = true)
            parseComplexSelector(selector = selector)?.let {
                rules +=
                    CssRule(selector = it, declarations = declarations, sourceOrder = startOrder + rules.size)
            }
        } while (list.readDelimiter() != null)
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
    val tokens = tokenizeSelectorTokens(selector = selector)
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
                compounds.add(element = Pair(first = pendingCombinator, second = token))
                pendingCombinator = null
            }
        }
        i++
    }
    if (compounds.isEmpty()) {
        return null
    }

    // The first compound has no leading combinator.
    val firstCompound = parseCssCompoundSelector(selector = compounds[0].second) ?: return null
    var result: CssSelector = CssSelector.Compound(compound = firstCompound)
    for (idx in 1 until compounds.size) {
        val compound = compounds[idx]
        val combinator = compound.first
        val compText = compound.second
        val right = parseCssCompoundSelector(selector = compText) ?: return null
        val comb = combinator ?: CssCombinator.Descendant
        result = CssSelector.Complex(left = result, combinator = comb, right = right)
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
                    tokens.add(element = acc.toString())
                    acc.clear()
                }
                tokens.add(element = c.toString())
                // Consume surrounding whitespace (don't emit a separate " " token).
                i++
                while (i < selector.length && selector[i].isWhitespace()) {
                    i++
                }
            }

            c.isWhitespace() -> {
                if (acc.isNotEmpty()) {
                    tokens.add(element = acc.toString())
                    acc.clear()
                    tokens.add(element = " ")
                }
                i++
                while (i < selector.length && selector[i].isWhitespace()) {
                    i++
                }
            }

            c == '[' -> {
                // Consume the entire [...] attribute selector as one token.
                val end = closingBracketOf(selector = selector, open = i)
                if (end < 0) {
                    acc.append(selector.substring(startIndex = i))
                    i = selector.length
                } else {
                    acc.append(selector.substring(startIndex = i, endIndex = end + 1))
                    i = end + 1
                }
            }

            c == '\\' -> {
                val end = consumeCssEscape(text = selector, start = i)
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
        tokens.add(element = acc.toString())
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
        return CssCompoundSelector(parts = listOf(element = UniversalSelector))
    }

    val parts = mutableListOf<CssSimpleSelector>()
    val scanner = SelectorScanner(input = selector)
    while (scanner.hasMore()) {
        val part = scanner.nextSimpleSelector() ?: return null
        parts.add(element = part)
    }
    return if (parts.isEmpty()) {
        null
    } else {
        CssCompoundSelector(parts = parts)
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
                    IdSelector(id = name)
                }
            }

            '.' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) {
                    null
                } else {
                    ClassSelector(className = name)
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
                    PseudoClassSelector(name = name)
                }
            }

            else -> {
                if (c.isLetter() || c == '_' || c == '-' || c == '\\') {
                    val name = readName()
                    if (name.isEmpty()) {
                        null
                    } else {
                        TypeSelector(tag = name)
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
        val closeIdx = closingBracketOf(selector = input, open = pos)
        pos++ // consume '['
        if (closeIdx < 0) {
            return null
        }
        val body = input.substring(startIndex = pos, endIndex = closeIdx).trimStart()
        pos = closeIdx + 1
        if (body.isEmpty()) {
            return null
        }
        val eqIdx = body.indexOf(char = '=')
        return if (eqIdx < 0) {
            AttributeSelector(attr = decodeCssEscapes(text = body).trim(), op = AttrOp.Exists, value = null)
        } else {
            // [attr=value], or [attr~=value] etc. when '=' follows an operator char.
            val op = OPERATOR_CHARS[body.getOrNull(index = eqIdx - 1)] ?: AttrOp.Equals
            val nameEnd =
                if (op == AttrOp.Equals) {
                    eqIdx
                } else {
                    eqIdx - 1
                }
            val attr = decodeCssEscapes(text = body.substring(startIndex = 0, endIndex = nameEnd)).trim()
            val value = readAttributeValue(raw = body.substring(startIndex = eqIdx + 1).trimStart()) ?: return null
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
        pos = identifierEnd(text = input, start = start)
        return decodeCssEscapes(text = input.substring(startIndex = start, endIndex = pos))
    }
}

private fun readAttributeValue(raw: String): String? {
    val first = raw.firstOrNull() ?: return null
    if (first in QUOTES) {
        val end = endOfString(text = raw, start = 0, spansLines = false)
        if (raw.getOrNull(index = end) != first || raw.substring(startIndex = end + 1).isNotBlank()) {
            return null
        }
        return decodeCssEscapes(text = raw.substring(startIndex = 1, endIndex = end))
    }
    val end = identifierEnd(text = raw, start = 0)
    if (end == 0 || raw.substring(startIndex = end).isNotBlank()) {
        return null
    }
    return decodeCssEscapes(text = raw.substring(startIndex = 0, endIndex = end))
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
                    if (cssNewlineLength(text = text, pos = pos + 1) > 0) {
                        return pos
                    }
                    consumeCssEscape(text = text, start = pos)
                }

                else -> {
                    return pos
                }
            }
    }
    return pos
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
                val end = endOfString(text = selector, start = pos, spansLines = false)
                if (selector.getOrNull(index = end) != c) {
                    return -1
                }
                pos = end + 1
            }

            c == '\\' -> {
                pos = consumeCssEscape(text = selector, start = pos)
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
