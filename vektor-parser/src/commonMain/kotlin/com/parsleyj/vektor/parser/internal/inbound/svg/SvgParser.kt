package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMarker
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.CssPolicy
import com.parsleyj.vektor.parser.ParseResult
import com.parsleyj.vektor.parser.UnknownPolicy
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.DEFAULT_SYSTEM_LANGUAGE
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.SVG_ELEMENT
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgTransform
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CascadeResult
import com.parsleyj.vektor.parser.internal.inbound.svg.css.CssRule
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementContext
import com.parsleyj.vektor.parser.internal.inbound.svg.css.ElementMatchKey
import com.parsleyj.vektor.parser.internal.inbound.svg.css.GeometryUpdate
import com.parsleyj.vektor.parser.internal.inbound.svg.css.StyleAttributeReader
import com.parsleyj.vektor.parser.internal.inbound.svg.css.matchAndMerge
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.parseSvg
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import com.parsleyj.vektor.set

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
    private val ctx = ParseContext(xml, strict, unknown, css, systemLanguages)

    /**
     * Run the parse pipeline. Five stages, in fixed order:
     *
     * 1. **Scan** ([advanceToFirstStart]) — XML pull to the first start
     *    tag, which must be the root `<svg>`.
     * 2. **Tree build** ([parseSvg]) — recursive-descent build of the raw
     *    node tree via the `elementHandlers` dispatch table. Two things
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
        // The root's data-* must be read while its START is current, i.e. before parseSvg.
        val rootData = ctx.readDataAttributes()
        val parsedRoot = parseSvg(ctx)
        if (rootData.isNotEmpty()) {
            ctx.recordDataAttrs(parsedRoot.nodeId, rootData)
        }
        val root = applyDataAttributes(ctx, parsedRoot)
        val styled =
            if (ctx.css == CssPolicy.None) {
                root
            } else {
                applyCssCascade(ctx, root)
            }
        // Conditional processing: prune <switch> groups and
        // failing conditional elements AFTER the CSS cascade, BEFORE the document
        // is built. Structural pass — unchanged subtrees are kept reference-equal (CoW).
        val pruned = applyConditionalProcessing(ctx, styled)
        return finalize(Build.document(pruned))
    }

    private fun advanceToFirstStart() {
        while (ctx.pull.next() != XmlEvent.EOF) {
            if (ctx.pull.event == XmlEvent.START) {
                return
            }
        }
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
 * Apply the author CSS rules accumulated in [ctx] to every stylable node
 * in [root], returning a rewritten tree.
 *
 * Non-[SvgStylable] nodes (accessibility nodes: `<title>`, `<desc>`,
 * `<metadata>`) are skipped — they carry no style surface and are never
 * matched against author rules.
 *
 * For each matched stylable node the [CascadeResult] from [matchAndMerge]
 * is applied via [SvgDocument.set], which preserves all [NodeId]s:
 * - [CascadeResult.style] → [Attributes.Style] (when changed from existing).
 * - [CascadeResult.transform] → [Attributes.Transform] (when a CSS
 *   `transform` declaration was present and parses successfully).
 * - [CascadeResult.geometry] → per-shape geometry lenses via [applyGeometryCssToDoc]
 *   (the cascade already coerced each declaration to a typed [GeometryUpdate];
 *   each non-applicable property is silently ignored).
 *
 * Walks the tree with structural context (ancestor stack + preceding-sibling
 * tracking) so that complex selectors (`>`, `+`, descendant, `:first-child`,
 * `[attr]`) can be evaluated correctly.
 *
 * Returns [root] unchanged when both [ParseContext.cssRules] and
 * [ParseContext.matchKeys] are empty (no `<style>` blocks were parsed, or no
 * stylable elements were encountered). Unchanged nodes are kept as-is
 * (structural sharing / CoW invariant).
 */
internal fun applyCssCascade(
    ctx: ParseContext,
    root: SvgSvg,
): SvgSvg {
    val rules = ctx.cssRules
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
        ancestors = emptyList(),
        precedingSibling = null,
        out = updates,
    )

    if (updates.isEmpty()) {
        return root
    }

    var current = Build.document(root)
    for (update in updates) {
        when (update) {
            is NodeCascadeUpdate.StyleChange -> {
                current = current.set(update.nodeId, Attributes.Style, update.style)
            }

            is NodeCascadeUpdate.TransformChange -> {
                current = current.set(update.nodeId, Attributes.Transform, update.transform)
            }

            is NodeCascadeUpdate.GeometryChange -> {
                current = applyGeometryCascadeUpdate(current, update)
            }
        }
    }
    return current.root
}

/**
 * Apply a [NodeCascadeUpdate.GeometryChange] to [doc] by looking up the node
 * and routing each already-coerced [GeometryUpdate] via [applyGeometryCssToDoc].
 * Each non-applicable property is silently skipped. Returns the updated document.
 */
private fun applyGeometryCascadeUpdate(
    doc: SvgDocument,
    update: NodeCascadeUpdate.GeometryChange,
): SvgDocument {
    var current = doc
    for (geometry in update.geometry) {
        val found = current.findById(update.nodeId) ?: break
        when (found) {
            is SvgStylable -> current = applyGeometryCssToDoc(current, update.nodeId, found, geometry)

            is SvgFilter,
            is SvgGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> break
        }
    }
    return current
}

/**
 * Apply one coerced geometry declaration to the node in [doc] identified by
 * [nodeId]. Returns [doc] unchanged when the property does not apply to the
 * shape — value coercion already happened in the cascade, so nothing
 * is re-parsed here.
 *
 * Dispatches through the typed per-shape attribute lenses so the update goes
 * through the document's structural-sharing path.
 */
