package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
import com.parsleyj.vektor.parser.internal.inbound.svg.issueFragment
import com.parsleyj.vektor.parser.internal.inbound.svg.unreadableReason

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

/** Whether [selector] matches the element in [context]. */
private fun matches(
    selector: CssSelector,
    context: ElementContext,
): Boolean =
    when (selector) {
        is CssSelector.Compound -> matchesCompound(selector.compound, context)
        is CssSelector.Complex -> matchesSteps(selector, context)
    }

/**
 * Whether [selector] matches the element in [context], read from its last compound to its first.
 *
 * An element has one parent and one preceding sibling, so only a descendant step leaves a choice: which
 * ancestor. It takes the nearest that fits. When a later step fails, only the last descendant step before
 * it moves on, to the next ancestor: moving an earlier one would leave fewer ancestors for the same steps.
 * So a selector takes no more tries than its steps times the depth of the element.
 */
private fun matchesSteps(
    selector: CssSelector.Complex,
    context: ElementContext,
): Boolean {
    var step: CssSelector = selector
    var element: ElementContext? = context
    var descendantStep: CssSelector? = null
    var descendantAncestor: ElementContext? = null
    while (true) {
        if (element != null && matchesCompound(lastCompoundOf(step), element)) {
            val passed =
                when (step) {
                    is CssSelector.Compound -> return true
                    is CssSelector.Complex -> step
                }
            step = passed.left
            when (passed.combinator) {
                CssCombinator.AdjacentSibling -> {
                    element = element.precedingSibling
                }

                CssCombinator.Child -> {
                    element = element.parent
                }

                CssCombinator.Descendant -> {
                    element = element.parent
                    descendantStep = step
                    descendantAncestor = element
                }
            }
        } else {
            step = descendantStep ?: return false
            element = descendantAncestor?.parent ?: return false
            descendantAncestor = element
        }
    }
}

/** The compound that the element itself must match. */
private fun lastCompoundOf(selector: CssSelector): CssCompoundSelector =
    when (selector) {
        is CssSelector.Compound -> selector.compound
        is CssSelector.Complex -> selector.right
    }

/**
 * Return `true` when all simple-selector [parts][CssCompoundSelector.parts]
 * in [compound] match [element].
 */
private fun matchesCompound(
    compound: CssCompoundSelector,
    element: ElementContext,
): Boolean {
    val key = element.key
    for (part in compound.parts) {
        val partMatches =
            when (part) {
                is UniversalSelector -> true
                is TypeSelector -> part.tag == key.tag
                is ClassSelector -> part.className in key.classes
                is IdSelector -> part.id == key.svgId
                is AttributeSelector -> key.rawAttributes[part.attr]?.let(part::matchesValue) == true
                is PseudoClassSelector -> matchesPseudoClass(part, element)
            }
        if (!partMatches) {
            return false
        }
    }
    return true
}

/**
 * Match a [PseudoClassSelector] against [element].
 *
 * Supported pseudo-classes:
 * - `:first-child` — the element has no preceding sibling.
 *
 * Any unrecognised pseudo-class never matches (conservative, not speculative).
 */
