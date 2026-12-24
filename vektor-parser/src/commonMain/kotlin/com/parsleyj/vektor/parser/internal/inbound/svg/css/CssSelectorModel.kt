package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.style.Style

// CSS selector model (split from CssStyleSheet.kt): the selector,
// rule, and element-identity types the parser produces and the cascade
// matches against.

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
 * Semantics follow CSS Selectors: the value comparison is case-sensitive,
 * and [Includes], [Prefix], [Suffix] and [Substring] never match an empty
 * value; [Includes] also never matches a value containing whitespace.
 */
internal enum class AttrOp {
    /** `[attr]` — the attribute is present, with any value. */
    Exists,

    /** `[attr=value]` — the attribute is present and equals the given value. */
    Equals,

    /** `[attr~=value]` — one of the attribute's whitespace-separated words equals the value. */
    Includes,

    /** `[attr|=value]` — the attribute equals the value or starts with the value followed by `-`. */
    DashMatch,

    /** `[attr^=value]` — the attribute starts with the value. */
    Prefix,

    /** `[attr$=value]` — the attribute ends with the value. */
    Suffix,

    /** `[attr*=value]` — the attribute contains the value. */
    Substring,
}

/**
 * `[attr]` / `[attr=value]` — matches on the presence or exact value of an
 * arbitrary element attribute.
 *
 * @property attr the attribute name to test (e.g. `data-role`).
 * @property op the comparison operator, or `null` for a malformed/unsupported
 *   matcher captured but not yet classified.
 * @property value the operand of a value-comparing [AttrOp], or `null` for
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
 * @property followsDataUri as in [StyleDeclaration.followsDataUri].
 */
internal data class CssDeclaration(
    val property: String,
    val value: String,
    val important: Boolean,
    val followsDataUri: Boolean,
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
// Complex selectors + structural context + @media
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
    public data class Compound(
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
    public data class Complex(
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

/** Whether an element attribute holding [attrValue] satisfies this selector's operator and value. */
internal fun AttributeSelector.matchesValue(attrValue: String): Boolean =
    when (op) {
        AttrOp.Exists -> true
        AttrOp.Equals -> attrValue == value
        AttrOp.Includes -> includesWord(attrValue, value)
        AttrOp.DashMatch -> value != null && (attrValue == value || attrValue.startsWith("$value-"))
        AttrOp.Prefix -> !value.isNullOrEmpty() && attrValue.startsWith(value)
        AttrOp.Suffix -> !value.isNullOrEmpty() && attrValue.endsWith(value)
        AttrOp.Substring -> !value.isNullOrEmpty() && attrValue.contains(value)
        null -> false
    }

/** `~=`: whether [word] is one of [attrValue]'s whitespace-separated words; an empty or spaced [word] never matches. */
private fun includesWord(
    attrValue: String,
    word: String?,
): Boolean =
    !word.isNullOrEmpty() &&
        word.none(Char::isWhitespace) &&
        attrValue.split(' ', '\t', '\n', '\r', '\u000C').contains(word)
