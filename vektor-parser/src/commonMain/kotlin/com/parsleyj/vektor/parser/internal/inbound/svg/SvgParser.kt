package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.parser.internal.domain.GeometryUpdate
import com.parsleyj.vektor.parser.internal.domain.NodeCascadeUpdate
import com.parsleyj.vektor.parser.internal.domain.applyCascadeUpdates
import com.parsleyj.vektor.parser.internal.domain.applyConditionalProcessing
import com.parsleyj.vektor.parser.internal.domain.applyDataAttributes
import com.parsleyj.vektor.parser.internal.domain.applyEffectAttributes
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_SYSTEM_LANGUAGE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.SVG_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransformOrigin
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CascadeResult
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CssRule
import com.parsleyj.vektor.parser.internal.inbound.svg.css.matchAndMerge
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.parseSvg
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val ROOT_ORIGIN = "center"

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
    systemLanguages: List<String> = listOf(element = DEFAULT_SYSTEM_LANGUAGE),
) {
    private var ctx =
        ParseContext(xml = xml, strict = strict, unknown = unknown, css = css, systemLanguages = systemLanguages)

    /**
     * Run the parse pipeline. Five stages, in fixed order:
     *
     * 1. **Scan** ([advanceToStart]) — XML pull to the first start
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
        advanceToStart()
        if (ctx.pull.event != XmlEvent.START || ctx.pull.name != SVG_ELEMENT) {
            ctx.recordIssue(
                severity = Severity.Error,
                message = "expected root <svg>, got ${ctx.describeCurrent()}",
                source = ctx.currentLoc(),
            )
            return finalize(doc = SvgDocument.placeholder())
        }
        var parsedRoot = buildTree()
        if (ctx.missedRules()) {
            ctx = ctx.withAllRules()
            advanceToStart()
            parsedRoot = buildTree()
        }
        reportTrailingElement()
        return finalize(
            doc =
                Build
                    .document(
                        root = finishTree(ctx = ctx, root = parsedRoot, rules = ctx.cssRules),
                    ).withRootOrigin(),
        )
    }

    private fun advanceToStart() {
        while (ctx.pull.next() != XmlEvent.EOF) {
            if (ctx.pull.event == XmlEvent.START) {
                return
            }
        }
    }

    /** The root has ended: nothing reads an element that follows it. */
    private fun reportTrailingElement() {
        advanceToStart()
        if (ctx.pull.event == XmlEvent.START) {
            ctx.recordIssue(
                severity = Severity.Error,
                message = "skipping ${ctx.describeCurrent()} and what follows it: the file goes on after </$SVG_ELEMENT>",
                source = ctx.currentLoc(),
            )
        }
    }

    /** Read the root element, whose START is current, and everything in it. */
    private fun buildTree(): SvgSvg {
        // The root's data-* must be read while its START is current, i.e. before parseSvg.
        val rootData = ctx.readDataAttributes()
        val rootEffect = ctx.readEffectAttribute()
        val root = ctx.readElement { parseSvg(ctx = ctx) }
        if (rootData.isNotEmpty()) {
            ctx.recordDataAttrs(nodeId = root.nodeId, attributes = rootData)
        }
        if (rootEffect != null) {
            ctx.recordEffectAttr(nodeId = root.nodeId, effect = rootEffect)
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
        return ParseResult(doc = doc, issues = ctx.issuesSnapshot())
    }
}

/**
 * Run the steps between the tree build and the document on the [tile] of the
 * `<pattern>` at the cursor. They are due before the pattern is built: later,
 * its content is out of reach, since it is no part of the document's tree.
 * If all authored child elements were dropped or pruned, keep an empty group
 * so the pattern does not inherit the referenced tile.
 */
internal fun finishTile(
    ctx: ParseContext,
    tile: List<SvgNode>,
    hasChildElements: Boolean,
): List<SvgNode> {
    if (!hasChildElements) {
        return tile
    }
    val finished =
        if (tile.isEmpty()) {
            tile
        } else {
            finishTree(
                ctx = ctx,
                root = Build.svg(viewBox = null, children = tile.toPersistentList()),
                rules = ctx.rulesToTake(),
            ).children
        }
    return finished.ifEmpty { listOf(element = Build.g(children = persistentListOf())) }
}

/**
 * The outermost `<svg>` is a box of the page: without a `transform-origin` its transform turns around the
 * middle of that box, while an element inside turns around the point 0,0.
 */
private fun SvgDocument.withRootOrigin(): SvgDocument =
    if (root.transform == Affine.identity() || root.style.transformOrigin != null) {
        this
    } else {
        set(
            id = root.nodeId,
            attr = Attributes.Style,
            value = root.style.copy(transformOrigin = parseSvgTransformOrigin(raw = ROOT_ORIGIN)),
        )
    }

/** Write the `data-*` attributes, the `vk:effect` names and the winning [rules] onto [root], then prune what its conditional attributes rule out. */
private fun finishTree(
    ctx: ParseContext,
    root: SvgSvg,
    rules: List<CssRule>,
): SvgSvg {
    val withData = applyDataAttributes(dataAttrs = ctx.dataAttrs, root = root)
    val withEffects = applyEffectAttributes(effectAttrs = ctx.effectAttrs, root = withData)
    val styled =
        if (ctx.css == CssPolicy.None) {
            withEffects
        } else {
            applyCssCascade(ctx = ctx, root = withEffects, rules = rules)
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
 * in [root], returning a rewritten tree.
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
 * What selectors see of a node, its position included, was recorded while its
 * element was read ([ParseContext.elementContexts]).
 *
 * Returns [root] unchanged when both [rules] and
 * [ParseContext.elementContexts] are empty (no `<style>` blocks were parsed, or no
 * stylable elements were encountered). Unchanged nodes are kept as-is
 * (structural sharing / CoW invariant).
 */
internal fun applyCssCascade(
    ctx: ParseContext,
    root: SvgSvg,
    rules: List<CssRule>,
): SvgSvg {
    if (rules.isEmpty() && ctx.elementContexts.isEmpty()) {
        return root
    }

    // Collect the full cascade updates in a first structural walk, then apply.
    val updates = mutableListOf<NodeCascadeUpdate>()
    collectCascadeUpdates(ctx = ctx, node = root, rules = rules, out = updates)

    if (updates.isEmpty()) {
        return root
    }

    return applyCascadeUpdates(root = root, updates = updates)
}

/** Walk [node] and all its descendants, collecting cascade updates into [out]. */
private fun collectCascadeUpdates(
    ctx: ParseContext,
    node: SvgNode,
    rules: List<CssRule>,
    out: MutableList<NodeCascadeUpdate>,
) {
    when (node) {
        is SvgContainer -> {
            collectStylableUpdates(ctx = ctx, node = node, rules = rules, out = out)
            for (child in node.children) {
                collectCascadeUpdates(ctx = ctx, node = child, rules = rules, out = out)
            }
        }

        is SvgGraphic -> {
            collectStylableUpdates(ctx = ctx, node = node, rules = rules, out = out)
        }

        is SvgUse -> {
            collectStylableUpdates(ctx = ctx, node = node, rules = rules, out = out)
        }

        is SvgPattern -> {
            collectStylableUpdates(ctx = ctx, node = node, rules = rules, out = out)
        }

        // Non-stylable nodes (a11y, filter, gradients, solidColor, view)
        // have no Style for rules to change. Gradients, solidColor and filter
        // primitives took theirs while they were read, as did pattern content.
        is SvgFilter,
        is SvgGradient,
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
 * Collect style/transform/geometry cascade updates for one [SvgStylable] node;
 * none when it has no recorded context.
 */
private fun collectStylableUpdates(
    ctx: ParseContext,
    node: SvgStylable,
    rules: List<CssRule>,
    out: MutableList<NodeCascadeUpdate>,
) {
    val context = ctx.elementContexts[node.nodeId] ?: return
    val result =
        matchAndMerge(rules = rules, context = context, reader = ctx.styleReader) { msg ->
            ctx.recordIssue(severity = Severity.Warning, message = msg, source = null)
        } ?: return

    // Style change (CoW: only add update when actually different).
    if (result.style != node.style) {
        out.add(element = NodeCascadeUpdate.StyleChange(nodeId = node.nodeId, style = result.style))
    }

    // Transform change via CSS `transform:` declaration.
    val transform = result.transform
    if (transform != null && transform != node.transform) {
        out.add(element = NodeCascadeUpdate.TransformChange(nodeId = node.nodeId, transform = transform))
    }

    // Geometry changes.
    if (result.geometry.isNotEmpty()) {
        out.add(element = NodeCascadeUpdate.GeometryChange(nodeId = node.nodeId, geometry = result.geometry))
    }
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
