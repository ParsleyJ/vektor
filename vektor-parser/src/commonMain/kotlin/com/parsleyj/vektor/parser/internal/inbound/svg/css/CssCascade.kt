package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.issueFragment

// CSS cascade (split from CssStyleSheet.kt): specificity, selector
// matching, and the presentation/author/inline/!important merge fold.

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
    if (!matchesCompound(selector.right, context.key, context)) {
        return false
    }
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
        if (matches(left, ancestorCtx)) {
            return true
        }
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
        if (!partMatches) {
            return false
        }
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
    return selector.matchesValue(attrValue)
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
                    cascadeFolder.apply(decl.property, decl.value, decl.followsDataUri)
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
            inlineFolder.apply(decl.property, decl.value, decl.followsDataUri)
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
                    importantFolder.apply(decl.property, decl.value, decl.followsDataUri)
                }
            }
        }
    }
    style = importantFolder.result()

    return CascadeResult(
        style = style,
        transform = nodeLevelAcc[TRANSFORM_PROPERTY],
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
        followsDataUri: Boolean,
    ) {
        val handler = reader.lookupStyleHandler(property)
        acc =
            if (handler != null) {
                handler.apply(acc, value, followsDataUri) { "$property: ${issueFragment(value, followsDataUri)}" }
            } else {
                warn("unknown style property '${issueFragment(property, followsDataUri)}'; skipped")
                acc
            }
    }

    fun result(): Style = acc
}
