package com.parsleyj.vektor.parser.internal.domain

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.document.model.ConditionalProcessing
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMarker
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.document.parentOf
import com.parsleyj.vektor.document.remove
import kotlinx.collections.immutable.persistentListOf

/** Up to this many rejected nodes, indexing the document for each costs less than moving their kept siblings twice. */
internal const val MAX_SINGLE_REMOVALS: Int = 16

/**
 * Prune the parsed SVG tree so that conditional-processing constraints are
 * satisfied before the document is built (ADR-0012).
 *
 * **Behaviour:**
 * - If [root]'s own conditional attributes fail, returns a root with no
 *   children (blank canvas).
 * - For each group flagged as a `<switch>` in [switchGroups]:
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
 * @param conditionalAttrs the conditional attributes recorded per node.
 * @param switchGroups the groups parsed from `<switch>` elements.
 * @param systemLanguages the configured user languages for `systemLanguage`.
 * @param root the post-cascade root to prune.
 * @return the pruned root; equal to [root] when nothing was removed.
 */
internal fun applyConditionalProcessing(
    conditionalAttrs: Map<NodeId, ConditionalProcessing>,
    switchGroups: Set<NodeId>,
    systemLanguages: List<String>,
    root: SvgSvg,
): SvgSvg {
    val rejected = mutableSetOf<NodeId>()
    if (evaluateConditional(cp = conditionalAttrs[root.nodeId], systemLanguages = systemLanguages)) {
        collectOutsideSwitchRemovals(
            container = root,
            conditionalAttrs = conditionalAttrs,
            switchGroups = switchGroups,
            systemLanguages = systemLanguages,
            out = rejected,
        )
    } else {
        // A failing root is a blank canvas. Matches the resvg oracle for on-svg.svg.
        root.children.mapTo(destination = rejected) { it.nodeId }
    }
    return when {
        rejected.isEmpty() -> root

        rejected.size <= MAX_SINGLE_REMOVALS ->
            rejected
                .fold(
                    initial = Build.document(root = root),
                ) { doc, id -> doc.remove(nodeId = id) }
                .root

        else -> withoutRejected(root = root, rejected = rejected)
    }
}

/**
 * [root] without the nodes in [rejected] and their subtrees.
 *
 * `remove` indexes the whole document again, so calling it for each node would cost the square of
 * their number; `move` costs the siblings after the node, the node's depth and the size of what it
 * moves. So each container that loses a child is emptied from its end back to the first rejected
 * one. The rejected children go to a bin, the kept ones wait on a shelf and return in order, and
 * one `remove` drops the bin.
 */
private fun withoutRejected(
    root: SvgSvg,
    rejected: Set<NodeId>,
): SvgSvg {
    val shelf = Build.g(children = persistentListOf())
    val bin = Build.g(children = persistentListOf(shelf))
    val original = Build.document(root = root)
    var doc = original.append(parentId = root.nodeId, child = bin)
    var binSize = bin.children.size
    for (container in rejected.mapNotNull { original.parentOf(nodeId = it) }.distinctBy { it.nodeId }) {
        val firstRejected = container.children.indexOfFirst { it.nodeId in rejected }
        val tail = container.children.drop(n = firstRejected).map { it.nodeId }
        var shelfSize = 0
        for (nodeId in tail.asReversed()) {
            doc =
                if (nodeId in rejected) {
                    doc.move(nodeId = nodeId, parentId = bin.nodeId, index = binSize++)
                } else {
                    doc.move(nodeId = nodeId, parentId = shelf.nodeId, index = shelfSize++)
                }
        }
        tail.filter { it !in rejected }.forEachIndexed { offset, nodeId ->
            doc = doc.move(nodeId = nodeId, parentId = container.nodeId, index = firstRejected + offset)
        }
    }
    return doc.remove(nodeId = bin.nodeId).root
}

