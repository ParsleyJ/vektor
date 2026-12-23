package com.parsleyj.vektor.parser.internal.inbound.svg

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.model.ConditionalProcessing
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgGradient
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
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.parser.internal.inbound.svg.handlers.ParseContext
import com.parsleyj.vektor.remove

/**
 * Prune the parsed SVG tree so that conditional-processing constraints are
 * satisfied before the document is built (ADR-0012).
 *
 * **Behaviour:**
 * - If [root]'s own conditional attributes fail, returns a root with no
 *   children (blank canvas).
 * - For each group flagged as a `<switch>` in [ParseContext.switchGroups]:
 *   keeps the FIRST direct child whose conditional attributes all pass; all
 *   other children are removed. If no child passes the group is emptied.
 * - Outside `<switch>`: renderable nodes (`<g>`, graphics, `<use>`, `<image>`,
 *   `<text>`) whose conditional attributes fail are removed wholesale (their
 *   subtree with them). Definitional nodes (`<clipPath>`, `<defs>`, `<symbol>`,
 *   gradients, `<filter>`, `<pattern>`) are immune — see [isConditionallyImmune].
 * - Passing nodes and immune nodes are recursed into so nested switches and
 *   deeper pruning apply transitively.
 * - Unchanged subtrees are kept reference-equal to the input (structural sharing).
 *
 * Called at parse time, after the CSS cascade and before `Build.document`, so
 * the downstream projection pipeline never sees the pruned subtrees.
 *
 * @param ctx the parse context carrying [ParseContext.conditionalAttrs],
 *   [ParseContext.switchGroups], and [ParseContext.systemLanguages].
 * @param root the post-cascade root to prune.
 * @return the pruned root; equal to [root] when nothing was removed.
 */
internal fun applyConditionalProcessing(
    ctx: ParseContext,
    root: SvgSvg,
): SvgSvg {
    // Root evaluation: if the root svg's own conditional attrs fail, produce
    // an empty document (blank canvas). Matches the resvg oracle for on-svg.svg.
    // SvgSvg.copy() is internal to its module, so we use the same remove-via-doc
    // mechanism as the regular prune path: collect all direct-child ids and remove them.
    val rootCp = ctx.conditionalAttrs[root.nodeId]
    if (!evaluateConditional(rootCp, ctx.systemLanguages)) {
        if (root.children.isEmpty()) {
            return root
        }
        var emptyDoc = Build.document(root)
        for (child in root.children) {
            emptyDoc = emptyDoc.remove(child.nodeId)
        }
        return emptyDoc.root
    }

    val toRemove = mutableListOf<NodeId>()
    // Walk the root's children — the root itself has already been tested above.
    collectRemovals(
        container = root,
        ctx = ctx,
        out = toRemove,
        isSwitch = false,
    )
    if (toRemove.isEmpty()) {
        return root
    }

    var doc = Build.document(root)
    for (nodeId in toRemove) {
        doc = doc.remove(nodeId)
    }
    return doc.root
}

/**
 * Walk [container]'s children, appending NodeIds of nodes that should be pruned
 * into [out].
 *
 * When [isSwitch] is `true`, the children are treated as `<switch>` candidates:
 * the first passing child is kept; all others (including any after the first
 * pass) are collected for removal. Children that are NOT collected for removal
 * are recursed into (to handle nested switches or outside-switch pruning in
 * deeper subtrees).
 *
 * When [isSwitch] is `false`, each renderable child is tested individually: a
 * failing child is added to [out] without recursing (its subtree is removed
 * wholesale); a passing child is recursed into only if it is itself an
 * [SvgContainer]. Definition nodes ([isConditionallyImmune]) are never removed
 * on this path — only recursed into.
 *
 * File-level private fun (not local) per the house rule.
 */
private fun collectRemovals(
    container: SvgContainer,
    ctx: ParseContext,
    out: MutableList<NodeId>,
    isSwitch: Boolean,
) {
    when {
        isSwitch -> collectSwitchChildRemovals(container, ctx, out)
        else -> collectOutsideSwitchRemovals(container, ctx, out)
    }
}

/**
 * Switch-collapse: scan [container]'s direct children in document order and keep
 * the FIRST whose [evaluateConditional] passes; collect all others for removal.
 * Recurses into the winner (if it is an [SvgContainer]) so nested
 * switches / outside-switch prune are applied within the selected branch.
 */
private fun collectSwitchChildRemovals(
    container: SvgContainer,
    ctx: ParseContext,
    out: MutableList<NodeId>,
) {
    var winnerFound = false
    for (child in container.children) {
        val cp = ctx.conditionalAttrs[child.nodeId]
        val passes = evaluateConditional(cp, ctx.systemLanguages)
        when {
            !winnerFound && passes -> {
                winnerFound = true
                // Recurse into the winner for nested conditional handling.
                recurseIfContainer(child, ctx, out)
            }

            else -> {
                // Either this is after the winner, or this child failed —
                // either way, drop it.
                out.add(child.nodeId)
            }
        }
    }
}

