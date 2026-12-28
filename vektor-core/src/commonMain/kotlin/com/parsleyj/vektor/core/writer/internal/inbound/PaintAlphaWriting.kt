package com.parsleyj.vektor.core.writer.internal.inbound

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
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.internal.domain.withChildren
import com.parsleyj.vektor.core.model.internal.domain.withStyle
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.toPersistentList

/**
 * The `fill-opacity` or `stroke-opacity` in effect at an element.
 *
 * @property authored the document's value, or null when it depends on the `<use>` that draws the element.
 * @property alpha the alpha taken out of the colour in effect. The file holds [authored] times [alpha].
 */
private data class OpacityInEffect(
    val authored: Float?,
    val alpha: Float,
)

private data class PaintOpacities(
    val fill: OpacityInEffect,
    val stroke: OpacityInEffect,
)

private data class WrittenPaint(
    val paint: Paint?,
    val opacity: Float?,
    val inEffect: OpacityInEffect,
)

private data class WrittenStyle(
    val style: Style,
    val inEffect: PaintOpacities,
)

private val INITIAL_OPACITY = OpacityInEffect(authored = 1f, alpha = 1f)
private val UNKNOWN_OPACITY = OpacityInEffect(authored = null, alpha = 1f)

/**
 * The root of [doc] with the alpha of fill and stroke colours multiplied into `fill-opacity` and
 * `stroke-opacity`, since an SVG 1.1 colour has no alpha (ADR-0027, amendment). The same root when no
 * colour has alpha.
 */
internal fun alphaToOpacity(
    doc: SvgDocument,
    reach: UseReach,
): SvgSvg =
    if (hasTranslucentPaint(doc.root)) {
        AlphaToOpacity(reach).root(doc.root)
    } else {
        doc.root
    }

private fun hasTranslucentPaint(node: SvgNode): Boolean =
    when (node) {
        is SvgContainer -> {
            hasTranslucentPaint(node.style) || node.children.any(::hasTranslucentPaint)
        }

        is SvgText -> {
            hasTranslucentPaint(node.style) || node.runs.any { anyStyle(it, ::hasTranslucentPaint) }
        }

        is SvgGraphic, is SvgUse -> {
            hasTranslucentPaint(node.style)
        }

        is SvgPattern -> {
            hasTranslucentPaint(node.style) || node.tile.any(::hasTranslucentPaint)
        }

        is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
        is SvgTitle, is SvgDesc, is SvgMetadata,
        -> {
            false
        }
    }

private fun hasTranslucentPaint(style: Style): Boolean = listOf(style.fill, style.stroke).any { it != null && translucentColor(it) != null }

/**
 * An element can take only the colour or only the opacity from its parent, so an element below a changed
 * one gets an opacity of its own where the inherited one no longer fits its colour.
 */
private class AlphaToOpacity(
    private val reach: UseReach,
) {
    private val atTarget =
        PaintOpacities(
            fill = atTarget(reach.donors.values.map { it.fillOpacity }),
            stroke = atTarget(reach.donors.values.map { it.strokeOpacity }),
        )

    internal fun root(root: SvgSvg): SvgSvg {
        val written = write(root, PaintOpacities(INITIAL_OPACITY, INITIAL_OPACITY))
        return root.copy(style = written.style, children = children(root.children, written.inEffect))
    }

    private fun children(
        nodes: List<SvgNode>,
        inherited: PaintOpacities,
    ): PersistentList<SvgNode> = nodes.map { node(it, inherited) }.toPersistentList()

    private fun node(
        node: SvgNode,
        inherited: PaintOpacities,
    ): SvgNode =
        when (node) {
            is SvgContainer -> {
                val written = write(node, inherited)
                node.withChildren(children(node.children, written.inEffect)).withStyle(written.style)
            }

            is SvgText -> {
                val written = write(node, inherited)
                node.copy(
                    style = written.style,
                    runs = runs(node.runs, written.inEffect, canMoveAlpha = node.nodeId !in reach.donors),
                )
            }

            is SvgGraphic, is SvgUse -> {
                node.withStyle(write(node, inherited).style)
            }

            is SvgPattern -> {
                val written = write(node, inherited)
                node.copy(style = written.style, tile = children(node.tile, written.inEffect))
            }

            is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
            is SvgTitle, is SvgDesc, is SvgMetadata,
            -> {
                node
            }
        }

    /** The style of [node]. A donor keeps its colours, because they can meet another opacity than its own. */
    private fun write(
        node: SvgStylable,
        parent: PaintOpacities,
    ): WrittenStyle {
        val inherited =
            if (node.nodeId in reach.targets) {
                atTarget
            } else {
                parent
            }
        return writtenStyle(node.style, inherited, canMoveAlpha = node.nodeId !in reach.donors)
    }
}

