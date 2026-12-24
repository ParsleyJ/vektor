package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.domain.NodeCascadeUpdate
import com.parsleyj.vektor.parser.internal.domain.applyCascadeUpdates
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import com.parsleyj.vektor.parser.internal.domain.applyDataAttributes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_SYSTEM_LANGUAGE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.SVG_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CascadeResult
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CssRule
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementContext
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementMatchKey
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader
import com.parsleyj.vektor.parser.internal.inbound.svg.css.matchAndMerge
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.parseSvg
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

/**
 * Parses an SVG source string into a [SvgDocument], accumulating
 * parse issues rather than throwing on non-fatal errors.
 *
 * Supported elements: `<svg>`, `<g>`, `<defs>`, `<use>`, `<image>`,
 * `<text>`, `<symbol>`, `<linearGradient>`, `<radialGradient>`,
 * `<clipPath>`, `<path>`, `<circle>`, `<rect>`, `<ellipse>`, `<line>`,
 * `<polygon>`, `<polyline>`, `<title>`, `<desc>`, `<metadata>`. All
 * other elements are handled under the configured [UnknownPolicy] (drop
 * or recurse into children). Nested `<svg>` elements warn and are treated
 * as unknown.
 *
 * In strict mode any [Severity.Error]-level issue is rethrown as
 * [IllegalArgumentException]; otherwise all issues are collected in
 * the returned [ParseResult].
 *
 * @param systemLanguages BCP-47 language tags matched against each
 *   element's `systemLanguage` conditional attribute at parse time
 *   (ADR-0012). An element passes when any of its language tags
 *   prefix-matches any entry here (case-insensitive primary-subtag
 *   comparison). Defaults to `["en"]`.
 */
internal class SvgParser(
    xml: String,
    strict: Boolean,
    unknown: UnknownPolicy,
    // Trailing defaulted (= today's behavior) so existing three-arg call sites
    // compile unchanged.
    css: CssPolicy = CssPolicy.None,
    // Trailing defaulted (= the resvg-aligned `["en"]` default) so existing
    // call sites that omit it compile unchanged. Matched against each element's
    // `systemLanguage` at conditional-processing prune time.
    systemLanguages: List<String> = listOf(DEFAULT_SYSTEM_LANGUAGE),
) {
    private var ctx = ParseContext(xml, strict, unknown, css, systemLanguages)

    /**
     * Run the parse pipeline. Five stages, in fixed order:
     *
     * 1. **Scan** ([advanceToFirstStart]) — XML pull to the first start
     *    tag, which must be the root `<svg>`.
     * 2. **Tree build** ([parseSvg]) — recursive-descent build of the raw
     *    node tree via the `elementHandlers` dispatch table. An element that
     *    is no node of the tree (a gradient stop, a filter primitive, a text
     *    run) takes its style sheet rules here, so when a sheet comes after
     *    one, the stage runs a second time with all rules known. Two things
     *    happen invisibly inside this stage: nested `<svg>` elements are
     *    lowered to viewport groups (ADR-0019), and the CSS match keys /
     *    pending conditional attributes that stages 3–4 consume are
     *    accumulated on [ctx].
     * 3. **CSS cascade** ([applyCssCascade]) — second full tree walk
     *    merging each node's winning declarations (ADR-0011). Skipped
     *    under [CssPolicy.None].
     * 4. **Conditional pruning** ([applyConditionalProcessing]) — resolves
     *    `<switch>` and the conditional attributes (ADR-0012). Must run
     *    AFTER the cascade and BEFORE the document is built — see the
     *    note at the call site.
     * 5. **Document wrap** ([finalize] over [Build.document]) — the
     *    immutable [SvgDocument] plus the collected issues (or a throw,
     *    in strict mode).
     */
    internal fun parse(): ParseResult {
        advanceToFirstStart()
        if (ctx.pull.event != XmlEvent.START || ctx.pull.name != SVG_ELEMENT) {
            ctx.recordIssue(
                Severity.Error,
                "expected root <svg>, got ${ctx.describeCurrent()}",
                source = ctx.currentLoc(),
            )
            return finalize(SvgDocument.placeholder())
        }
        var parsedRoot = buildTree()
        if (ctx.missedRules()) {
            ctx = ctx.withAllRules()
            advanceToFirstStart()
            parsedRoot = buildTree()
        }
        return finalize(Build.document(finishTree(ctx, parsedRoot, ctx.cssRules, ancestors = emptyList())))
    }

    private fun advanceToFirstStart() {
        while (ctx.pull.next() != XmlEvent.EOF) {
            if (ctx.pull.event == XmlEvent.START) {
                return
            }
        }
    }

    /** Read the root element, whose START is current, and everything in it. */
    private fun buildTree(): SvgSvg {
        // The root's data-* must be read while its START is current, i.e. before parseSvg.
        val rootData = ctx.readDataAttributes()
        val root = ctx.readElement { parseSvg(ctx) }
        if (rootData.isNotEmpty()) {
            ctx.recordDataAttrs(root.nodeId, rootData)
        }
        return root
    }

    private fun finalize(doc: SvgDocument): ParseResult {
        if (ctx.strict) {
            val firstError = ctx.firstError()
            if (firstError != null) {
                throw IllegalArgumentException(
                    "parse failed in strict mode: ${firstError.message}" +
                        (firstError.source?.let { " (line ${it.line}, column ${it.column})" } ?: ""),
                )
            }
        }
        return ParseResult(doc, ctx.issuesSnapshot())
    }
}

