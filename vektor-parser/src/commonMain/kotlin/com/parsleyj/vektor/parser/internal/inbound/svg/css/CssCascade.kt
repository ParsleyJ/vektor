package com.parsleyj.vektor.parser.internal.inbound.svg.css

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FontSizes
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
            specificityOfCompound(selector = selector.compound)
        }

        is CssSelector.Complex -> {
            val leftSpec = specificityOf(selector = selector.left)
            val rightSpec = specificityOfCompound(selector = selector.right)
            Specificity(
                ids = leftSpec.ids + rightSpec.ids,
                classes = leftSpec.classes + rightSpec.classes,
                types = leftSpec.types + rightSpec.types,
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
        acc.accumulate(part = part)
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

    fun build(): Specificity = Specificity(ids = ids, classes = classes, types = types)
}

/** Whether [selector] matches the element in [context]. */
private fun matches(
    selector: CssSelector,
    context: ElementContext,
): Boolean =
    when (selector) {
        is CssSelector.Compound -> matchesCompound(compound = selector.compound, element = context)
        is CssSelector.Complex -> matchesSteps(selector = selector, context = context)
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
        if (element != null && matchesCompound(compound = lastCompoundOf(selector = step), element = element)) {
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
                is AttributeSelector -> key.rawAttributes[part.attr]?.let(block = part::matchesValue) == true
                is PseudoClassSelector -> matchesPseudoClass(selector = part, element = element)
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
        .filter { matches(selector = it.selector, context = context) }
        .map { MatchedRule(rule = it, specificity = specificityOf(selector = it.selector)) }
        .sortedWith(comparator = compareBy({ it.specificity }, { it.rule.sourceOrder }))
        .flatMap { matched ->
            matched.rule.declarations.map { CascadedDeclaration(declaration = it, isInline = false) }
        }.plus(elements = context.key.inlineDeclarations.map { CascadedDeclaration(declaration = it, isInline = true) })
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
    val declarations = cascadedDeclarations(rules = rules, context = context)
    if (declarations.all { it.isInline && !isNodeLevelProperty(property = it.declaration.property, tag = key.tag) }) {
        return null
    }
    val sizes =
        FontSizes(
            ofElement = { fontSizeOf(context = context, rules = rules) },
            ofParent = { context.parent?.let { fontSizeOf(context = it, rules = rules) } ?: DEFAULT_FONT_SIZE },
            ofViewport = { context.viewport },
        )
    val folder = DeclarationFolder(style = key.presentationStyle, tag = key.tag, reader = reader, sizes = sizes)
    for (cascaded in declarations) {
        val property = cascaded.declaration.property
        when {
            cascaded.isInline -> folder.fold(declaration = cascaded.declaration, warn = {})

            property !in NODE_LEVEL_CSS_PROPERTIES ||
                isNodeLevelProperty(
                    property = property,
                    tag = key.tag,
                )
            -> folder.fold(declaration = cascaded.declaration, warn = warn)
        }
    }
    return folder.result()
}

/**
 * Folds declarations, weakest first, onto the [style] and the node-level
 * properties of one element. The single funnel for the `style=""` attribute and
 * the CSS cascade. A declaration that has no effect is reported and changes
 * nothing.
 *
 * [tag] is the element's name, or `null` where the node-level properties cannot
 * be set: on a text run, and without the cascade that applies them. [sizes] are
 * the font sizes and the viewport that its lengths are measured with.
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
        val property = declaration.property
        if (reader.lookupStyleHandler(cssName = property) == null &&
            !isNodeLevelProperty(property = property, tag = tag)
        ) {
            warn(
                "unknown style property '${issueFragment(
                    piece = property,
                    followsDataUri = declaration.followsDataUri,
                )}'; skipped",
            )
        } else {
            when (val value = declaration.valueBy(reader = reader, sizes = sizes)) {
                is DeclaredValue.StyleChange -> style = value.applyTo(style)

                is DeclaredValue.Transform -> transform = value.transform

                is DeclaredValue.Geometry -> geometry[property] = value.update

                is DeclaredValue.Unreadable ->
                    warnUnreadable(
                        declaration = declaration,
                        reason = value.reason,
                        warn = warn,
                    )
            }
        }
    }

    internal fun result(): CascadeResult =
        CascadeResult(style = style, transform = transform, geometry = geometry.values.filterNotNull())
}

/** Report to [warn] that the value of a [declaration] cannot be read, for this [reason][DeclaredValue.Unreadable.reason]. */
internal fun warnUnreadable(
    declaration: StyleDeclaration,
    reason: String,
    warn: (message: String) -> Unit,
) {
    val value = issueFragment(piece = declaration.value, followsDataUri = declaration.followsDataUri)
    val end =
        if (declaration.followsDataUri) {
            ""
        } else {
            reason
        }
    warn("could not parse ${declaration.property}: $value; ignoring the declaration$end")
}