/** What a `<use>` target inherits: the initial value when no donor sets the property, else it differs by place. */
private fun atTarget(donorOpacities: List<Float?>): OpacityInEffect =
    if (donorOpacities.all { it == null }) {
        INITIAL_OPACITY
    } else {
        UNKNOWN_OPACITY
    }

private fun runs(
    runs: List<SvgTextRun>,
    inherited: PaintOpacities,
    canMoveAlpha: Boolean,
): PersistentList<SvgTextRun> = runs.map { run(it, inherited, canMoveAlpha) }.toPersistentList()

private fun run(
    run: SvgTextRun,
    inherited: PaintOpacities,
    canMoveAlpha: Boolean,
): SvgTextRun =
    when (run) {
        is SvgTextRun.Text -> {
            run
        }

        is SvgTextRun.Tspan -> {
            val written = writtenStyle(run.style, inherited, canMoveAlpha)
            run.copy(style = written.style, runs = runs(run.runs, written.inEffect, canMoveAlpha))
        }

        is SvgTextRun.Tref -> {
            run.copy(style = writtenStyle(run.style, inherited, canMoveAlpha).style)
        }

        is SvgTextRun.TextPath -> {
            val written = writtenStyle(run.style, inherited, canMoveAlpha)
            run.copy(style = written.style, runs = runs(run.runs, written.inEffect, canMoveAlpha))
        }
    }

private fun writtenStyle(
    own: Style,
    inherited: PaintOpacities,
    canMoveAlpha: Boolean,
): WrittenStyle {
    val fill = writtenPaint(own.fill, own.fillOpacity, inherited.fill, canMoveAlpha)
    val stroke = writtenPaint(own.stroke, own.strokeOpacity, inherited.stroke, canMoveAlpha)
    return WrittenStyle(
        own.copy(fill = fill.paint, stroke = stroke.paint, fillOpacity = fill.opacity, strokeOpacity = stroke.opacity),
        PaintOpacities(fill.inEffect, stroke.inEffect),
    )
}

private fun writtenPaint(
    own: Paint?,
    ownOpacity: Float?,
    inherited: OpacityInEffect,
    canMoveAlpha: Boolean,
): WrittenPaint {
    val opacity = ownOpacity ?: inherited.authored
    val moved =
        if (canMoveAlpha && opacity != null) {
            own?.let(::translucentColor)
        } else {
            null
        }
    val alpha =
        when {
            own == null -> inherited.alpha
            moved != null -> moved.a
            else -> 1f
        }
    val inEffect = OpacityInEffect(opacity, alpha)
    return WrittenPaint(
        paint = moved?.let { Paint.Solid(it.copy(a = 1f)) } ?: own,
        opacity =
            if (ownOpacity != null || inEffect != inherited) {
                opacity?.let { it * alpha }
            } else {
                null
            },
        inEffect = inEffect,
    )
}

/** The colour of [paint] when its alpha can move. Not a fallback's: the opacity would dim the paint server too. */
internal fun translucentColor(paint: Paint): Color.Resolved? =
    when (paint) {
        is Paint.Solid -> {
            translucent(paint.color)
        }

        is Paint.None, is Paint.CurrentColor, is Paint.Ref, is Paint.ContextFill, is Paint.ContextStroke -> {
            null
        }
    }
