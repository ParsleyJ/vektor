package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.style.Style

/**
 * One CSS simple selector — the atoms a compound selector is built from.
 *
 * A closed set (no combinators, no pseudo-classes in the supported subset): the
 * universal selector, a type (tag-name) selector, a class selector, and an
 * id selector. Modeled as a `sealed interface` so every match/specificity
 * site dispatches with an exhaustive `when`.
 */
internal sealed interface CssSimpleSelector

/** `*` — matches every element. Contributes nothing to specificity. */
internal data object UniversalSelector : CssSimpleSelector

/** `tag` — matches elements whose tag name equals [tag] (e.g. `rect`, `circle`). */
internal data class TypeSelector(
    val tag: String,
) : CssSimpleSelector

/** `.name` — matches elements carrying [className] in their `class` attribute. */
internal data class ClassSelector(
    val className: String,
) : CssSimpleSelector

/** `#id` — matches the element whose `id` attribute equals [id]. */
internal data class IdSelector(
    val id: String,
) : CssSimpleSelector

/**
 * The comparison operator of an `[attr]` / `[attr=value]` attribute selector.
 *
 * Only presence ([Exists]) and exact-equality ([Equals]) are supported.
 * Richer matchers (`~=`, `|=`, `^=`, `$=`, `*=`) are not supported — a
 * compound selector containing such a matcher is dropped by the parser.
 */
internal enum class AttrOp {
    /** `[attr]` — the attribute is present, with any value. */
    Exists,

    /** `[attr=value]` — the attribute is present and equals the given value. */
    Equals,
}

/**
 * `[attr]` / `[attr=value]` — matches on the presence or exact value of an
 * arbitrary element attribute.
 *
 * @property attr the attribute name to test (e.g. `data-role`).
 * @property op the comparison operator, or `null` for a malformed/unsupported
 *   matcher captured but not yet classified.
 * @property value the expected value for [AttrOp.Equals], or `null` for
 *   [AttrOp.Exists].
 */
internal data class AttributeSelector(
    val attr: String,
    val op: AttrOp?,
    val value: String?,
) : CssSimpleSelector

/**
 * `:name` — a pseudo-class selector (e.g. `:first-child`, `:hover`).
 *
 * Captured so a compound carrying any pseudo-class still parses. Only
 * `:first-child` is recognised; all other pseudo-class names never match
 * (conservative: selector parses but contributes nothing).
 *
 * @property name the pseudo-class name without its leading colon.
 */
internal data class PseudoClassSelector(
    val name: String,
) : CssSimpleSelector

/**
 * A compound selector: a non-empty conjunction of [CssSimpleSelector]s that
 * all apply to the same element (e.g. `rect.box#main` is type + class + id).
 *
 * Appears as the leaf type in both [CssSelector.Compound] (no combinators)
 * and as the [CssSelector.Complex.right] subject element of a complex selector.
 *
 * @property parts the simple selectors that must all match, in source order.
 */
internal data class CssCompoundSelector(
    val parts: List<CssSimpleSelector>,
)

/**
 * CSS specificity as the (id, class, type) triple of CSS §6.3, ordered
 * lexicographically — ids dominate classes dominate types. The universal
 * selector contributes nothing.
 *
 * Ordering is pure and total, so [compareTo] is implemented here (it is not
 * cascade logic).
 *
 * @property ids the number of id selectors in the compound.
 * @property classes the number of class selectors in the compound.
 * @property types the number of type selectors in the compound.
 */
internal data class Specificity(
    val ids: Int,
    val classes: Int,
    val types: Int,
) : Comparable<Specificity> {
    override fun compareTo(other: Specificity): Int = compareValuesBy(this, other, { it.ids }, { it.classes }, { it.types })
}

/**
 * A single declaration recovered from a `<style>` rule body: a [property]
 * name, its [value] string, and whether it carried `!important`.
 *
 * Mirrors [StyleDeclaration] (the `style=""` shape) but adds the [important]
 * flag, which only author `<style>` rules can express.
 *
 * @property property the longhand CSS property name, trimmed.
 * @property value the declaration value, trimmed (without any `!important`).
 * @property important `true` when the declaration was marked `!important`.
 */