/**
 * Switch-collapse: scan [container]'s direct children in document order and keep
 * the FIRST whose [evaluateConditional] passes; collect all others for removal.
 * Recurses into the winner (if it is an [SvgContainer]) so nested
 * switches / outside-switch prune are applied within the selected branch.
 */
private fun collectSwitchChildRemovals(
    container: SvgContainer,
    conditionalAttrs: Map<NodeId, ConditionalProcessing>,
    switchGroups: Set<NodeId>,
    systemLanguages: List<String>,
    out: MutableSet<NodeId>,
) {
    var winnerFound = false
    for (child in container.children) {
        val cp = conditionalAttrs[child.nodeId]
        val passes = evaluateConditional(cp = cp, systemLanguages = systemLanguages)
        when {
            !winnerFound && passes -> {
                winnerFound = true
                // Recurse into the winner for nested conditional handling.
                recurseIfContainer(
                    node = child,
                    conditionalAttrs = conditionalAttrs,
                    switchGroups = switchGroups,
                    systemLanguages = systemLanguages,
                    out = out,
                )
            }

            else -> {
                // Either this is after the winner, or this child failed —
                // either way, drop it.
                out.add(element = child.nodeId)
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
    conditionalAttrs: Map<NodeId, ConditionalProcessing>,
    switchGroups: Set<NodeId>,
    systemLanguages: List<String>,
    out: MutableSet<NodeId>,
) {
    for (child in container.children) {
        if (isConditionallyImmune(node = child)) {
            // Definition nodes are never removed on the outside-switch path;
            // recurse into them so their own children can still be processed.
            recurseIfContainer(
                node = child,
                conditionalAttrs = conditionalAttrs,
                switchGroups = switchGroups,
                systemLanguages = systemLanguages,
                out = out,
            )
        } else {
            val cp = conditionalAttrs[child.nodeId]
            val passes = evaluateConditional(cp = cp, systemLanguages = systemLanguages)
            if (!passes) {
                out.add(element = child.nodeId)
            } else {
                recurseIfContainer(
                    node = child,
                    conditionalAttrs = conditionalAttrs,
                    switchGroups = switchGroups,
                    systemLanguages = systemLanguages,
                    out = out,
                )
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
 * outside-switch mode by consulting [switchGroups].
 * Non-container nodes (graphics, use, a11y, definitional) have no
 * children to inspect and are skipped.
 */
private fun recurseIfContainer(
    node: SvgNode,
    conditionalAttrs: Map<NodeId, ConditionalProcessing>,
    switchGroups: Set<NodeId>,
    systemLanguages: List<String>,
    out: MutableSet<NodeId>,
) {
    when (node) {
        is SvgContainer -> {
            if (node.nodeId in switchGroups) {
                collectSwitchChildRemovals(
                    container = node,
                    conditionalAttrs = conditionalAttrs,
                    switchGroups = switchGroups,
                    systemLanguages = systemLanguages,
                    out = out,
                )
            } else {
                collectOutsideSwitchRemovals(
                    container = node,
                    conditionalAttrs = conditionalAttrs,
                    switchGroups = switchGroups,
                    systemLanguages = systemLanguages,
                    out = out,
                )
            }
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
 *   `t == c` OR `t.startsWith(c + "-")`. An empty list names no language and fails.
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
    return evaluateRequiredExtensions(requiredExtensions = cp.requiredExtensions) &&
        evaluateRequiredFeatures(requiredFeatures = cp.requiredFeatures) &&
        evaluateSystemLanguage(systemLanguage = cp.systemLanguage, systemLanguages = systemLanguages)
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
 * [systemLanguage] list names no language and fails.
 */
private fun evaluateSystemLanguage(
    systemLanguage: List<String>?,
    systemLanguages: List<String>,
): Boolean {
    if (systemLanguage == null) {
        return true
    }
    return systemLanguage.any { tag -> matchesAnyConfiguredLanguage(tag = tag, systemLanguages = systemLanguages) }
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
        tagLower == configLower || tagLower.startsWith(prefix = "$configLower-")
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