/**
 * Outside-switch prune: for each direct child of [container], skip [SvgNode]s
 * that are [isConditionallyImmune] (definition nodes — `<clipPath>`, `<defs>`,
 * `<symbol>`, gradients, `<filter>`, `<pattern>`) and only recurse into them.
 * For renderable nodes, evaluate conditional attrs: failing nodes are added to
 * [out] (whole subtree removed); passing nodes are recursed into.
 *
 * Immunity rule pinned by the resvg oracle: with `--languages en`, resvg renders
 * `on-clipPath.svg` / `on-defs.svg` / `on-linearGradient.svg` with the
 * definition node active (gradient fills the rect, clip shapes the rect), even
 * though the definition carries `systemLanguage="ru-RU"`. Only renderable nodes
 * and `<g>` groups are subject to outside-switch conditional removal.
 */
private fun collectOutsideSwitchRemovals(
    container: SvgContainer,
    ctx: ParseContext,
    out: MutableList<NodeId>,
) {
    for (child in container.children) {
        if (isConditionallyImmune(child)) {
            // Definition nodes are never removed on the outside-switch path;
            // recurse into them so their own children can still be processed.
            recurseIfContainer(child, ctx, out)
        } else {
            val cp = ctx.conditionalAttrs[child.nodeId]
            val passes = evaluateConditional(cp, ctx.systemLanguages)
            if (!passes) {
                out.add(child.nodeId)
            } else {
                recurseIfContainer(child, ctx, out)
            }
        }
    }
}

/**
 * Return `true` for nodes that are immune to outside-switch conditional pruning.
 *
 * Definition nodes — `<clipPath>`, `<defs>`, `<symbol>`, gradient elements,
 * `<filter>`, `<pattern>` — are immune: resvg does not prune them based on
 * `systemLanguage` / `requiredFeatures` / `requiredExtensions` when they appear
 * outside a `<switch>`. Their conditional attributes are ignored for the
 * outside-switch prune pass; only renderable nodes (`<g>`, shapes, `<use>`,
 * `<image>`, `<text>`) are subject to removal.
 */
private fun isConditionallyImmune(node: SvgNode): Boolean =
    when (node) {
        // Definition nodes — immune to outside-switch conditional pruning.
        is SvgClipPath,
        is SvgMask,
        is SvgMarker,
        is SvgDefs,
        is SvgSymbol,
        is SvgGradient,
        is SvgFilter,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        -> true

        // Accessibility / metadata nodes — no rendering contribution; immune.
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> true

        // Renderable nodes — subject to outside-switch conditional removal.
        is SvgSvg,
        is SvgG,
        is SvgUse,
        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgText,
        -> false
    }

/**
 * Recurse into [node] if it is an [SvgContainer], deciding the switch /
 * outside-switch mode by consulting [ParseContext.switchGroups].
 * Non-container nodes (graphics, use, a11y, definitional) have no
 * children to inspect and are skipped.
 */
private fun recurseIfContainer(
    node: SvgNode,
    ctx: ParseContext,
    out: MutableList<NodeId>,
) {
    when (node) {
        is SvgContainer -> {
            val isSwitchGroup = node.nodeId in ctx.switchGroups
            collectRemovals(container = node, ctx = ctx, out = out, isSwitch = isSwitchGroup)
        }

        // Definitional and leaf nodes — no children to walk for conditional processing.
        is SvgFilter,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgUse,
        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgText,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            Unit
        }
    }
}

/**
 * Evaluate whether an element with conditional-processing attributes [cp] passes
 * against the configured [systemLanguages].
 *
 * Semantics (SVG 1.1 §5.8.1 + AndroidSVG parity):
 * - `requiredFeatures`: `null` (absent) → passes. Non-null → EVERY token must be
 *   in [SUPPORTED_SVG_FEATURES]; any token not found → fails.
 * - `requiredExtensions`: `null` (absent) → passes. Non-null AND non-empty →
 *   always fails (VeKTor supports no extensions, matches AndroidSVG). Present but
 *   empty list → passes (the attribute was declared but carried no tokens).
 * - `systemLanguage`: `null` (absent) → passes. Non-null → passes when ANY tag in
 *   the list prefix-matches ANY configured language via BCP-47 primary-subtag
 *   comparison: tag `t` matches config entry `c` iff (case-insensitive)
 *   `t == c` OR `t.startsWith(c + "-")`. An empty list passes vacuously.
 * - A `null` [cp], or a `cp` whose every field is `null`, always passes.
 * - All three conditions are ANDed — every present condition must pass.
 */
internal fun evaluateConditional(
    cp: ConditionalProcessing?,
    systemLanguages: List<String>,
): Boolean {
    if (cp == null) {
        return true
    }
    return evaluateRequiredExtensions(cp.requiredExtensions) &&
        evaluateRequiredFeatures(cp.requiredFeatures) &&
        evaluateSystemLanguage(cp.systemLanguage, systemLanguages)
}

/**
 * Evaluate the `requiredExtensions` attribute: absent (`null`) passes; a
 * non-empty list always fails (VeKTor implements no extensions); an empty
 * present list passes.
 */
private fun evaluateRequiredExtensions(requiredExtensions: List<String>?): Boolean {
    if (requiredExtensions == null) {
        return true
    }
    return requiredExtensions.isEmpty()
}