/**
 * Run the steps between the tree build and the document on the [tile] of the
 * `<pattern>` at the cursor. They are due before the pattern is built: later,
 * its content is out of reach, since it is no part of the document's tree.
 */
internal fun finishTile(
    ctx: ParseContext,
    tile: List<SvgNode>,
): List<SvgNode> =
    if (tile.isEmpty()) {
        tile
    } else {
        finishTree(ctx, Build.svg(viewBox = null, children = tile.toPersistentList()), ctx.rulesToTake(), ctx.openPath()).children
    }

/** Write the `data-*` attributes and the winning [rules] onto [root], then prune what its conditional attributes rule out. */
private fun finishTree(
    ctx: ParseContext,
    root: SvgSvg,
    rules: List<CssRule>,
    ancestors: List<ElementMatchKey>,
): SvgSvg {
    val withData = applyDataAttributes(ctx.dataAttrs, root)
    val styled =
        if (ctx.css == CssPolicy.None) {
            withData
        } else {
            applyCssCascade(ctx, withData, rules, ancestors)
        }
    // Conditional processing: prune <switch> groups and
    // failing conditional elements AFTER the CSS cascade, BEFORE the document
    // is built. Structural pass — unchanged subtrees are kept reference-equal (CoW).
    return applyConditionalProcessing(
        conditionalAttrs = ctx.conditionalAttrs,
        switchGroups = ctx.switchGroups,
        systemLanguages = ctx.systemLanguages,
        root = styled,
    )
}

/**
 * Apply the author CSS [rules] to every stylable node
 * in [root], returning a rewritten tree. [ancestors] are the elements around
 * [root], the nearest first.
 *
 * Non-[SvgStylable] nodes (accessibility nodes: `<title>`, `<desc>`,
 * `<metadata>`) are skipped — they carry no style surface and are never
 * matched against author rules.
 *
 * For each matched stylable node the [CascadeResult] from [matchAndMerge]
 * is applied via [SvgDocument.set], which preserves all [NodeId]s:
 * - [CascadeResult.style] → [Attributes.Style] (when changed from existing).
 * - [CascadeResult.transform] → [Attributes.Transform] (when a readable CSS
 *   `transform` declaration was present).
 * - [CascadeResult.geometry] → per-shape geometry lenses via [applyCascadeUpdates]
 *   (the cascade already coerced each declaration to a typed [GeometryUpdate]).
 *
 * Walks the tree with structural context (ancestor stack + preceding-sibling
 * tracking) so that complex selectors (`>`, `+`, descendant, `:first-child`,
 * `[attr]`) can be evaluated correctly.
 *
 * Returns [root] unchanged when both [rules] and
 * [ParseContext.matchKeys] are empty (no `<style>` blocks were parsed, or no
 * stylable elements were encountered). Unchanged nodes are kept as-is
 * (structural sharing / CoW invariant).
 */
internal fun applyCssCascade(
    ctx: ParseContext,
    root: SvgSvg,
    rules: List<CssRule>,
    ancestors: List<ElementMatchKey>,
): SvgSvg {
    if (rules.isEmpty() && ctx.matchKeys.isEmpty()) {
        return root
    }

    // Collect the full cascade updates in a first structural walk, then apply.
    val updates = mutableListOf<NodeCascadeUpdate>()
    val warn: (String) -> Unit = { msg ->
        ctx.recordIssue(Severity.Warning, msg, source = null)
    }
    collectCascadeUpdates(
        node = root,
        rules = rules,
        matchKeys = ctx.matchKeys,
        reader = ctx.styleReader,
        warn = warn,
        ancestors = ancestors,
        precedingSibling = null,
        out = updates,
    )

    if (updates.isEmpty()) {
        return root
    }

    return applyCascadeUpdates(root, updates)
}