private fun matchesPseudoClass(
    selector: PseudoClassSelector,
    element: ElementContext,
): Boolean =
    when (selector.name) {
        "first-child" -> element.precedingSibling == null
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

/** A [declaration] that applies to an element; [isInline] when it comes from the element's own `style=""`. */
internal class CascadedDeclaration(
    internal val declaration: StyleDeclaration,
    internal val isInline: Boolean,
)

/**
 * Every declaration that applies to the element [context] describes, weakest
 * first: those of the [rules] that match it, by specificity and then by order
 * of appearance, and those of its `style=""`; after all normal ones, the
 * `!important` ones in the same order.
 */
internal fun cascadedDeclarations(
    rules: List<CssRule>,
    context: ElementContext,
): List<CascadedDeclaration> =
    rules
        .filter { matches(it.selector, context) }
        .map { MatchedRule(it, specificityOf(it.selector)) }
        .sortedWith(compareBy({ it.specificity }, { it.rule.sourceOrder }))
        .flatMap { matched -> matched.rule.declarations.map { CascadedDeclaration(it, isInline = false) } }
        .plus(context.key.inlineDeclarations.map { CascadedDeclaration(it, isInline = true) })
        .sortedBy { it.declaration.important }

/**
 * Match the author [rules] against an element described by [context] and
 * merge the winning declarations into a [CascadeResult], honouring the CSS
 * cascade: the presentation attributes ([ElementMatchKey.presentationStyle])
 * are the weakest, then come the [cascadedDeclarations].
 *
 * Returns `null` when the cascade changes nothing: no rule matches, and the
 * element's own `style=""` sets no [node-level property][isNodeLevelProperty].
 * Its presentation properties are on the node already.
 *
 * [reader] coerces declaration values using the same coercion path as
 * `style=""` attributes — guaranteeing parity between the two surfaces.
 * Every declaration of a rule that has no effect is reported to [warn], except
 * a geometry property of another element. Those of the `style=""` attribute
 * were reported when the element was read.
 */
internal fun matchAndMerge(
    rules: List<CssRule>,
    context: ElementContext,
    reader: StyleAttributeReader,
    warn: (String) -> Unit,
): CascadeResult? {
    val key = context.key
    val declarations = cascadedDeclarations(rules, context)
    if (declarations.all { it.isInline && !isNodeLevelProperty(it.declaration.property, key.tag) }) {
        return null
    }
    val sizes =
        FontSizes(
            ofElement = { fontSizeOf(context, rules) },
            ofParent = { context.parent?.let { fontSizeOf(it, rules) } ?: DEFAULT_FONT_SIZE },
        )
    val folder = DeclarationFolder(key.presentationStyle, key.tag, reader, sizes)
    for (cascaded in declarations) {
        val property = cascaded.declaration.property
        when {
            cascaded.isInline -> folder.fold(cascaded.declaration, warn = {})
            property !in NODE_LEVEL_CSS_PROPERTIES || isNodeLevelProperty(property, key.tag) -> folder.fold(cascaded.declaration, warn)
        }
    }
    return folder.result()
}

/**
 * Folds declarations, weakest first, onto the [style] and the node-level
 * properties of one element, coercing each value through the shared handler
 * table. The single funnel for the `style=""` attribute and the CSS cascade. A
 * declaration that has no effect is reported and changes nothing.
 *
 * [tag] is the element's name, or `null` where the node-level properties cannot
 * be set: on a text run, and without the cascade that applies them. [sizes] are
 * the font sizes that its lengths are measured with.
 */
internal class DeclarationFolder(
    private var style: Style,
    private val tag: String?,
    private val reader: StyleAttributeReader,
    private val sizes: FontSizes,
) {
    private var transform: Affine? = null
    private val geometry = mutableMapOf<String, GeometryUpdate?>()

    internal fun fold(
        declaration: StyleDeclaration,
        warn: (message: String) -> Unit,
    ) {
        val handler = reader.lookupStyleHandler(declaration.property)
        when {
            handler != null -> {
                style = handler.apply(style, declaration.value, sizes) { detail -> warnUnreadable(declaration, detail, warn) }
            }

            !isNodeLevelProperty(declaration.property, tag) -> {
                warn("unknown style property '${issueFragment(declaration.property, declaration.followsDataUri)}'; skipped")
            }

            declaration.property == TRANSFORM_PROPERTY -> {
                foldNodeLevel(declaration, warn, ::parseCssTransform) { transform = it }
            }

            else -> {
                val property = declaration.property
                foldNodeLevel(declaration, warn, { coerceGeometryUpdate(property, it, sizes) }) { geometry[property] = it }
            }
        }
    }

    internal fun result(): CascadeResult = CascadeResult(style, transform, geometry.values.filterNotNull())

    /** Hand the value of a node-level [declaration] to [set]; one that [clearsProperty] takes back what an earlier one set. */
    private fun <T> foldNodeLevel(
        declaration: StyleDeclaration,
        warn: (message: String) -> Unit,
        parse: (String) -> T?,
        set: (T?) -> Unit,
    ) {
        val value = parse(declaration.value)
        if (value == null && !clearsProperty(declaration.value)) {
            warnUnreadable(declaration, detail = null, warn)
        } else {
            set(value)
        }
    }
}

/** Report to [warn] that the value of a [declaration] cannot be read, with the [detail] that is known about the reason. */
internal fun warnUnreadable(
    declaration: StyleDeclaration,
    detail: String?,
    warn: (message: String) -> Unit,
) {
    val value = issueFragment(declaration.value, declaration.followsDataUri)
    val reason =
        if (declaration.followsDataUri) {
            ""
        } else {
            unreadableReason(declaration.value, detail)
        }
    warn("could not parse ${declaration.property}: $value; ignoring the declaration$reason")
}