/**
 * Evaluate the `requiredFeatures` attribute: absent (`null`) passes; every
 * listed URI must be in [SUPPORTED_SVG_FEATURES] (AND semantics). An empty
 * list passes vacuously.
 */
private fun evaluateRequiredFeatures(requiredFeatures: List<String>?): Boolean {
    if (requiredFeatures == null) {
        return true
    }
    return requiredFeatures.all { it in SUPPORTED_SVG_FEATURES }
}

/**
 * Evaluate the `systemLanguage` attribute against [systemLanguages]: absent
 * (`null`) passes; passes when ANY tag in [systemLanguage] matches ANY entry
 * in [systemLanguages] by BCP-47 primary-subtag prefix comparison. An empty
 * [systemLanguage] list passes vacuously.
 */
private fun evaluateSystemLanguage(
    systemLanguage: List<String>?,
    systemLanguages: List<String>,
): Boolean {
    if (systemLanguage == null) {
        return true
    }
    return systemLanguage.any { tag -> matchesAnyConfiguredLanguage(tag, systemLanguages) }
}

/**
 * Return `true` when [tag] (a BCP-47 language tag from the element's
 * `systemLanguage` attribute) matches any entry in [systemLanguages] (the
 * parser-configured list).
 *
 * Match rule (case-insensitive): `tag == config` OR `tag.startsWith(config + "-")`.
 * Config entry `"en"` therefore matches `"en"`, `"en-US"`, `"en-GB"` but not
 * `"ru"`, `"is"`, or `"ru-RU"`.
 */
private fun matchesAnyConfiguredLanguage(
    tag: String,
    systemLanguages: List<String>,
): Boolean {
    val tagLower = tag.lowercase()
    return systemLanguages.any { config ->
        val configLower = config.lowercase()
        tagLower == configLower || tagLower.startsWith("$configLower-")
    }
}

/**
 * The SVG feature URIs VeKTor reports as supported for `requiredFeatures`
 * matching.
 *
 * Best-effort and resvg-aligned: covers the SVG 1.1 §F.2 static-feature strings
 * for capabilities the VeKTor subset genuinely implements. Both the canonical
 * `http://www.w3.org/TR/SVG11/feature#` prefix and the legacy
 * `org.w3c.*`/`http://www.w3.org/TR/SVG/feature#` prefix forms are included
 * so the common fixture values resolve correctly.
 *
 * Add new entries here as VeKTor's coverage grows; remove entries that
 * prove inaccurate on the conformance test suite.
 */
internal val SUPPORTED_SVG_FEATURES: Set<String> =
    setOf(
        // --- SVG 1.1 canonical (http://www.w3.org/TR/SVG11/feature#…) ---
        "http://www.w3.org/TR/SVG11/feature#Structure",
        "http://www.w3.org/TR/SVG11/feature#BasicStructure",
        "http://www.w3.org/TR/SVG11/feature#Shape",
        "http://www.w3.org/TR/SVG11/feature#BasicShapes",
        "http://www.w3.org/TR/SVG11/feature#Image",
        "http://www.w3.org/TR/SVG11/feature#Gradient",
        "http://www.w3.org/TR/SVG11/feature#Text",
        "http://www.w3.org/TR/SVG11/feature#BasicText",
        "http://www.w3.org/TR/SVG11/feature#ClippingPaths",
        "http://www.w3.org/TR/SVG11/feature#BasicClippingPaths",
        "http://www.w3.org/TR/SVG11/feature#GraphicsAttribute",
        "http://www.w3.org/TR/SVG11/feature#BasicGraphicsAttribute",
        "http://www.w3.org/TR/SVG11/feature#Hyperlinking",
        "http://www.w3.org/TR/SVG11/feature#View",
        "http://www.w3.org/TR/SVG11/feature#SVG",
        "http://www.w3.org/TR/SVG11/feature#SVGDOM",
        "http://www.w3.org/TR/SVG11/feature#SVG-static",
        "http://www.w3.org/TR/SVG11/feature#SVGDOM-static",
        // --- Legacy SVG 1.0 / org.w3c.* spellings ---
        "org.w3c.svg",
        "org.w3c.svg.static",
        "org.w3c.dom.svg",
        "org.w3c.dom.svg.static",
        // --- Legacy http://www.w3.org/TR/SVG/feature# (no "11") spellings ---
        "http://www.w3.org/TR/SVG/feature#Structure",
        "http://www.w3.org/TR/SVG/feature#BasicStructure",
        "http://www.w3.org/TR/SVG/feature#Shape",
        "http://www.w3.org/TR/SVG/feature#BasicShapes",
        "http://www.w3.org/TR/SVG/feature#Image",
        "http://www.w3.org/TR/SVG/feature#Gradient",
        "http://www.w3.org/TR/SVG/feature#Text",
        "http://www.w3.org/TR/SVG/feature#BasicText",
        "http://www.w3.org/TR/SVG/feature#ClippingPaths",
        "http://www.w3.org/TR/SVG/feature#BasicClippingPaths",
    )
