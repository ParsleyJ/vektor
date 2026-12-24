package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.parser.internal.inbound.svg.dataUriStart
import com.parsleyj.vektor.parser.internal.inbound.svg.endsInDataUri

private const val MEDIA_AT_RULE = "@media"
private const val BLOCK_COMMENT_END = "*/"
private const val IMPORTANT_SUFFIX = "!important"
private const val CHILD_COMBINATOR = ">"
private const val ADJACENT_SIBLING_COMBINATOR = "+"
private const val UNIVERSAL_SELECTOR = "*"

// =============================================================================
// CSS stylesheet parser
// =============================================================================

/**
 * Parse the text of an inline `<style>` block into its [CssRule]s.
 *
 * Tokenizer contract:
 * - Strip CSS block comments before any other processing.
 * - Split into `selectorList { declBlock }` rules on brace pairs.
 * - `@media screen { … }` and `@media all { … }` rules are processed
 *   (VeKTor renders to a screen-like surface); `@media print { … }` and any
 *   unknown at-rule are dropped without parsing.
 * - Other at-rules (`@keyframes`, etc.) are dropped gracefully (the rule is
 *   skipped, no exception).
 * - Comma-separated selector lists are expanded into one [CssRule] per
 *   compound selector so that each rule has a single [CssSelector].
 * - Complex selectors (descendant, child, adjacent-sibling combinators) are
 *   parsed into [CssSelector.Complex]; see [parseCssSelector].
 * - Declarations are split on `;` and `:`, with `!important` stripped per
 *   declaration and carried in [CssDeclaration.important].
 * - Malformed rules (bad selector, missing brace, etc.) are silently
 *   skipped — no exception is thrown.
 * - [sourceOrder] is assigned to each expanded rule starting at [startOrder],
 *   incrementing once per emitted rule (not per comma-part).
 *
 * @param text the raw text content of one `<style>` block.
 * @param startOrder the first [CssRule.sourceOrder] to assign; subsequent
 *   rules get [startOrder]+1, [startOrder]+2, etc.
 * @param startsInDataUri whether an earlier rule's braces cut a data URI open, so that
 *   [text] can be a piece of its payload; see [CssDeclaration.followsDataUri].
 * @param levelsLeft how many levels of nested at-rule blocks are read; a
 *   deeper block is skipped.
 * @param onTooDeep called for each block skipped for its depth.
 */
internal fun parseStyleSheet(
    text: String,
    startOrder: Int,
    startsInDataUri: Boolean = false,
    levelsLeft: Int,
    onTooDeep: () -> Unit,
): List<CssRule> {
    if (levelsLeft < 0) {
        onTooDeep()
        return emptyList()
    }
    val stripped = stripCssComments(text)
    val rules = mutableListOf<CssRule>()
    var order = startOrder
    var dataUriCut = startsInDataUri
    var pos = 0
    while (pos < stripped.length) {
        val openBrace = stripped.indexOf('{', pos)
        if (openBrace < 0) {
            break
        }
        val selectorText = stripped.substring(pos, openBrace).trim()
        pos = openBrace + 1
        if (selectorText.startsWith('@')) {
            // Nested at-rule: find the matching closing brace, counting depth.
            val mediaBody = extractBraceBody(stripped, pos)
            pos = mediaBody.second
            if (resolveMediaType(selectorText) != MediaType.Print) {
                // Screen or All: recursively parse the inner rule set.
                val innerRules = parseStyleSheet(mediaBody.first, order, dataUriCut, levelsLeft - 1, onTooDeep)
                rules.addAll(innerRules)
                order += innerRules.size
            }
            // Print or unknown: drop the block.
            continue
        }
        val closeBrace = stripped.indexOf('}', pos)
        if (closeBrace < 0) {
            break
        }
        val declBlock = stripped.substring(pos, closeBrace)
        pos = closeBrace + 1
        val declarations = parseCssDeclarations(declBlock, dataUriCut)
        dataUriCut = dataUriCut or declBlock.endsInDataUri()
        // Expand comma-separated selector list
        val selectorParts = selectorText.split(',')
        for (selectorPart in selectorParts) {
            val selector = parseCssSelector(selectorPart) ?: continue
            rules.add(CssRule(selector, declarations, order++))
        }
    }
    return rules
}

/**
 * Extract the body of a brace-delimited block starting at [pos] (which must
 * point to the character AFTER the opening `{`). Returns the body string and
 * the position after the matching closing `}`.
 *
 * Tracks nested brace depth so inner `{ … }` blocks are consumed correctly
 * (e.g. `@media screen { rect { fill:red } }`).
 */