internal data class CssDeclaration(
    val property: String,
    val value: String,
    val important: Boolean,
)

/**
 * One author CSS rule: a [selector], its [declarations], and the
 * [sourceOrder] tie-breaker (later rules win at equal specificity).
 *
 * @property selector the full selector for this rule — either a single
 *   [CssSelector.Compound] or a combinator-joined [CssSelector.Complex].
 * @property declarations the rule body, in source order.
 * @property sourceOrder the rule's 0-based index across all parsed `<style>`
 *   blocks, used to break specificity ties (CSS "order of appearance").
 */
internal data class CssRule(
    val selector: CssSelector,
    val declarations: List<CssDeclaration>,
    val sourceOrder: Int,
)

/**
 * The facts about one element needed to test it against author CSS rules,
 * captured while its START event is current.
 *
 * Carries both the element's matchable identity ([tag]/[svgId]/[classes]/
 * [rawAttributes]) and the two style surfaces that out-rank author rules in
 * the cascade: the already-resolved [presentationStyle] (presentation
 * attributes) and the [inlineDeclarations] from its `style=""` attribute
 * (which beat all author rules regardless of specificity).
 *
 * @property tag the element's tag name (e.g. `rect`).
 * @property svgId the element's `id` attribute, or `null` when absent.
 * @property classes the tokens of the element's `class` attribute, in order.
 * @property rawAttributes all raw attribute values keyed by attribute name,
 *   for attribute-selector matching (`[attr]`, `[attr=value]`). Includes
 *   `id`, `class`, and all other non-style attributes present on the element.
 * @property presentationStyle the style already resolved from presentation
 *   attributes — the base the author cascade merges on top of.
 * @property inlineDeclarations the element's own `style=""` declarations,
 *   which win over every author rule in the cascade.
 */
internal data class ElementMatchKey(
    val tag: String,
    val svgId: String?,
    val classes: List<String>,
    val rawAttributes: Map<String, String>,
    val presentationStyle: Style,
    val inlineDeclarations: List<StyleDeclaration>,
)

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
 */
