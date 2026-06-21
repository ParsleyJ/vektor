package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.style.Style

/**
 * One CSS simple selector — the atoms a compound selector is built from.
 *
 * A closed set (no combinators, no pseudo-classes in the v1 subset): the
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
 * A compound selector: a non-empty conjunction of [CssSimpleSelector]s that
 * all apply to the same element (e.g. `rect.box#main` is type + class + id).
 *
 * The v1 subset has no descendant/child combinators, so a rule's selector is
 * a single compound selector, never a complex one.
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
 * @property selector the compound selector this rule matches against.
 * @property declarations the rule body, in source order.
 * @property sourceOrder the rule's 0-based index across all parsed `<style>`
 *   blocks, used to break specificity ties (CSS "order of appearance").
 */
internal data class CssRule(
    val selector: CssCompoundSelector,
    val declarations: List<CssDeclaration>,
    val sourceOrder: Int,
)

/**
 * The facts about one element needed to test it against author CSS rules,
 * captured while its START event is current.
 *
 * Carries both the element's matchable identity ([tag]/[svgId]/[classes]) and
 * the two style surfaces that out-rank author rules in the cascade: the
 * already-resolved [presentationStyle] (presentation attributes) and the
 * [inlineDeclarations] from its `style=""` attribute (which beat all author
 * rules regardless of specificity).
 *
 * @property tag the element's tag name (e.g. `rect`).
 * @property svgId the element's `id` attribute, or `null` when absent.
 * @property classes the tokens of the element's `class` attribute, in order.
 * @property presentationStyle the style already resolved from presentation
 *   attributes — the base the author cascade merges on top of.
 * @property inlineDeclarations the element's own `style=""` declarations,
 *   which win over every author rule in the cascade.
 */
internal data class ElementMatchKey(
    val tag: String,
    val svgId: String?,
    val classes: List<String>,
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
 * - At-rules (`@media`, `@keyframes`, …) are OUT of v1 scope and are
 *   dropped gracefully (the rule is skipped, no exception).
 * - Comma-separated selector lists are expanded into one [CssRule] per
 *   compound selector so that each rule has a single [CssCompoundSelector].
 * - Compound selectors with a descendant combinator (whitespace between
 *   simple selectors) are OUT of v1 scope and are dropped (the rule
 *   contributes nothing rather than mis-matching).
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
        val closeBrace = stripped.indexOf('}', openBrace + 1)
        if (closeBrace < 0) break
        val selectorText = stripped.substring(pos, openBrace).trim()
        val declBlock = stripped.substring(openBrace + 1, closeBrace)
        pos = closeBrace + 1
        // Skip at-rules
        if (selectorText.startsWith("@")) continue
        val declarations = parseCssDeclarations(declBlock)
        // Expand comma-separated selector list
        val selectorParts = selectorText.split(',')
        for (selectorPart in selectorParts) {
            val trimmed = selectorPart.trim()
            if (trimmed.isEmpty()) continue
            val compound = parseCssCompoundSelector(trimmed) ?: continue
            rules.add(CssRule(compound, declarations, order++))
        }
    }
    return rules
}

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
 * Parse one compound-selector token (no commas) into a [CssCompoundSelector].
 *
 * V1 subset:
 * - `*` → [UniversalSelector]
 * - `tag` → [TypeSelector]
 * - `.class` → [ClassSelector]
 * - `#id` → [IdSelector]
 * - Combinations like `rect.a#b` are parsed by scanning the token left-to-right.
 * - A descendant combinator (whitespace inside the token) means the selector
 *   targets a complex hierarchy that v1 does not support; returns `null` so
 *   the caller can drop the rule gracefully.
 * - An empty token returns `null`.
 */