private fun extractBraceBody(
    text: String,
    pos: Int,
): Pair<String, Int> {
    var depth = 1
    var i = pos
    while (i < text.length && depth > 0) {
        when (text[i]) {
            '{' -> depth++
            '}' -> depth--
        }
        i++
    }
    return Pair(text.substring(pos, i - 1), i)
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
 * Strip CSS block comments (the `slash-star … star-slash` form) from a raw
 * `style=""` attribute body before its declarations are split, so an inline
 * `style` can carry comments exactly like a `<style>` rule body does.
 *
 * Applies the same comment-removal logic as the `<style>` block path, so
 * both surfaces handle comments identically.
 *
 * @param raw the raw `style` attribute value.
 * @return [raw] with every CSS block comment removed.
 */
internal fun stripStyleAttributeComments(raw: String): String = stripCssComments(raw)

/**
 * Remove CSS block comments from [text]. Nested comments are not valid CSS
 * and are handled by treating the first comment-end sequence after each
 * comment-start as the end — standard CSS behaviour.
 */
private fun stripCssComments(text: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < text.length) {
        if (i + 1 < text.length && text[i] == '/' && text[i + 1] == '*') {
            val end = text.indexOf(BLOCK_COMMENT_END, i + 2)
            i =
                if (end < 0) {
                    text.length
                } else {
                    end + 2
                }
        } else {
            sb.append(text[i])
            i++
        }
    }
    return sb.toString()
}

/**
 * Parse the declaration block body (the text between `{` and `}`) into
 * [CssDeclaration]s. Each `property: value` pair may carry `!important`
 * at the end of the value; a declaration without `:` is dropped.
 */
private fun parseCssDeclarations(
    block: String,
    startsInDataUri: Boolean,
): List<CssDeclaration> {
    val result = mutableListOf<CssDeclaration>()
    val dataUriStart = block.dataUriStart()
    var chunkStart = 0
    for (chunk in block.split(';')) {
        val followsDataUri = startsInDataUri || chunkStart > dataUriStart
        chunkStart += chunk.length + 1
        val colonIdx = chunk.indexOf(':')
        if (colonIdx < 0) {
            continue
        }
        val property = chunk.substring(0, colonIdx).trim()
        if (property.isEmpty()) {
            continue
        }
        val rawValue = chunk.substring(colonIdx + 1).trim()
        val important = rawValue.endsWith(IMPORTANT_SUFFIX)
        val value =
            if (important) {
                rawValue.dropLast(IMPORTANT_SUFFIX.length).trim()
            } else {
                rawValue
            }
        if (value.isEmpty() && !important) {
            continue
        }
        result.add(CssDeclaration(property, value, important, followsDataUri))
    }
    return result
}

/**
 * Parse a full selector string (no commas) into a [CssSelector]. Handles:
 * - Compound selectors (no combinators): wraps in [CssSelector.Compound].
 * - Complex selectors with `>` (child), `+` (adjacent sibling), and whitespace
 *   (descendant) combinators: builds a right-recursive [CssSelector.Complex].
 *
 * Returns `null` on a malformed or empty selector.
 */
private fun parseCssSelector(selector: String): CssSelector? {
    if (selector.isBlank()) {
        return null
    }
    return parseComplexSelector(selector.trim())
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
                val end = selector.indexOf(']', i + 1)
                if (end < 0) {
                    acc.append(selector.substring(i))
                    i = selector.length
                } else {
                    acc.append(selector.substring(i, end + 1))
                    i = end + 1
                }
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
                if (c.isLetter() || c == '_' || c == '-') {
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
        pos++ // consume '['
        val closeIdx = input.indexOf(']', pos)
        if (closeIdx < 0) {
            return null
        }
        val body = input.substring(pos, closeIdx).trim()
        pos = closeIdx + 1
        if (body.isEmpty()) {
            return null
        }
        val eqIdx = body.indexOf('=')
        return if (eqIdx < 0) {
            // [attr] — presence only.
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
            // Surrounding matching quotes are syntax, not part of the value.
            val rawValue = body.substring(eqIdx + 1).trim()
            val quote = rawValue.firstOrNull()
            val quoted = rawValue.length >= 2 && (quote == '"' || quote == '\'') && rawValue.last() == quote
            val value =
                if (quoted) {
                    rawValue.substring(1, rawValue.length - 1)
                } else {
                    rawValue
                }
            if (attr.isEmpty()) {
                null
            } else {
                AttributeSelector(attr = attr, op = op, value = value)
            }
        }
    }

    /**
     * Read identifier characters (letters, digits, `-`, `_`) starting at [pos]
     * until a delimiter (`#`, `.`, `[`, `:`, space) or end-of-input is hit.
     */
    private fun readName(): String {
        val start = pos
        while (pos < input.length) {
            val c = input[pos]
            if (c == '#' || c == '.' || c == '[' || c == ':' || c.isWhitespace()) {
                break
            }
            pos++
        }
        return input.substring(start, pos)
    }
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
