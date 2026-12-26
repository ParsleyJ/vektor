package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.CompositeOperator
import com.parsleyj.vektor.core.model.DisplacementChannel
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgMixBlendMode
import com.parsleyj.vektor.parser.internal.inbound.svg.issueName
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

private const val MERGE_NODE_ELEMENT = "feMergeNode"

// Compositing filter-primitive handlers (split from ElementHandlers.kt):
// the `fe*` primitives that combine or re-sample nodes of the filter graph —
// `feBlend`, `feComposite`, `feMerge`, `feDisplacementMap`, `feTile`.

/**
 * Parse an `<feBlend>` primitive. Reads `mode` (the shared
 * `mix-blend-mode` keyword set via [parseSvgMixBlendMode]; absent or
 * unrecognised → `normal`, the §15.12 lacuna) and `in2` (same rules as `in`).
 */
internal fun parseFeBlend(ctx: ParseContext): FilterPrimitive.Blend {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.ifEmpty { null }
    val mode = ctx.pull.attribute("mode")?.let { parseSvgMixBlendMode(it) } ?: BlendMode.Normal
    return FilterPrimitive.Blend(mode = mode, input2 = input2, subregion = subregion, input = io.input, result = io.result)
}

/**
 * Parse an `<feComposite>` primitive. Reads `operator` (the five
 * Porter-Duff keywords plus `arithmetic`; absent/unrecognised → `over`, the
 * §15.13 lacuna), the `k1`..`k4` arithmetic coefficients (each defaulting to
 * 0), and `in2`.
 */
internal fun parseFeComposite(ctx: ParseContext): FilterPrimitive.Composite {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.ifEmpty { null }
    val operator =
        when (ctx.pull.attribute("operator")?.trim()) {
            "in" -> CompositeOperator.In
            "out" -> CompositeOperator.Out
            "atop" -> CompositeOperator.Atop
            "xor" -> CompositeOperator.Xor
            "arithmetic" -> CompositeOperator.Arithmetic
            else -> CompositeOperator.Over
        }
    return FilterPrimitive.Composite(
        operator = operator,
        k1 = ctx.readAttr("k1", ::parseSvgFloat) ?: 0f,
        k2 = ctx.readAttr("k2", ::parseSvgFloat) ?: 0f,
        k3 = ctx.readAttr("k3", ::parseSvgFloat) ?: 0f,
        k4 = ctx.readAttr("k4", ::parseSvgFloat) ?: 0f,
        input2 = input2,
        subregion = subregion,
        input = io.input,
        result = io.result,
    )
}

/**
 * Parse an `<feMerge>` primitive. Consumes its own `feMergeNode`
 * children to the matching END tag (like [parseFeComponentTransfer]), reading
 * each child's `in` attribute into [FilterPrimitive.Merge.nodeInputs] in
 * document order (bottom-to-top stacking, SVG §15.20). Non-feMergeNode
 * children are skipped with an Info issue.
 */
internal fun parseFeMerge(ctx: ParseContext): FilterPrimitive.Merge {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    if (ctx.pull.selfClose) {
        return FilterPrimitive.Merge(nodeInputs = persistentListOf(), subregion = subregion, input = io.input, result = io.result)
    }
    val nodeInputs = mutableListOf<String?>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.START -> {
                val childName = ctx.pull.name
                if (childName == MERGE_NODE_ELEMENT) {
                    nodeInputs +=
                        ctx.pull
                            .attribute("in")
                            ?.trim()
                            ?.ifEmpty { null }
                    if (!ctx.pull.selfClose) {
                        ctx.skipToMatchingEnd(childName)
                    }
                } else {
                    ctx.recordIssue(
                        Severity.Info,
                        "skipping unsupported element <${childName.issueName()}> inside <feMerge>",
                        source = ctx.currentLoc(),
                    )
                    if (!ctx.pull.selfClose) {
                        ctx.skipToMatchingEnd(childName)
                    }
                }
            }

            XmlEvent.END -> {
                return FilterPrimitive.Merge(
                    nodeInputs = nodeInputs.toPersistentList(),
                    subregion = subregion,
                    input = io.input,
                    result = io.result,
                )
            }

            XmlEvent.TEXT -> {
                Unit
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <feMerge>",
        source = ctx.currentLoc(),
    )
    return FilterPrimitive.Merge(
        nodeInputs = nodeInputs.toPersistentList(),
        subregion = subregion,
        input = io.input,
        result = io.result,
    )
}

/**
 * Parse an `<feDisplacementMap>` primitive. Reads `scale`
 * (default 0 — identity displacement), the `xChannelSelector` /
 * `yChannelSelector` keywords (absent/unrecognised → `A`, the §15.15
 * lacuna), and `in2` (the displacement map).
 */
internal fun parseFeDisplacementMap(ctx: ParseContext): FilterPrimitive.DisplacementMap {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    val input2 =
        ctx.pull
            .attribute("in2")
            ?.trim()
            ?.ifEmpty { null }
    return FilterPrimitive.DisplacementMap(
        scale = ctx.readAttr("scale", ::parseSvgFloat) ?: 0f,
        xChannelSelector = parseDisplacementChannel(ctx.pull.attribute("xChannelSelector")),
        yChannelSelector = parseDisplacementChannel(ctx.pull.attribute("yChannelSelector")),
        input2 = input2,
        subregion = subregion,
        input = io.input,
        result = io.result,
    )
}

/**
 * Parse an `<feTile>` primitive: pure graph wiring — `in`,
 * `result`, and the subregion pair (source = the input node's subregion,
 * destination = this node's own) are everything the op needs.
 */
internal fun parseFeTile(ctx: ParseContext): FilterPrimitive.Tile {
    val io = filterIoAttrs(ctx)
    val subregion = filterSubregionAttrs(ctx)
    return FilterPrimitive.Tile(subregion = subregion, input = io.input, result = io.result)
}

/** Map a channel-selector keyword to [DisplacementChannel]; absent/unknown → A (§15.15 lacuna). */
private fun parseDisplacementChannel(raw: String?): DisplacementChannel =
    when (raw?.trim()) {
        "R" -> DisplacementChannel.R
        "G" -> DisplacementChannel.G
        "B" -> DisplacementChannel.B
        else -> DisplacementChannel.A
    }