internal fun parseStyleSheet(
    text: String,
    startOrder: Int,
): List<CssRule> {
    val stripped = stripCssComments(text)
    val rules = mutableListOf<CssRule>()
    var order = startOrder
    var pos = 0
    while (pos < stripped.length) {
        val openBrace = stripped.indexOf('{', pos)
        if (openBrace < 0) break
        val selectorText = stripped.substring(pos, openBrace).trim()
        pos = openBrace + 1
        if (selectorText.startsWith("@")) {
            // Nested at-rule: find the matching closing brace, counting depth.
            val mediaBody = extractBraceBody(stripped, pos)
            pos = mediaBody.second
            if (resolveMediaType(selectorText) != MediaType.Print) {
                // Screen or All: recursively parse the inner rule set.
                val innerRules = parseStyleSheet(mediaBody.first, order)
                rules.addAll(innerRules)
                order += innerRules.size
            }
            // Print or unknown: drop the block.
            continue
        }
        val closeBrace = stripped.indexOf('}', pos)
        if (closeBrace < 0) break
        val declBlock = stripped.substring(pos, closeBrace)
        pos = closeBrace + 1
        val declarations = parseCssDeclarations(declBlock)
        // Expand comma-separated selector list
        val selectorParts = selectorText.split(',')
        for (selectorPart in selectorParts) {
            val trimmed = selectorPart.trim()
            if (trimmed.isEmpty()) continue
            val selector = parseCssSelector(trimmed) ?: continue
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
    val keyword = atRule.removePrefix("@media").trim().lowercase()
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
            val end = text.indexOf("*/", i + 2)
            i = if (end < 0) text.length else end + 2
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
private fun parseCssDeclarations(block: String): List<CssDeclaration> {
    val result = mutableListOf<CssDeclaration>()
    for (chunk in block.split(';')) {
        val colonIdx = chunk.indexOf(':')
        if (colonIdx < 0) continue
        val property = chunk.substring(0, colonIdx).trim()
        if (property.isEmpty()) continue
        val rawValue = chunk.substring(colonIdx + 1).trim()
        val important = rawValue.endsWith("!important")
        val value = if (important) rawValue.dropLast("!important".length).trim() else rawValue
        if (value.isEmpty() && !important) continue
        result.add(CssDeclaration(property, value, important))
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
    if (selector.isBlank()) return null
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
    if (tokens.isEmpty()) return null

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
            token == ">" -> {
                pendingCombinator = CssCombinator.Child
            }

            token == "+" -> {
                pendingCombinator = CssCombinator.AdjacentSibling
            }

            token == " " -> {
                if (pendingCombinator == null) pendingCombinator = CssCombinator.Descendant
            }

            else -> {
                compounds.add(Pair(pendingCombinator, token))
                pendingCombinator = null
            }
        }
        i++
    }
    if (compounds.isEmpty()) return null

    // The first compound has no leading combinator.
    val firstCompound = parseCssCompoundSelector(compounds[0].second) ?: return null
    var result: CssSelector = CssSelector.Compound(firstCompound)
    for (idx in 1 until compounds.size) {
        val (combinator, compText) = compounds[idx]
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
                while (i < selector.length && selector[i].isWhitespace()) i++
            }

            c.isWhitespace() -> {
                if (acc.isNotEmpty()) {
                    tokens.add(acc.toString())
                    acc.clear()
                    tokens.add(" ")
                }
                i++
                while (i < selector.length && selector[i].isWhitespace()) i++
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
    if (acc.isNotEmpty()) tokens.add(acc.toString())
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
 * - `[attr=value]` → [AttributeSelector] with [AttrOp.Equals]
 * - `:pseudo` → [PseudoClassSelector]
 * - Combinations like `rect.a#b[x]:first-child` are parsed left-to-right.
 *
 * Returns `null` for an empty or malformed token.
 */
private fun parseCssCompoundSelector(selector: String): CssCompoundSelector? {
    if (selector.isEmpty()) return null
    if (selector == "*") return CssCompoundSelector(listOf(UniversalSelector))

    val parts = mutableListOf<CssSimpleSelector>()
    val scanner = SelectorScanner(selector)
    while (scanner.hasMore()) {
        val part = scanner.nextSimpleSelector() ?: return null
        parts.add(part)
    }
    return if (parts.isEmpty()) null else CssCompoundSelector(parts)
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
        if (pos >= input.length) return null
        return when (val c = input[pos]) {
            '#' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) null else IdSelector(name)
            }

            '.' -> {
                pos++
                val name = readName()
                if (name.isEmpty()) null else ClassSelector(name)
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
                if (name.isEmpty()) null else PseudoClassSelector(name)
            }

            else -> {
                if (c.isLetter() || c == '_' || c == '-') {
                    val name = readName()
                    if (name.isEmpty()) null else TypeSelector(name)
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
        if (closeIdx < 0) return null
        val body = input.substring(pos, closeIdx).trim()
        pos = closeIdx + 1
        if (body.isEmpty()) return null
        val eqIdx = body.indexOf('=')
        return if (eqIdx < 0) {
            // [attr] — presence only.
            AttributeSelector(attr = body.trim(), op = AttrOp.Exists, value = null)
        } else {
            // [attr=value] — exact match.
            val attr = body.substring(0, eqIdx).trim()
            val value = body.substring(eqIdx + 1).trim()
            if (attr.isEmpty()) null else AttributeSelector(attr = attr, op = AttrOp.Equals, value = value)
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
            if (c == '#' || c == '.' || c == '[' || c == ':' || c.isWhitespace()) break
            pos++
        }
        return input.substring(start, pos)
    }
}

// =============================================================================
// CSS cascade: matching + merge
// =============================================================================

/**
 * Compute the [Specificity] of a [CssSelector] by summing the specificity of
 * every [CssCompoundSelector] it references. Combinators themselves contribute
 * nothing; the universal selector contributes nothing.
 */
private fun specificityOf(selector: CssSelector): Specificity =
    when (selector) {
        is CssSelector.Compound -> {
            specificityOfCompound(selector.compound)
        }

        is CssSelector.Complex -> {
            val leftSpec = specificityOf(selector.left)
            val rightSpec = specificityOfCompound(selector.right)
            Specificity(
                leftSpec.ids + rightSpec.ids,
                leftSpec.classes + rightSpec.classes,
                leftSpec.types + rightSpec.types,
            )
        }
    }

/**
 * Compute the [Specificity] of a [CssCompoundSelector] by counting its
 * id, class, and type simple-selector parts. The universal selector
 * contributes nothing to specificity.
 */
private fun specificityOfCompound(selector: CssCompoundSelector): Specificity {
    val acc = SpecificityAccumulator()
    for (part in selector.parts) {
        acc.accumulate(part)
    }
    return acc.build()
}

/**
 * Accumulates specificity counts across the simple selectors of a compound
 * selector. A small private class per the no-closure-over-mutable-`var`s rule
 * (rather than inline mutable variables inside [specificityOf]).
 */
private class SpecificityAccumulator {
    private var ids: Int = 0
    private var classes: Int = 0
    private var types: Int = 0

    fun accumulate(part: CssSimpleSelector) {
        when (part) {
            is IdSelector -> ids++

            is ClassSelector -> classes++

            // Per CSS §6.3, an attribute selector and a pseudo-class each
            // contribute to the class column. Inert-but-correct: the
            // specificity weighting is final, only `matches` stays stubbed.
            is AttributeSelector -> classes++

            is PseudoClassSelector -> classes++

            is TypeSelector -> types++

            is UniversalSelector -> Unit
        }
    }

    fun build(): Specificity = Specificity(ids, classes, types)
}

/**
 * Return `true` when the full [selector] matches the element described by
 * [context] (including ancestor/sibling structural position for complex selectors).
 */
private fun matches(
    selector: CssSelector,
    context: ElementContext,
): Boolean =
    when (selector) {
        is CssSelector.Compound -> matchesCompound(selector.compound, context.key, context)
        is CssSelector.Complex -> matchesComplex(selector, context)
    }

/**
 * Match a [CssSelector.Complex] against [context]: the [right] compound must
 * match the element itself, and [left] must be satisfied by the element's
 * structural context (ancestors/siblings) per the [combinator].
 */
private fun matchesComplex(
    selector: CssSelector.Complex,
    context: ElementContext,
): Boolean {
    // The right compound must match the element itself.
    if (!matchesCompound(selector.right, context.key, context)) return false
    return when (selector.combinator) {
        CssCombinator.Child -> {
            // Parent (first ancestor) must match the left selector.
            val parent = context.ancestors.firstOrNull() ?: return false
            val parentCtx = ElementContext(parent, context.ancestors.drop(1))
            matches(selector.left, parentCtx)
        }

        CssCombinator.Descendant -> {
            // Any ancestor must satisfy the left selector.
            ancestorMatches(selector.left, context.ancestors)
        }

        CssCombinator.AdjacentSibling -> {
            // The immediately preceding sibling must match left.
            val sibling = context.precedingSibling ?: return false
            val siblingCtx = ElementContext(sibling, context.ancestors)
            matches(selector.left, siblingCtx)
        }
    }
}

/**
 * Return `true` when any ancestor in [ancestors] (nearest first) satisfies [left].
 */
private fun ancestorMatches(
    left: CssSelector,
    ancestors: List<ElementMatchKey>,
): Boolean {
    for (idx in ancestors.indices) {
        val ancestorKey = ancestors[idx]
        val ancestorCtx = ElementContext(ancestorKey, ancestors.drop(idx + 1))
        if (matches(left, ancestorCtx)) return true
    }
    return false
}

/**
 * Return `true` when all simple-selector [parts][CssCompoundSelector.parts]
 * in [compound] match the element described by [key].
 *
 * [context] carries the structural position needed for pseudo-class matching.
 */
private fun matchesCompound(
    compound: CssCompoundSelector,
    key: ElementMatchKey,
    context: ElementContext,
): Boolean {
    for (part in compound.parts) {
        val partMatches =
            when (part) {
                is UniversalSelector -> true
                is TypeSelector -> part.tag == key.tag
                is ClassSelector -> part.className in key.classes
                is IdSelector -> part.id == key.svgId
                is AttributeSelector -> matchesAttribute(part, key)
                is PseudoClassSelector -> matchesPseudoClass(part, context)
            }
        if (!partMatches) return false
    }
    return true
}

/**
 * Match an [AttributeSelector] against the element described by [key].
 * The element's raw attribute values are surfaced via [ElementMatchKey.rawAttributes].
 */
private fun matchesAttribute(
    selector: AttributeSelector,
    key: ElementMatchKey,
): Boolean {
    val attrValue = key.rawAttributes[selector.attr] ?: return false
    return when (selector.op) {
        AttrOp.Exists -> true
        AttrOp.Equals -> attrValue == selector.value
        null -> false
    }
}

/**
 * Match a [PseudoClassSelector] against the structural [context].
 *
 * Supported pseudo-classes:
 * - `:first-child` — the element has no preceding sibling.
 *
 * Any unrecognised pseudo-class never matches (conservative, not speculative).
 */
private fun matchesPseudoClass(
    selector: PseudoClassSelector,
    context: ElementContext,
): Boolean =
    when (selector.name) {
        "first-child" -> context.precedingSibling == null
        else -> false
    }

/**
 * Holds one CSS rule's match result for a single element during the cascade
 * fold: the rule itself (carrying its [CssRule.sourceOrder]) and its
 * pre-computed [specificity], so the fold can compare without re-computing.
 *
 * [specificity] is computed from the rule's [CssSelector] (summing all
 * compound selectors it references).
 */
private class MatchedRule(
    val rule: CssRule,
    val specificity: Specificity,
)

/**
 * Match the author [rules] against an element described by [context] and
 * merge the winning declarations into a [CascadeResult], honouring the CSS cascade:
 *
 * 1. Start from [ElementMatchKey.presentationStyle] (lowest priority).
 * 2. Fold non-`!important` matched CSS declarations ordered by (specificity,
 *    sourceOrder) ascending — later/higher wins last-write.
 *    Declarations whose property is in [NODE_LEVEL_CSS_PROPERTIES] are diverted
 *    to the node-level write channel ([CascadeResult.transform] /
 *    [CascadeResult.geometry]) instead of the [Style] fold.
 * 3. Fold non-`!important` inline [ElementMatchKey.inlineDeclarations] (beat
 *    all author rules), with the same node-level diversion.
 * 4. Fold all `!important` author declarations ordered by (specificity,
 *    sourceOrder) ascending — highest wins.
 *
 * [reader] coerces declaration values using the same coercion path as
 * `style=""` attributes — guaranteeing parity between the two surfaces.
 * Unknown property names that are also not node-level properties emit a
 * [warn] call and are skipped.
 */
internal fun matchAndMerge(
    rules: List<CssRule>,
    context: ElementContext,
    reader: StyleAttributeReader,
    warn: (String) -> Unit,
): CascadeResult {
    val key = context.key
    // Collect all matching rules with their specificity.
    val matched = mutableListOf<MatchedRule>()
    for (rule in rules) {
        if (matches(rule.selector, context)) {
            matched.add(MatchedRule(rule, specificityOf(rule.selector)))
        }
    }
    // Sort by (specificity, sourceOrder) ascending so that later/higher-specificity
    // rules are applied last (last-write wins in the fold).
    matched.sortWith(
        compareBy<MatchedRule> { it.specificity }
            .thenBy { it.rule.sourceOrder },
    )

    // Accumulate node-level properties (last-write wins per property name).
    val nodeLevelAcc = mutableMapOf<String, String>()

    // Step 1: base = presentation attributes.
    var style = key.presentationStyle

    // Step 2: fold non-important author CSS declarations.
    val cascadeFolder = StyleCascadeFolder(style, reader, warn)
    for (matchedRule in matched) {
        for (decl in matchedRule.rule.declarations) {
            if (!decl.important) {
                if (decl.property in NODE_LEVEL_CSS_PROPERTIES) {
                    nodeLevelAcc[decl.property] = decl.value
                } else {
                    cascadeFolder.apply(decl.property, decl.value)
                }
            }
        }
    }
    style = cascadeFolder.result()

    // Step 3: fold non-important inline style="" declarations.
    val inlineFolder = StyleCascadeFolder(style, reader, warn)
    for (decl in key.inlineDeclarations) {
        if (decl.property in NODE_LEVEL_CSS_PROPERTIES) {
            nodeLevelAcc[decl.property] = decl.value
        } else {
            inlineFolder.apply(decl.property, decl.value)
        }
    }
    style = inlineFolder.result()

    // Step 4: fold all !important author declarations (inline decls are
    // StyleDeclaration and carry no !important flag, so only author rules land here).
    val importantFolder = StyleCascadeFolder(style, reader, warn)
    for (matchedRule in matched) {
        for (decl in matchedRule.rule.declarations) {
            if (decl.important) {
                if (decl.property in NODE_LEVEL_CSS_PROPERTIES) {
                    nodeLevelAcc[decl.property] = decl.value
                } else {
                    importantFolder.apply(decl.property, decl.value)
                }
            }
        }
    }
    style = importantFolder.result()

    return CascadeResult(
        style = style,
        transform = nodeLevelAcc["transform"],
        geometry = coerceGeometryUpdates(nodeLevelAcc),
    )
}

/**
 * Folds CSS declarations one at a time onto an accumulated [Style], coercing
 * each value through the shared handler table; emits [warn] for unknown property
 * names, leaving the accumulated style unchanged for that declaration.
 */
private class StyleCascadeFolder(
    private var acc: Style,
    private val reader: StyleAttributeReader,
    private val warn: (String) -> Unit,
) {
    fun apply(
        property: String,
        value: String,
    ) {
        val handler = reader.lookupStyleHandler(property)
        acc =
            if (handler != null) {
                handler.apply(acc, value, "$property: $value")
            } else {
                warn("unknown style property '$property'; skipped")
                acc
            }
    }

    fun result(): Style = acc
}

// =============================================================================
// STR-1 stage 1+2: node-level CSS write channel (transform + geometry)
// =============================================================================

/**
 * The outcome of cascading author CSS onto one element: the resolved
 * presentation [style] plus the node-level properties that do NOT live on
 * [Style] — the element's `transform` and its geometry attributes
 * (`x`, `width`, `cx`, …).
 *
 * Returned by [matchAndMerge]; consumed by [applyCssCascade], which writes
 * each field through the typed document lens API (`Attributes.Style`,
 * `Attributes.Transform`, per-shape geometry lenses such as `SvgRect.Width`).
 *
 * @property style the resolved presentation style after the full cascade.
 * @property transform the cascaded `transform` string, or `null` when no CSS
 *   rule set one. Parsed via `parseSvgTransform` before writing through
 *   `Attributes.Transform`. Malformed values are silently ignored.
 * @property geometry the cascaded geometry declarations, already coerced to
 *   typed [GeometryUpdate]s (#284) — the string→value step happens here, once,
 *   so [SvgParser] only routes them to the per-shape lenses. At most one entry
 *   per property; empty when no geometry property was set or none coerced.
 */
internal data class CascadeResult(
    val style: Style,
    val transform: String? = null,
    val geometry: List<GeometryUpdate> = emptyList(),
)

/**
 * One geometry declaration that won the cascade, carrying its coerced value.
 *
 * A `sealed interface` with one subtype per CSS geometry property, so the
 * per-shape write channel in [SvgParser] dispatches with an exhaustive `when`
 * over types instead of re-parsing raw strings against string keys (#284).
 * Coercion happens exactly once, here in the cascade layer, via
 * [parseSvgNumber]; a value that does not coerce never becomes a
 * [GeometryUpdate] at all and is therefore silently dropped — the same
 * observable outcome as the earlier per-shape parse-and-skip.
 *
 * Gotcha: [Rx]/[Ry] carry a nullable value because `rx`/`ry` additionally
 * accept the keyword `auto` (`value == null`), which is meaningful only on
 * `<ellipse>` (SVG2 §10.4: mirror the other axis). Shapes with no `auto`
 * radius ignore that case.
 */
internal sealed interface GeometryUpdate {
    /** `x: <number>`. */
    data class X(
        val value: Float,
    ) : GeometryUpdate

    /** `y: <number>`. */
    data class Y(
        val value: Float,
    ) : GeometryUpdate

    /** `width: <number>`. */
    data class Width(
        val value: Float,
    ) : GeometryUpdate

    /** `height: <number>`. */
    data class Height(
        val value: Float,
    ) : GeometryUpdate

    /** `rx: <number> | auto` — `null` is the `auto` keyword. */
    data class Rx(
        val value: Float?,
    ) : GeometryUpdate

    /** `ry: <number> | auto` — `null` is the `auto` keyword. */
    data class Ry(
        val value: Float?,
    ) : GeometryUpdate

    /** `cx: <number>`. */
    data class Cx(
        val value: Float,
    ) : GeometryUpdate

    /** `cy: <number>`. */
    data class Cy(
        val value: Float,
    ) : GeometryUpdate

    /** `r: <number>`. */
    data class R(
        val value: Float,
    ) : GeometryUpdate

    /** `x1: <number>`. */
    data class X1(
        val value: Float,
    ) : GeometryUpdate

    /** `y1: <number>`. */
    data class Y1(
        val value: Float,
    ) : GeometryUpdate

    /** `x2: <number>`. */
    data class X2(
        val value: Float,
    ) : GeometryUpdate

    /** `y2: <number>`. */
    data class Y2(
        val value: Float,
    ) : GeometryUpdate
}

/**
 * Coerce the geometry half of the node-level accumulator into typed
 * [GeometryUpdate]s, preserving the accumulator's per-property last-write-wins
 * outcome and its insertion order.
 *
 * Only the winning raw value of each property is coerced (never the losers), so
 * a later unparseable declaration still shadows an earlier valid one exactly as
 * it did when the raw strings travelled to [SvgParser]. `transform` is not a
 * geometry property and is filtered out here.
 */
private fun coerceGeometryUpdates(nodeLevelAcc: Map<String, String>): List<GeometryUpdate> =
    nodeLevelAcc.mapNotNull { (property, raw) -> coerceGeometryUpdate(property, raw) }

/**
 * The CSS property name → [GeometryUpdate] constructor table for the geometry
 * properties whose value is a plain number.
 *
 * `rx`/`ry` are deliberately absent: they also accept the `auto` keyword and go
 * through [coerceRadius] instead. `transform` is absent because it is not a
 * geometry property — its absence here is what filters it out of the geometry
 * channel.
 */
private val NUMERIC_GEOMETRY_UPDATES: Map<String, (Float) -> GeometryUpdate> =
    mapOf(
        "x" to GeometryUpdate::X,
        "y" to GeometryUpdate::Y,
        "width" to GeometryUpdate::Width,
        "height" to GeometryUpdate::Height,
        "cx" to GeometryUpdate::Cx,
        "cy" to GeometryUpdate::Cy,
        "r" to GeometryUpdate::R,
        "x1" to GeometryUpdate::X1,
        "y1" to GeometryUpdate::Y1,
        "x2" to GeometryUpdate::X2,
        "y2" to GeometryUpdate::Y2,
    )

/**
 * Coerce one node-level declaration into a [GeometryUpdate], or `null` when the
 * property is not a geometry property (`transform`) or the value does not parse.
 */
private fun coerceGeometryUpdate(
    property: String,
    raw: String,
): GeometryUpdate? =
    when (property) {
        "rx" -> coerceRadius(raw)?.let { GeometryUpdate.Rx(it.value) }
        "ry" -> coerceRadius(raw)?.let { GeometryUpdate.Ry(it.value) }
        else -> NUMERIC_GEOMETRY_UPDATES[property]?.let { build -> parseSvgNumber(raw)?.let(build) }
    }

/**
 * A coerced `rx`/`ry` value: `auto` (SVG2 §10.4) arrives as a present box
 * holding `null`, an unparseable value as no box at all — the distinction the
 * plain nullable `Float` cannot carry.
 */
private class CoercedRadius(
    val value: Float?,
)

/** Coerce an `rx`/`ry` value, mapping the `auto` keyword to a null radius. */
private fun coerceRadius(raw: String): CoercedRadius? =
    if (raw.trim() == "auto") {
        CoercedRadius(null)
    } else {
        parseSvgNumber(raw)?.let(::CoercedRadius)
    }

/**
 * The single recognition set the cascade consults to route a declaration to a
 * node-level attribute (`transform` or a geometry lens) instead of folding it
 * into [Style].
 *
 * Properties in this set are diverted from the presentation-style fold into
 * [CascadeResult.transform] or [CascadeResult.geometry]; the geometry write
 * channel then applies them via per-shape lenses in [SvgParser].
 */
internal val NODE_LEVEL_CSS_PROPERTIES: Set<String> =
    setOf(
        "transform",
        // Geometry properties (Stage 2):
        "x",
        "y",
        "width",
        "height",
        "rx",
        "ry",
        "cx",
        "cy",
        "r",
        "x1",
        "y1",
        "x2",
        "y2",
    )

// =============================================================================
// STR-1 stage 3: complex selectors + structural context + @media
// =============================================================================

/**
 * A combinator between two compound selectors in a complex selector.
 *
 * The supported combinators are descendant (whitespace), child (`>`), and
 * adjacent sibling (`+`). The general sibling combinator (`~`) is not
 * supported — a selector containing `~` is dropped by the parser.
 */
internal enum class CssCombinator {
    /** ` ` (whitespace) — the right matches a descendant of a left match. */
    Descendant,

    /** `>` — the right matches a direct child of a left match. */
    Child,

    /** `+` — the right matches the element immediately following a left match. */
    AdjacentSibling,
}

/**
 * A full author selector: either a single [Compound] selector or a [Complex]
 * chain of compounds joined by [CssCombinator]s.
 *
 * Modeled as a `sealed interface` so every walk over a selector dispatches with
 * an exhaustive `when`. Each [CssRule] carries one [CssSelector]; the parser
 * builds [Compound] for single-compound selectors and [Complex] for selectors
 * with descendant, child, or adjacent-sibling combinators.
 */
internal sealed interface CssSelector {
    /**
     * A leaf selector wrapping a single [CssCompoundSelector] (no combinators).
     *
     * @property compound the simple-selector conjunction to match.
     */
    data class Compound(
        val compound: CssCompoundSelector,
    ) : CssSelector

    /**
     * A combinator-joined selector: [left] (itself possibly complex) related to
     * the [right] compound by [combinator].
     *
     * Right-recursive so `a b c` parses as `Complex(Complex(a, _, b), _, c)`,
     * matching CSS's right-to-left evaluation.
     *
     * @property left the selector the key element's context must satisfy.
     * @property combinator the relationship between [left] and [right].
     * @property right the compound the key element itself must match.
     */
    data class Complex(
        val left: CssSelector,
        val combinator: CssCombinator,
        val right: CssCompoundSelector,
    ) : CssSelector
}

/**
 * The structural context of one element needed to evaluate complex selectors,
 * attribute selectors, and pseudo-classes against it.
 *
 * Extends the matchable identity in [ElementMatchKey] with the element's
 * position in the tree (its [ancestors], nearest-first, and its
 * [precedingSibling]), enabling evaluation of complex selectors (`>`, `+`,
 * descendant), attribute selectors (`[attr]`), and pseudo-classes (`:pseudo`).
 * Carried separately from [ElementMatchKey] so the simple-selector match path
 * is unaffected.
 *
 * @property key the element's own matchable identity.
 * @property ancestors the element's ancestors, nearest first (parent at index
 *   0); empty for the root.
 * @property precedingSibling the element immediately before this one under the
 *   same parent, or `null` when it is the first child.
 */
internal data class ElementContext(
    val key: ElementMatchKey,
    val ancestors: List<ElementMatchKey> = emptyList(),
    val precedingSibling: ElementMatchKey? = null,
)

/**
 * The media type of an `@media` rule's query, restricted to the Stage 3
 * subset.
 *
 * Only the bare media-type keyword is modeled; media features
 * (`(min-width: …)`, etc.) are out of scope. VeKTor renders to a screen-like
 * surface, so [Screen] and [All] rules apply and [Print] rules are dropped.
 */
internal enum class MediaType {
    /** `@media screen` — applies (VeKTor renders to a screen-like surface). */
    Screen,

    /** `@media print` — does not apply to a screen render. */
    Print,

    /** `@media all` (or no media type) — always applies. */
    All,
}
