package com.parsleyj.vektor.feature.write.domain

import com.parsleyj.vektor.document.InternalVektorApi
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
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withChildrenOf
import com.parsleyj.vektor.document.model.internal.domain.withRuns
import com.parsleyj.vektor.document.model.internal.domain.withStyle
import com.parsleyj.vektor.document.model.internal.domain.withStyleOf
import com.parsleyj.vektor.document.model.internal.domain.withTile
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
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
@InternalVektorApi
public fun alphaToOpacity(
    doc: SvgDocument,
    reach: UseReach,
): SvgSvg =
    if (hasTranslucentPaint(node = doc.root)) {
        AlphaToOpacity(reach = reach).root(root = doc.root)
    } else {
        doc.root
    }

private fun hasTranslucentPaint(node: SvgNode): Boolean =
    when (node) {
        is SvgContainer -> {
            hasTranslucentPaint(style = node.style) || node.children.any(predicate = ::hasTranslucentPaint)
        }

        is SvgText -> {
            hasTranslucentPaint(style = node.style) ||
                node.runs.any { anyStyle(run = it, test = ::hasTranslucentPaint) }
        }

        is SvgGraphic, is SvgUse -> {
            hasTranslucentPaint(style = node.style)
        }

        is SvgPattern -> {
            hasTranslucentPaint(style = node.style) || node.tile.any(predicate = ::hasTranslucentPaint)
        }

        is SvgGradient, is SvgSolidColor, is SvgFilter, is SvgView,
        is SvgTitle, is SvgDesc, is SvgMetadata,
        -> {
            false
        }
    }

private fun hasTranslucentPaint(style: Style): Boolean =
    listOf(style.fill, style.stroke).any {
        it != null &&
            translucentColor(paint = it) != null
    }

/**
 * An element can take only the colour or only the opacity from its parent, so an element below a changed
 * one gets an opacity of its own where the inherited one no longer fits its colour.
 */
private class AlphaToOpacity(
    private val reach: UseReach,
) {
    private val atTarget =
        PaintOpacities(
            fill = atTarget(donorOpacities = reach.donors.values.map { it.fillOpacity }),
            stroke = atTarget(donorOpacities = reach.donors.values.map { it.strokeOpacity }),
        )

    internal fun root(root: SvgSvg): SvgSvg {
        val written = write(node = root, parent = PaintOpacities(fill = INITIAL_OPACITY, stroke = INITIAL_OPACITY))
        return root
            .withStyleOf(style = written.style)
            .withChildrenOf(newChildren = children(nodes = root.children, inherited = written.inEffect))
    }

    private fun children(
        nodes: List<SvgNode>,
        inherited: PaintOpacities,
    ): PersistentList<SvgNode> = nodes.map { node(node = it, inherited = inherited) }.toPersistentList()

    private fun node(
        node: SvgNode,
        inherited: PaintOpacities,
    ): SvgNode =
        when (node) {
            is SvgContainer -> {
                val written = write(node = node, parent = inherited)
                node
                    .withChildren(
                        newChildren = children(nodes = node.children, inherited = written.inEffect),
                    ).withStyle(style = written.style)
            }

            is SvgText -> {
                val written = write(node = node, parent = inherited)
                node
                    .withRuns(
                        runs =
                            runs(
                                runs = node.runs,
                                inherited = written.inEffect,
                                canMoveAlpha =
                                    node.nodeId !in reach.donors,
                            ),
                    ).withStyleOf(style = written.style)
            }

            is SvgGraphic, is SvgUse -> {
                node.withStyle(style = write(node = node, parent = inherited).style)
            }

            is SvgPattern -> {
                val written = write(node = node, parent = inherited)
                node
                    .withTile(tile = children(nodes = node.tile, inherited = written.inEffect))
                    .withStyleOf(style = written.style)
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
        return writtenStyle(own = node.style, inherited = inherited, canMoveAlpha = node.nodeId !in reach.donors)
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
): PersistentList<SvgTextRun> =
    runs
        .map {
            run(run = it, inherited = inherited, canMoveAlpha = canMoveAlpha)
        }.toPersistentList()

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
            val written = writtenStyle(own = run.style, inherited = inherited, canMoveAlpha = canMoveAlpha)
            run.copy(
                style = written.style,
                runs = runs(runs = run.runs, inherited = written.inEffect, canMoveAlpha = canMoveAlpha),
            )
        }

        is SvgTextRun.Tref -> {
            run.copy(style = writtenStyle(own = run.style, inherited = inherited, canMoveAlpha = canMoveAlpha).style)
        }

        is SvgTextRun.TextPath -> {
            val written = writtenStyle(own = run.style, inherited = inherited, canMoveAlpha = canMoveAlpha)
            run.copy(
                style = written.style,
                runs = runs(runs = run.runs, inherited = written.inEffect, canMoveAlpha = canMoveAlpha),
            )
        }
    }

private fun writtenStyle(
    own: Style,
    inherited: PaintOpacities,
    canMoveAlpha: Boolean,
): WrittenStyle {
    val fill =
        writtenPaint(
            own = own.fill,
            ownOpacity = own.fillOpacity,
            inherited = inherited.fill,
            canMoveAlpha = canMoveAlpha,
        )
    val stroke =
        writtenPaint(
            own = own.stroke,
            ownOpacity = own.strokeOpacity,
            inherited = inherited.stroke,
            canMoveAlpha = canMoveAlpha,
        )
    return WrittenStyle(
        style =
            own.copy(
                fill = fill.paint,
                stroke = stroke.paint,
                fillOpacity = fill.opacity,
                strokeOpacity = stroke.opacity,
            ),
        inEffect = PaintOpacities(fill = fill.inEffect, stroke = stroke.inEffect),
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
            own?.let(block = ::translucentColor)
        } else {
            null
        }
    val alpha =
        when {
            own == null -> inherited.alpha
            moved != null -> moved.a
            else -> 1f
        }
    val inEffect = OpacityInEffect(authored = opacity, alpha = alpha)
    return WrittenPaint(
        paint = moved?.let { Paint.Solid(color = it.copy(a = 1f)) } ?: own,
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
            translucent(c = paint.color)
        }

        is Paint.None, is Paint.CurrentColor, is Paint.Ref, is Paint.ContextFill, is Paint.ContextStroke -> {
            null
        }
    }