/**
 * Walk [node] and all its descendants, building [ElementContext]s and
 * collecting cascade updates into [out].
 *
 * [ancestors] is the ancestor stack with the nearest ancestor first (the
 * parent's [ElementMatchKey] at index 0). [precedingSibling] is the
 * [ElementMatchKey] of the immediately preceding sibling, or `null` when
 * the node is the first child of its parent.
 *
 * A file-level private fun (not a local fun) per the house rule.
 */
private fun collectCascadeUpdates(
    node: SvgNode,
    rules: List<CssRule>,
    matchKeys: Map<NodeId, ElementMatchKey>,
    reader: StyleAttributeReader,
    warn: (String) -> Unit,
    ancestors: List<ElementMatchKey>,
    precedingSibling: ElementMatchKey?,
    out: MutableList<NodeCascadeUpdate>,
) {
    when (node) {
        is SvgContainer -> {
            val key = collectStylableUpdates(node, rules, matchKeys, reader, warn, ancestors, precedingSibling, out)
            // Recurse into children, tracking ancestor stack and preceding-sibling key.
            val childAncestors =
                if (key != null) {
                    listOf(key) + ancestors
                } else {
                    ancestors
                }
            var prevSiblingKey: ElementMatchKey? = null
            for (child in node.children) {
                collectCascadeUpdates(
                    node = child,
                    rules = rules,
                    matchKeys = matchKeys,
                    reader = reader,
                    warn = warn,
                    ancestors = childAncestors,
                    precedingSibling = prevSiblingKey,
                    out = out,
                )
                // Only nodes recorded in matchKeys (stylable CSS-active) advance the
                // preceding-sibling pointer; non-stylable children keep prevSiblingKey.
                prevSiblingKey = matchKeys[child.nodeId] ?: prevSiblingKey
            }
        }

        is SvgGraphic -> {
            collectStylableUpdates(node, rules, matchKeys, reader, warn, ancestors, precedingSibling, out)
        }

        is SvgUse -> {
            collectStylableUpdates(node, rules, matchKeys, reader, warn, ancestors, precedingSibling, out)
        }

        // Non-stylable nodes (a11y, filter, gradients, pattern, solidColor, view)
        // have no Style for rules to change. Gradients, solidColor and filter
        // primitives took theirs while they were read, as did pattern content.
        is SvgFilter,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            Unit
        }
    }
}

/**
 * Collect style/transform/geometry cascade updates for one [SvgStylable] node.
 * Returns the [ElementMatchKey] for [node] so container callers can use it as
 * the ancestor entry for their children; returns `null` when no key exists
 * (css=None path, or a node that was never recorded).
 *
 * A file-level private fun (not local) per the house rule; called by
 * [collectCascadeUpdates] for both containers and graphics/use leaves.
 */
private fun collectStylableUpdates(
    node: SvgStylable,
    rules: List<CssRule>,
    matchKeys: Map<NodeId, ElementMatchKey>,
    reader: StyleAttributeReader,
    warn: (String) -> Unit,
    ancestors: List<ElementMatchKey>,
    precedingSibling: ElementMatchKey?,
    out: MutableList<NodeCascadeUpdate>,
): ElementMatchKey? {
    val key = matchKeys[node.nodeId] ?: return null
    val context = ElementContext(key = key, ancestors = ancestors, precedingSibling = precedingSibling)
    val result = matchAndMerge(rules = rules, context = context, reader = reader, warn = warn) ?: return key

    // Style change (CoW: only add update when actually different).
    if (result.style != node.style) {
        out.add(NodeCascadeUpdate.StyleChange(node.nodeId, result.style))
    }

    // Transform change via CSS `transform:` declaration.
    val transform = result.transform
    if (transform != null && transform != node.transform) {
        out.add(NodeCascadeUpdate.TransformChange(node.nodeId, transform))
    }

    // Geometry changes.
    if (result.geometry.isNotEmpty()) {
        out.add(NodeCascadeUpdate.GeometryChange(node.nodeId, result.geometry))
    }

    return key
}

/**
 * Builds one [SvgParser] per document. `VektorParser` takes this by
 * constructor so the per-call arguments stay plain function arguments
 * rather than Koin parameters (ADR-0030).
 */
internal fun interface SvgParserFactory {
    public fun create(
        xml: String,
        strict: Boolean,
        unknown: UnknownPolicy,
        css: CssPolicy,
        systemLanguages: List<String>,
    ): SvgParser
}
