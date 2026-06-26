package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.RenderEffectSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import kotlinx.collections.immutable.ImmutableList
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint
import com.parsleyj.vektor.core.geometry.Size as CoreSize

/**
 * The default [TreeRenderer]: walks a projected [Renderable] tree and
 * emits fill-then-stroke Compose draw calls on a [DrawScope].
 *
 * Each [Renderable.ctm] is the node-local transform; nested groups
 * accumulate transforms naturally without an explicit CTM stack.
 *
 * Path translation is confined to a single [draw] pass: each call
 * allocates its own [PathTranslator] (threaded explicitly to the draw
 * methods that translate), so nothing path-related is shared across
 * concurrent renders. Two coroutines/threads each calling [draw] on
 * distinct trees touch disjoint caches — no shared mutable state, no
 * data race (issue #39).
 */
internal class ComposeCanvasRenderer : TreeRenderer {
    override fun draw(
        scope: DrawScope,
        tree: List<Renderable>,
        textMeasurer: TextMeasurer?,
    ) {
        val paths = PathTranslator()
        for (node in tree) drawNode(scope, node, textMeasurer, paths)
    }

    private fun drawNode(
        scope: DrawScope,
        node: Renderable,
        textMeasurer: TextMeasurer?,
        paths: PathTranslator,
    ) {
        when (node) {
            is PathLike -> drawPath(scope, node, paths)

            is Container -> drawContainer(scope, node, textMeasurer, paths)

            is ImageLike -> drawImage(scope, node, paths)

            is TextLike -> drawTextNode(scope, node, textMeasurer, paths)

            // A slot is drawn by the Compose adapter's overlay, not the
            // canvas walk; the headless path draws nothing for it.
            is SlotMarker -> Unit
        }
    }