private fun parseCssCompoundSelector(selector: String): CssCompoundSelector? {
    // Descendant combinators are out-of-scope: whitespace inside the selector
    // means it is a complex selector. Detect and drop.
    if (selector.contains(Regex("\\s"))) return null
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
 * Compute the [Specificity] of a [CssCompoundSelector] by counting its
 * id, class, and type simple-selector parts. The universal selector
 * contributes nothing to specificity.
 */
private fun specificityOf(selector: CssCompoundSelector): Specificity {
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
            is TypeSelector -> types++
            is UniversalSelector -> Unit
        }
    }

    fun build(): Specificity = Specificity(ids, classes, types)
}

/**
 * Return `true` when [selector] matches the element described by [key].
 * All simple parts of the compound must match (conjunction).
 */
private fun matches(
    selector: CssCompoundSelector,
    key: ElementMatchKey,
): Boolean {
    for (part in selector.parts) {
        val partMatches =
            when (part) {
                is UniversalSelector -> true
                is TypeSelector -> part.tag == key.tag
                is ClassSelector -> part.className in key.classes
                is IdSelector -> part.id == key.svgId
            }
        if (!partMatches) return false
    }
    return true
}

/**
 * Holds one CSS rule's match result for a single element during the cascade
 * fold: the rule itself (carrying its [CssRule.sourceOrder]) and its
 * pre-computed [specificity], so the fold can compare without re-computing.
 */
private class MatchedRule(
    val rule: CssRule,
    val specificity: Specificity,
)

/**
 * Match the author [rules] against an element described by [key] and merge the
 * winning declarations into a resolved [Style], honouring the CSS cascade:
 *
 * 1. Start from [ElementMatchKey.presentationStyle] (lowest priority).
 * 2. Fold non-`!important` matched CSS declarations ordered by (specificity,
 *    sourceOrder) ascending — later/higher wins last-write.
 * 3. Fold non-`!important` inline [ElementMatchKey.inlineDeclarations] (beat
 *    all author rules).
 * 4. Fold all `!important` declarations (author + inline combined) ordered by
 *    (specificity, sourceOrder) ascending — highest wins.
 *
 * [reader] coerces declaration values using the same coercion path as
 * `style=""` attributes — guaranteeing parity between the two surfaces.
 * Unknown property names emit a [warn] call and are skipped.
 */
internal fun matchAndMerge(
    rules: List<CssRule>,
    key: ElementMatchKey,
    reader: StyleAttributeReader,
    warn: (String) -> Unit,
): Style {
    // Collect all matching rules with their specificity.
    val matched = mutableListOf<MatchedRule>()
    for (rule in rules) {
        if (matches(rule.selector, key)) {
            matched.add(MatchedRule(rule, specificityOf(rule.selector)))
        }
    }
    // Sort by (specificity, sourceOrder) ascending so that later/higher-specificity
    // rules are applied last (last-write wins in the fold).
    matched.sortWith(
        compareBy<MatchedRule> { it.specificity }
            .thenBy { it.rule.sourceOrder },
    )

    // Step 1: base = presentation attributes.
    var style = key.presentationStyle

    // Step 2: fold non-important author CSS declarations.
    val cascadeFolder = StyleCascadeFolder(style, reader, warn)
    for (matchedRule in matched) {
        for (decl in matchedRule.rule.declarations) {
            if (!decl.important) {
                cascadeFolder.apply(decl.property, decl.value)
            }
        }
    }
    style = cascadeFolder.result()

    // Step 3: fold non-important inline style="" declarations.
    val inlineFolder = StyleCascadeFolder(style, reader, warn)
    for (decl in key.inlineDeclarations) {
        inlineFolder.apply(decl.property, decl.value)
    }
    style = inlineFolder.result()

    // Step 4: fold all !important author declarations (inline decls are
    // StyleDeclaration and carry no !important flag, so only author rules land here).
    val importantFolder = StyleCascadeFolder(style, reader, warn)
    for (matchedRule in matched) {
        for (decl in matchedRule.rule.declarations) {
            if (decl.important) {
                importantFolder.apply(decl.property, decl.value)
            }
        }
    }
    style = importantFolder.result()

    return style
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