private fun applyGeometryCssToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    node: SvgStylable,
    geometry: GeometryUpdate,
): SvgDocument =
    when (node) {
        is SvgRect -> {
            applyRectGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgCircle -> {
            applyCircleGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgEllipse -> {
            applyEllipseGeometryToDoc(doc, nodeId, geometry)
        }

        is SvgLine -> {
            applyLineGeometryToDoc(doc, nodeId, geometry)
        }

        // Non-geometry shapes and containers — no geometry properties apply.
        is SvgPath,
        is SvgPolygon,
        is SvgPolyline,
        is SvgText,
        is SvgImage,
        is SvgUse,
        is SvgG,
        is SvgSvg,
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        -> {
            doc
        }
    }

/**
 * Applies one `<rect>` geometry declaration. `<rect>` has no `auto` radius
 * (that is an `<ellipse>` feature), so an `auto` `rx`/`ry` is ignored.
 */
private fun applyRectGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X -> doc.set(nodeId, SvgRect.X, geometry.value)

        is GeometryUpdate.Y -> doc.set(nodeId, SvgRect.Y, geometry.value)

        is GeometryUpdate.Width -> doc.set(nodeId, SvgRect.Width, geometry.value)

        is GeometryUpdate.Height -> doc.set(nodeId, SvgRect.Height, geometry.value)

        is GeometryUpdate.Rx -> geometry.value?.let { doc.set(nodeId, SvgRect.Rx, it) } ?: doc

        is GeometryUpdate.Ry -> geometry.value?.let { doc.set(nodeId, SvgRect.Ry, it) } ?: doc

        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Applies one `<circle>` geometry declaration; `cx`, `cy` and `r` apply. */
private fun applyCircleGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.Cx -> doc.set(nodeId, SvgCircle.Cx, geometry.value)

        is GeometryUpdate.Cy -> doc.set(nodeId, SvgCircle.Cy, geometry.value)

        is GeometryUpdate.R -> doc.set(nodeId, SvgCircle.R, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/**
 * Applies one `<ellipse>` geometry declaration. `rx`/`ry` carry a null value
 * for the keyword `auto`, written straight through as a null radius (mirroring
 * the other axis per SVG2 §10.4).
 */
private fun applyEllipseGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.Cx -> doc.set(nodeId, SvgEllipse.Cx, geometry.value)

        is GeometryUpdate.Cy -> doc.set(nodeId, SvgEllipse.Cy, geometry.value)

        is GeometryUpdate.Rx -> doc.set(nodeId, SvgEllipse.Rx, geometry.value)

        is GeometryUpdate.Ry -> doc.set(nodeId, SvgEllipse.Ry, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.R,
        is GeometryUpdate.X1,
        is GeometryUpdate.Y1,
        is GeometryUpdate.X2,
        is GeometryUpdate.Y2,
        -> doc
    }

/** Applies one `<line>` geometry declaration; the endpoint coordinates apply. */
private fun applyLineGeometryToDoc(
    doc: SvgDocument,
    nodeId: NodeId,
    geometry: GeometryUpdate,
): SvgDocument =
    when (geometry) {
        is GeometryUpdate.X1 -> doc.set(nodeId, SvgLine.X1, geometry.value)

        is GeometryUpdate.Y1 -> doc.set(nodeId, SvgLine.Y1, geometry.value)

        is GeometryUpdate.X2 -> doc.set(nodeId, SvgLine.X2, geometry.value)

        is GeometryUpdate.Y2 -> doc.set(nodeId, SvgLine.Y2, geometry.value)

        is GeometryUpdate.X,
        is GeometryUpdate.Y,
        is GeometryUpdate.Width,
        is GeometryUpdate.Height,
        is GeometryUpdate.Rx,
        is GeometryUpdate.Ry,
        is GeometryUpdate.Cx,
        is GeometryUpdate.Cy,
        is GeometryUpdate.R,
        -> doc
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
        // carry no style surface and are never matched against author CSS rules.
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
    val result = matchAndMerge(rules = rules, context = context, reader = reader, warn = warn)

    // Style change (CoW: only add update when actually different).
    if (result.style != node.style) {
        out.add(NodeCascadeUpdate.StyleChange(node.nodeId, result.style))
    }

    // Transform change via CSS `transform:` declaration.
    val transformValue = result.transform
    if (transformValue != null) {
        val parsed = parseSvgTransform(transformValue)
        if (parsed != null && parsed != node.transform) {
            out.add(NodeCascadeUpdate.TransformChange(node.nodeId, parsed))
        }
        // Malformed transform value → silently ignore (spec-specified behaviour).
    }

    // Geometry changes.
    if (result.geometry.isNotEmpty()) {
        out.add(NodeCascadeUpdate.GeometryChange(node.nodeId, result.geometry))
    }

    return key
}

/** Sealed hierarchy of cascade updates, one per changed attribute type per node. */
private sealed interface NodeCascadeUpdate {
    /** The [NodeId] of the node to update. */
    val nodeId: NodeId

    /** A style-field update — [style] is the full merged [Style]. */
    class StyleChange(
        override val nodeId: NodeId,
        val style: Style,
    ) : NodeCascadeUpdate

    /** A transform update — [transform] is the parsed [Affine]. */
    class TransformChange(
        override val nodeId: NodeId,
        val transform: Affine,
    ) : NodeCascadeUpdate

    /** A geometry update — [geometry] holds the cascade's coerced declarations. */
    class GeometryChange(
        override val nodeId: NodeId,
        val geometry: List<GeometryUpdate>,
    ) : NodeCascadeUpdate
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