    /**
     * Draws a resolved raster image fitted into [ImageLike.dst] per
     * its preserveAspectRatio, clipped to the dst rect (the image
     * viewport hides `slice` overflow). [ImageRef.Unresolved] sources
     * draw NOTHING — the projection already reported the issue and
     * the reserved bounds are all the lenient contract asks for. A
     * foreign decoder's [ImageRef.CustomKey] this renderer does not
     * recognise (not [BitmapKey]) is treated the same way.
     *
     * Element opacity is composited through [withGroupAlpha] — the one
     * audited primitive paths and containers also use — with
     * [ImageLike.dst] as the group bounds and the bitmap drawn at
     * `alpha = 1f` inside the layer. (Output is unchanged from a direct
     * `drawImage(alpha = opacity)`: an image is a single primitive with
     * no self-overlap, so layer-at-k equals draw-at-k.)
     */
    private fun drawImage(
        scope: DrawScope,
        node: ImageLike,
        paths: PathTranslator,
    ) {
        if (!node.visible) return
        val bitmap =
            when (val source = node.source) {
                is ImageRef.Unresolved -> {
                    return
                }

                is ImageRef.Resolved -> {
                    when (val key = source.key) {
                        is BitmapKey -> key.bitmap

                        // A foreign decoder's CustomKey this renderer does
                        // not recognise: reserve the bounds, paint nothing —
                        // the same lenient contract as ImageRef.Unresolved.
                        is ImageRef.CustomKey -> return
                    }
                }
            }
        val dst = node.dst
        val fit =
            Affine.translate(dst.x, dst.y) *
                viewBoxFit(
                    Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
                    CoreSize(dst.width, dst.height),
                    node.fit,
                )
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                withGroupAlpha(node.opacity, node.dst) {
                    clipRect(dst.x, dst.y, dst.x + dst.width, dst.y + dst.height) {
                        applyCtm(fit) {
                            drawImage(
                                bitmap,
                                alpha = 1f,
                                filterQuality = node.imageRendering.toFilterQuality(),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun drawContainer(
        scope: DrawScope,
        container: Container,
        textMeasurer: TextMeasurer?,
        paths: PathTranslator,
    ) {
        scope.applyCtm(container.ctm) {
            withClip(container.clip, paths) {
                withGroupLayer(container.opacity, container.bounds, container.effect) {
                    for (child in container.children) drawNode(this, child, textMeasurer, paths)
                }
            }
        }
    }

    /**
     * Draw a [TextLike] through [textMeasurer] (no measurer → nothing
     * drawn; the caller surfaced the issue). Draw-ONLY: the pen model,
     * anchor chunking and baseline are resolved by the pure [layoutText],
     * which this consumes.
     *
     * Element opacity multiplies into each run's fill alpha rather
     * than paying an offscreen layer (runs of one text element do not
     * meaningfully overlap) — the single place that fold lives. SVG's
     * `y` is the BASELINE, so each run's top-left is the placed
     * `penY − firstBaseline`; a `null` fill run is laid out but not
     * painted (the skip is a draw concern).
     */
    private fun drawTextNode(
        scope: DrawScope,
        node: TextLike,
        textMeasurer: TextMeasurer?,
        paths: PathTranslator,
    ) {
        val measurer = textMeasurer ?: return
        val layout = layoutText(node, measurer)
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                for (chunk in layout.chunks) {
                    for (placed in chunk.runs) {
                        if (!placed.run.style.visible) continue
                        val fill = placed.run.style.fill ?: continue
                        val runColor = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity)
                        val runStartX = placed.penX + chunk.anchorShift
                        val runEndX =
                            runStartX +
                                placed.layout.size.width
                                    .toFloat()
                        drawText(
                            textLayoutResult = placed.layout,
                            color = runColor,
                            topLeft =
                                Offset(
                                    runStartX,
                                    placed.penY - placed.layout.firstBaseline,
                                ),
                        )
                        if (placed.run.style.textDecoration.overline) {
                            drawOverline(
                                startX = runStartX,
                                endX = runEndX,
                                baselineY = placed.penY,
                                firstBaseline = placed.layout.firstBaseline,
                                color = runColor,
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Draws [node]'s fill and stroke onto [scope] in the sequence dictated
     * by [PathLike.paintOrder] (fill/stroke/markers slots).
     *
     * Nodes whose fill is [ResolvedPaint.None] with no stroke are skipped
     * entirely. When [PathLike.opacity] is `< 1` (a filled+stroked element
     * with partial element opacity), fill and stroke are drawn into one
     * offscreen layer composited at that alpha, so the stroke covers the fill
     * edge instead of blending against it.
     */
    private fun drawPath(
        scope: DrawScope,
        node: PathLike,
        paths: PathTranslator,
    ) {
        if (!node.visible) return
        val stroke = node.stroke
        if (node.fill == ResolvedPaint.None && stroke == null) return

        // Apply the per-node winding rule to a defensive COPY of the
        // translated path: structurally-equal PathData shares one cached
        // instance within the draw pass, so mutating it in place would let
        // one node's fillType clobber another's (issue #39, plan §1/§3).
        // Mirrors buildClipRegion's copy-before-mutate pattern.
        val composePath =
            Path().apply {
                addPath(paths.translate(node.path))
                fillType = node.fillRule.toPathFillType()
            }
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                withGroupAlpha(node.opacity, node.bounds) {
                    drawShape(composePath, node.fill, stroke, node.paintOrder)
                }
            }
        }
    }

    /**
     * Paints fill/stroke in the resolved paint-order sequence.
     *
     * Each slot in [paintOrder] is visited in order; the MARKERS slot is a
     * no-op until PAI-9 (markers are unimplemented in v1). The canonical
     * FILL→STROKE→MARKERS order produces byte-identical output to the previous
     * hardcoded fill-then-stroke implementation.
     */
    private fun DrawScope.drawShape(
        composePath: Path,
        fill: ResolvedPaint,
        stroke: ResolvedStroke?,
        paintOrder: ImmutableList<PaintOrderSlot>,
    ) {
        for (slot in paintOrder) {
            when (slot) {
                PaintOrderSlot.FILL -> {
                    paintPath(composePath, fill, Fill)
                }

                PaintOrderSlot.STROKE -> {
                    if (stroke != null) {
                        paintPath(composePath, stroke.paint, stroke.toComposeStroke())
                    }
                }

                // Markers are deferred to PAI-9; this slot is intentionally inert in v1.
                PaintOrderSlot.MARKERS -> {
                    Unit
                }
            }
        }
    }

    /**
     * One paint application: solids by color (their composed alpha is
     * premultiplied into the color), gradients by platform brush with
     * the paint-level alpha applied as the draw's layer alpha.
     *
     * The solid-vs-gradient alpha fork is intentional-by-design, not an
     * oversight: a Compose [ComposeColor] carries an alpha channel (so a
     * solid folds its composed alpha straight into the color), but a
     * [androidx.compose.ui.graphics.Brush] does not — there is no way to
     * carry a group alpha on the brush the way [withGroupAlpha] folds one
     * into a solid's `Color`. So gradient opacity must ride the draw
     * call's own `alpha` parameter instead, which is why this branch is
     * deliberately NOT routed through [withGroupAlpha]. This is a real
     * platform constraint, kept and documented rather than unified away.
     */
    private fun DrawScope.paintPath(
        composePath: Path,
        paint: ResolvedPaint,
        style: androidx.compose.ui.graphics.drawscope.DrawStyle,
    ) {
        when (paint) {
            ResolvedPaint.None -> {
                Unit
            }

            is ResolvedPaint.Solid -> {
                drawPath(
                    path = composePath,
                    color = ComposeColor(paint.color.r, paint.color.g, paint.color.b, paint.color.a),
                    style = style,
                )
            }

            is ResolvedPaint.Gradient -> {
                // NOT routed through withGroupAlpha: a Brush cannot carry a
                // group alpha, so gradient opacity rides the draw's `alpha`
                // (the fill/stroke-opacity product; NOT baked into the stops).
                drawPath(
                    path = composePath,
                    brush = gradientBrush(paint),
                    alpha = paint.alpha,
                    style = style,
                )
            }

            is ResolvedPaint.Pattern -> {
                // Same Brush-alpha constraint as gradients: the pattern's
                // composed opacity rides the draw's `alpha` (a Brush carries
                // no alpha channel, so the group-alpha cannot be baked in).
                drawPath(
                    path = composePath,
                    brush = patternBrush(paint),
                    alpha = paint.alpha,
                    style = style,
                )
            }
        }
    }

    /**
     * Clip everything [block] draws to the materialized [clip] region
     * (node-local space — callers invoke this inside [applyCtm]).
     * `null` short-circuits to a plain [block] call.
     */
    private inline fun DrawScope.withClip(
        clip: ClipDefinition?,
        paths: PathTranslator,
        block: DrawScope.() -> Unit,
    ) {
        if (clip == null) {
            block()
        } else {
            clipPath(paths.buildClipRegion(clip), ClipOp.Intersect) { block() }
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
    private inline fun DrawScope.withGroupAlpha(
        opacity: Float,
        bounds: Rect,
        block: DrawScope.() -> Unit,
    ) {
        when {
            opacity >= 1f -> {
                block()
            }

            opacity <= 0f -> {
                Unit
            }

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
     * Route [block]'s draws through an offscreen layer that composes them
     * at [opacity] and, when [effect] is non-null, applies the filter.
     *
     * - `effect == null` → delegates to [withGroupAlpha] (the existing fast path;
     *   no extra saveLayer when opacity is also ≥ 1).
     * - `effect != null` → routes [block]'s draws through [renderWithEffect],
     *   which fully wraps them: it opens an effect layer using [bounds] (already
     *   outset by the effect's spread at projection time — see
     *   [FilterProjection.outsetBounds]), runs the children, and composites the
     *   layer back with the filter applied. Skiko attaches the native image-filter;
     *   Android records into a `RenderNode` (or an offscreen-bitmap fallback).
     *   This guarantees the blur halo has room to spread beyond the sharp edge.
     */
    private inline fun DrawScope.withGroupLayer(
        opacity: Float,
        bounds: Rect,
        effect: RenderEffectSpec?,
        noinline block: DrawScope.() -> Unit,
    ) {
        if (effect == null) {
            withGroupAlpha(opacity, bounds, block)
        } else {
            renderWithEffect(this, bounds, effect, opacity, block)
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
    private fun ResolvedStroke.toComposeStroke(): Stroke =
        Stroke(
            width = width,
            miter = miterLimit,
            cap = lineCap.toStrokeCap(),
            join = lineJoin.toStrokeJoin(),
            pathEffect =
                if (dashArray.isEmpty()) {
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
    private inline fun DrawScope.applyCtm(
        transform: Affine,
        block: DrawScope.() -> Unit,
    ) {
        if (transform == Affine.identity()) {
            block()
        } else {
            withTransform(transformBlock = {
                transform(transform.toComposeMatrix())
            }) { block() }
        }
    }

    /** Map the winding rule onto Compose's [PathFillType]. */
    private fun FillRule.toPathFillType(): PathFillType =
        when (this) {
            FillRule.NonZero -> PathFillType.NonZero
            FillRule.EvenOdd -> PathFillType.EvenOdd
        }

    /**
     * Map the image-rendering hint onto Compose's [FilterQuality].
     *
     * [ImageRendering.Smooth] maps to [FilterQuality.Low] — the Compose
     * default for `drawImage` — so existing image fixtures render
     * byte-identically after this change. [ImageRendering.Pixelated] maps
     * to [FilterQuality.None] (nearest-neighbour), preserving hard pixel edges.
     */
    private fun ImageRendering.toFilterQuality(): FilterQuality =
        when (this) {
            ImageRendering.Smooth -> FilterQuality.Low
            ImageRendering.Pixelated -> FilterQuality.None
        }

    /** Map the stroke endpoint shape onto Compose's [StrokeCap]. */
    private fun StrokeLineCap.toStrokeCap(): StrokeCap =
        when (this) {
            StrokeLineCap.Butt -> StrokeCap.Butt
            StrokeLineCap.Round -> StrokeCap.Round
            StrokeLineCap.Square -> StrokeCap.Square
        }

    /** Map the stroke corner shape onto Compose's [StrokeJoin]. */
    private fun StrokeLineJoin.toStrokeJoin(): StrokeJoin =
        when (this) {
            StrokeLineJoin.Miter -> StrokeJoin.Miter
            StrokeLineJoin.Round -> StrokeJoin.Round
            StrokeLineJoin.Bevel -> StrokeJoin.Bevel
        }
}

/**
 * Draw a horizontal overline rule from [startX] to [endX], colored by [color].
 *
 * Overline is not a Compose `TextDecoration` variant and must be drawn
 * manually by the renderer after each run's `drawText` call. The line is
 * placed above the layout-box top edge, derived from [firstBaseline] (the
 * distance from the layout-box top to the SVG baseline):
 *
 *   `y = baselineY - firstBaseline - firstBaseline * 0.3f`
 *
 * Stroke width is `firstBaseline / 12`, floored at 1 px — proportional to
 * font size.
 *
 * **Gotcha — fill only:** [color] is the run's resolved fill colour. No
 * stroke paint and no independent decoration colour are applied (v1 gap;
 * mirrors [TextDecoration]'s documented paint constraint).
 *
 * @param startX run-start x in node-local pen space (after anchor shift).
 * @param endX run-end x in node-local pen space.
 * @param baselineY SVG baseline y for the run.
 * @param firstBaseline layout-box top-to-baseline distance from [TextLayoutResult][androidx.compose.ui.text.TextLayoutResult].
 * @param color resolved run fill colour (opacity already folded in by the caller).
 */
private fun DrawScope.drawOverline(
    startX: Float,
    endX: Float,
    baselineY: Float,
    firstBaseline: Float,
    color: ComposeColor,
) {
    val strokeWidth = (firstBaseline / 12f).coerceAtLeast(1f)
    val lineY = baselineY - firstBaseline - firstBaseline * 0.3f
    drawLine(
        color = color,
        start = Offset(startX, lineY),
        end = Offset(endX, lineY),
        strokeWidth = strokeWidth,
    )
}
