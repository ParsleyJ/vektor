package com.parsleyj.vektor.render

import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.ClipDefinition
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.FillRule
import com.parsleyj.vektor.core.ImageLike
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.ResolvedPaint
import com.parsleyj.vektor.core.ResolvedStroke
import com.parsleyj.vektor.core.Size as CoreSize
import com.parsleyj.vektor.core.StrokeLineCap
import com.parsleyj.vektor.core.StrokeLineJoin
import com.parsleyj.vektor.core.viewBoxFit

/**
 * The default [TreeRenderer]: walks a projected [Renderable] tree and
 * emits fill-then-stroke Compose draw calls on a [DrawScope].
 *
 * Each [Renderable.ctm] is the node-local transform; nested groups
 * accumulate transforms naturally without an explicit CTM stack.
 */
internal class ComposeCanvasRenderer(
    private val paths: PathTranslator,
) : TreeRenderer {

    override fun draw(scope: DrawScope, tree: List<Renderable>) {
        for (node in tree) drawNode(scope, node)
    }

    private fun drawNode(scope: DrawScope, node: Renderable) {
        when (node) {
            is PathLike -> drawPath(scope, node)
            is Container -> drawContainer(scope, node)
            is ImageLike -> drawImage(scope, node)
        }
    }

    /**
     * Draws a resolved raster image fitted into [ImageLike.dst] per
     * its preserveAspectRatio, clipped to the dst rect (the image
     * viewport hides `slice` overflow). [ImageRef.Unresolved] sources
     * draw NOTHING — the projection already reported the issue and
     * the reserved bounds are all the lenient contract asks for. A
     * key minted by a foreign decoder (not [BitmapKey]) is treated
     * the same way.
     */
    private fun drawImage(scope: DrawScope, node: ImageLike) {
        val bitmap = when (val source = node.source) {
            is ImageRef.Unresolved -> return
            is ImageRef.Resolved -> when (val key = source.key) {
                is BitmapKey -> key.bitmap
                else -> return
            }
        }
        val dst = node.dst
        val fit = Affine.translate(dst.x, dst.y) * viewBoxFit(
            Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
            CoreSize(dst.width, dst.height),
            node.fit,
        )
        scope.applyCtm(node.ctm) {
            withClip(node.clip) {
                clipRect(dst.x, dst.y, dst.x + dst.width, dst.y + dst.height) {
                    applyCtm(fit) {
                        drawImage(bitmap, alpha = node.opacity)
                    }
                }
            }
        }
    }

    private fun drawContainer(scope: DrawScope, container: Container) {
        scope.applyCtm(container.ctm) {
            withClip(container.clip) {
                withGroupAlpha(container.opacity, container.bounds) {
                    for (child in container.children) drawNode(this, child)
                }
            }
        }
    }

    /**
     * Draws [node]'s fill, then its stroke, onto [scope].
     *
     * Paint order follows the SVG default: fill first, stroke on top,
     * so a stroke wider than zero overlays the fill edge. Nodes whose
     * fill is [ResolvedPaint.None] with no stroke are skipped entirely.
     *
     * When [PathLike.opacity] is `< 1` (a filled+stroked element with
     * partial element opacity), fill and stroke are drawn into one
     * offscreen layer composited at that alpha, so the stroke covers
     * the fill edge instead of blending against it.
     */
    private fun drawPath(scope: DrawScope, node: PathLike) {
        val stroke = node.stroke
        if (node.fill == ResolvedPaint.None && stroke == null) return

        val composePath = paths.translate(node.path).apply {
            fillType = node.fillRule.toPathFillType()
        }
        scope.applyCtm(node.ctm) {
            withClip(node.clip) {
                withGroupAlpha(node.opacity, node.bounds) {
                    drawShape(composePath, node.fill, stroke)
                }
            }
        }
    }

    /** Fill-then-stroke draw of one translated path (SVG paint order). */
    private fun DrawScope.drawShape(
        composePath: androidx.compose.ui.graphics.Path,
        fill: ResolvedPaint,
        stroke: ResolvedStroke?,
    ) {
        paintPath(composePath, fill, Fill)
        if (stroke != null) {
            paintPath(composePath, stroke.paint, stroke.toComposeStroke())
        }
    }

    /**
     * One paint application: solids by color (their composed alpha is
     * premultiplied into the color), gradients by platform brush with
     * the paint-level alpha applied as the draw's layer alpha.
     */
    private fun DrawScope.paintPath(
        composePath: androidx.compose.ui.graphics.Path,
        paint: ResolvedPaint,
        style: androidx.compose.ui.graphics.drawscope.DrawStyle,
    ) {
        when (paint) {
            ResolvedPaint.None -> Unit
            is ResolvedPaint.Solid -> drawPath(
                path = composePath,
                color = ComposeColor(paint.color.r, paint.color.g, paint.color.b, paint.color.a),
                style = style,
            )
            is ResolvedPaint.Gradient -> drawPath(
                path = composePath,
                brush = gradientBrush(paint),
                alpha = paint.alpha,
                style = style,
            )
        }
    }

    /**
     * Clip everything [block] draws to the materialized [clip] region
     * (node-local space — callers invoke this inside [applyCtm]).
     * `null` short-circuits to a plain [block] call.
     */
    private inline fun DrawScope.withClip(clip: ClipDefinition?, block: DrawScope.() -> Unit) {
        if (clip == null) {
            block()
        } else {
            clipPath(buildClipRegion(paths::translate, clip), ClipOp.Intersect) { block() }
        }
    }

    /**
     * Composite everything [block] draws as ONE group at [opacity].
     *
     * `opacity >= 1` short-circuits to a plain [block] call; `<= 0`
     * draws nothing (the subtree is invisible). Otherwise the draws go
     * into an offscreen layer bounded by [bounds] (node-local space —
     * callers invoke this inside their [applyCtm] scope) and the layer
     * is composited back at [opacity].
     *
     * **Gotcha:** the layer rect also clips: [bounds] must already
     * cover everything the block draws. [PathLike.bounds] is outset by
     * half the stroke width, but miter spikes beyond the miter-limit
     * ratio can still exceed it (documented on [PathLike.bounds]).
     */
    private inline fun DrawScope.withGroupAlpha(opacity: Float, bounds: Rect, block: DrawScope.() -> Unit) {
        when {
            opacity >= 1f -> block()
            opacity <= 0f -> Unit
            else -> {
                val canvas = drawContext.canvas
                canvas.saveLayer(
                    bounds.toComposeRect(),
                    ComposePaint().apply { alpha = opacity },
                )
                try {
                    block()
                } finally {
                    canvas.restore()
                }
            }
        }
    }

    /**
     * Converts this [ResolvedStroke] to the Compose [Stroke] draw style.
     *
     * Maps [ResolvedStroke.width], [ResolvedStroke.miterLimit], and the
     * cap/join enums onto their Compose counterparts. When
     * [ResolvedStroke.dashArray] is non-empty, installs a dash
     * [PathEffect] using [ResolvedStroke.dashOffset] as the phase;
     * an empty dash array yields a solid stroke with no path effect.
     *
     * **Gotcha:** [ResolvedStroke.dashArray] is already normalized to
     * even-length non-negative floats (odd-length source lists are
     * doubled at construction), so it is used as-is with no further
     * transformation.
     */
    private fun ResolvedStroke.toComposeStroke(): Stroke = Stroke(
        width = width,
        miter = miterLimit,
        cap = lineCap.toStrokeCap(),
        join = lineJoin.toStrokeJoin(),
        pathEffect = if (dashArray.isEmpty()) {
            null
        } else {
            PathEffect.dashPathEffect(dashArray.toFloatArray(), dashOffset)
        },
    )

    /**
     * Apply [transform] to [this] draw scope for the duration of
     * [block]. Identity transforms are short-circuited so flat docs
     * (every node at the root, identity local CTM) do not pay for
     * matrix push/pop.
     */
    private inline fun DrawScope.applyCtm(transform: Affine, block: DrawScope.() -> Unit) {
        if (transform == Affine.identity()) {
            block()
        } else {
            withTransform(transformBlock = {
                transform(transform.toComposeMatrix())
            }) { block() }
        }
    }

    /** Map the winding rule onto Compose's [PathFillType]. */
    private fun FillRule.toPathFillType(): PathFillType = when (this) {
        FillRule.NonZero -> PathFillType.NonZero
        FillRule.EvenOdd -> PathFillType.EvenOdd
    }

    /** Map the stroke endpoint shape onto Compose's [StrokeCap]. */
    private fun StrokeLineCap.toStrokeCap(): StrokeCap = when (this) {
        StrokeLineCap.Butt -> StrokeCap.Butt
        StrokeLineCap.Round -> StrokeCap.Round
        StrokeLineCap.Square -> StrokeCap.Square
    }

    /** Map the stroke corner shape onto Compose's [StrokeJoin]. */
    private fun StrokeLineJoin.toStrokeJoin(): StrokeJoin = when (this) {
        StrokeLineJoin.Miter -> StrokeJoin.Miter
        StrokeLineJoin.Round -> StrokeJoin.Round
        StrokeLineJoin.Bevel -> StrokeJoin.Bevel
    }
}
