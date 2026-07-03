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
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.paint.ResolvedStroke
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.FilterGraphSpec
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.BlendMode
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.ImageRendering
import com.parsleyj.vektor.core.style.PaintOrderSlot
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.StrokeLineJoin
import com.parsleyj.vektor.core.style.WritingMode
import kotlinx.collections.immutable.ImmutableList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.BlendMode as ComposeBlendMode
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
        // ambientScale starts at 1f: the root fit is already composed into
        // each root Renderable's own ctm by `toCanvas` (see ToCanvas.kt), so
        // drawNode's node.ctm handling picks it up without a separate seed.
        for (node in tree) drawNode(scope, node, textMeasurer, paths, ambientScale = 1f)
    }

    private fun drawNode(
        scope: DrawScope,
        node: Renderable,
        textMeasurer: TextMeasurer?,
        paths: PathTranslator,
        ambientScale: Float,
        srgbGradients: Boolean = false,
    ) {
        when (node) {
            is PathLike -> drawPath(scope, node, paths, ambientScale, srgbGradients)

            is Container -> drawContainer(scope, node, textMeasurer, paths, ambientScale, srgbGradients)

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
     * Element opacity is composited through [withGroupAlpha] with
     * [ImageLike.dst] as the group bounds and the bitmap drawn at
     * `alpha = 1f` inside the layer. (Output is unchanged from a direct
     * `drawImage(alpha = opacity)`: an image is a single primitive with
     * no self-overlap, so layer-at-k equals draw-at-k.)
     * Images carry no `mix-blend-mode` in the projection model, so
     * [withGroupAlpha] (opacity-only) is correct here.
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
        ambientScale: Float,
        srgbGradients: Boolean = false,
    ) {
        // The scale a child (or mask content, drawn in the same coordinate
        // frame — see withMask) sees once container.ctm is applied.
        val childScale = ambientScale * container.ctm.scaleFactor()
        scope.applyCtm(container.ctm) {
            withClip(container.clip, paths) {
                withMask(
                    mask = container.mask,
                    paths = paths,
                    textMeasurer = textMeasurer,
                    ambientScale = childScale,
                    drawMasked = {
                        withGroupLayer(
                            container.opacity,
                            container.bounds,
                            container.effect,
                            container.blendMode,
                            container.isolated,
                            drawNodes = { nodes -> for (n in nodes) drawNode(this, n, textMeasurer, paths, childScale) },
                        ) {
                            // Viewport background fill (issue #227): draw a filled rect
                            // covering the viewport before any content, when the root
                            // <svg> carries a `viewport-fill` property. The paint is
                            // already opacity-folded (viewport-fill-opacity × alpha).
                            val vFill = container.viewportFill
                            val vRect = container.viewportRect
                            if (vFill != null && vRect != null) {
                                drawViewportBackground(vFill, vRect)
                            }
                            for (child in container.children) drawNode(this, child, textMeasurer, paths, childScale, srgbGradients)
                        }
                    },
                )
            }
        }
    }

    /**
     * Route [drawMasked] through [renderWithMask] when [mask] is non-null,
     * using [mask.content] as the mask draw and [mask.region] as the clip rect.
     * The mask content is drawn by walking [MaskSpec.content] through the same
     * [drawNode] dispatch used for container children.
     *
     * `null` [mask] short-circuits to a plain [drawMasked] call (the fast path
     * for the overwhelming majority of elements).
     */
    private inline fun DrawScope.withMask(
        mask: MaskSpec?,
        paths: PathTranslator,
        textMeasurer: TextMeasurer?,
        ambientScale: Float,
        crossinline drawMasked: DrawScope.() -> Unit,
    ) {
        if (mask == null) {
            drawMasked()
            return
        }
        val maskContent = mask.content
        // Luminance-mask fidelity (issue #229): the resvg oracle evaluates
        // mask luminance over an sRGB-INTERPOLATED buffer, while VeKTor's
        // on-screen gradients oversample a linear-light ramp. Mask content
        // therefore draws its gradients with plain unpremultiplied sRGB
        // interpolation so `luma(buffer)` reproduces the oracle's coverage.
        val srgbMaskGradients = mask.maskType == MaskType.LUMINANCE
        renderWithMask(
            scope = this,
            region = mask.region,
            maskType = mask.maskType,
            drawMaskContent = {
                for (maskChild in maskContent) {
                    drawNode(this, maskChild, textMeasurer, paths, ambientScale, srgbGradients = srgbMaskGradients)
                }
            },
            drawMaskedContent = { drawMasked() },
        )
    }

    /**
     * Draw a filled rectangle covering [rect] with [paint] — the viewport
     * background for issue #227. Only [ResolvedPaint.Solid] is handled;
     * gradient/pattern viewport fills are silently omitted (a known
     * limitation consistent with the scope of issue #227).
     *
     * Called inside [drawContainer]'s group layer, after `applyCtm` and
     * `withClip`, so [rect] is already in container-local (viewBox) space.
     */
    private fun DrawScope.drawViewportBackground(
        paint: ResolvedPaint,
        rect: Rect,
    ) {
        when (paint) {
            is ResolvedPaint.Solid -> {
                drawRect(
                    color = ComposeColor(paint.color.r, paint.color.g, paint.color.b, paint.color.a),
                    topLeft = Offset(rect.x, rect.y),
                    size = ComposeSize(rect.width, rect.height),
                )
            }

            ResolvedPaint.None,
            is ResolvedPaint.Linear,
            is ResolvedPaint.Radial,
            is ResolvedPaint.Pattern,
            -> {
                Unit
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
        // Vertical writing modes (issue #205) take a dedicated per-glyph
        // stacking path; the horizontal pen walk below is untouched.
        if (node.writingMode != WritingMode.HORIZONTAL_TB) {
            drawVerticalTextNode(scope, node, measurer, paths)
            return
        }
        val layout = layoutText(node, measurer)
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                for (chunk in layout.chunks) {
                    for (placed in chunk.runs) {
                        if (!placed.run.style.visible) continue
                        val fill = placed.run.style.fill ?: continue
                        val runColor = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity)
                        val placement = placed.run.textPath
                        if (placement != null) {
                            drawPathRun(placed.run, placement, runColor, measurer)
                        } else {
                            val runStartX = placed.penX + chunk.anchorShift
                            val runEndX =
                                runStartX +
                                    placed.layout.size.width
                                        .toFloat() * placed.scaleX
                            // Per-character rotate (issue #201) spins the glyph about
                            // its pen point (the baseline start), leaving the pen
                            // advance untouched per SVG 1.1 §10.5; a spacingAndGlyphs
                            // textLength scale (issue #200) squeezes/stretches the
                            // glyph horizontally about the same pivot. Plain runs
                            // take the fast path (no transform save/restore cost).
                            val rotation = placed.run.rotate
                            val rotates = rotation != null && rotation != 0f
                            if (rotates || placed.scaleX != 1f) {
                                withTransform(
                                    transformBlock = {
                                        val pivot = Offset(runStartX, placed.penY)
                                        if (rotates && rotation != null) rotate(degrees = rotation, pivot = pivot)
                                        if (placed.scaleX != 1f) scale(scaleX = placed.scaleX, scaleY = 1f, pivot = pivot)
                                    },
                                ) {
                                    drawText(
                                        textLayoutResult = placed.layout,
                                        color = runColor,
                                        topLeft =
                                            Offset(
                                                runStartX,
                                                placed.penY - placed.layout.firstBaseline,
                                            ),
                                    )
                                }
                            } else {
                                drawText(
                                    textLayoutResult = placed.layout,
                                    color = runColor,
                                    topLeft =
                                        Offset(
                                            runStartX,
                                            placed.penY - placed.layout.firstBaseline,
                                        ),
                                )
                            }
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
    }

    /**
     * Draw a vertical-writing-mode [TextLike] (issue #205): glyphs come
     * pre-stacked from [layoutVerticalText]. Upright (CJK-class) glyphs
     * draw centred on the column with their em box starting at the pen;
     * rotated (Latin-class) glyphs turn 90° clockwise about the pen point
     * so their baseline runs down the column. A per-character `rotate`
     * (issue #201) composes on top.
     */
    private fun drawVerticalTextNode(
        scope: DrawScope,
        node: TextLike,
        measurer: TextMeasurer,
        paths: PathTranslator,
    ) {
        val chunks = layoutVerticalText(node, measurer)
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                for (chunk in chunks) {
                    for (g in chunk.glyphs) {
                        if (!g.run.style.visible) continue
                        val fill = g.run.style.fill ?: continue
                        val color = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity)
                        val y = g.y + chunk.anchorShift
                        val extraRotate = g.run.rotate ?: 0f
                        val w =
                            g.layout.size.width
                                .toFloat()
                        if (g.upright) {
                            // Column-centred, em box top at the pen.
                            if (extraRotate != 0f) {
                                withTransform(
                                    transformBlock = { rotate(degrees = extraRotate, pivot = Offset(g.x, y + g.run.style.fontSize / 2f)) },
                                ) {
                                    drawText(textLayoutResult = g.layout, color = color, topLeft = Offset(g.x - w / 2f, y))
                                }
                            } else {
                                drawText(textLayoutResult = g.layout, color = color, topLeft = Offset(g.x - w / 2f, y))
                            }
                        } else {
                            // Rotate 90° clockwise about the pen point: the glyph's
                            // horizontal baseline run becomes a downward column run.
                            // Drawing at topLeft.y = pen − height/2 puts the glyph's
                            // CENTRAL baseline on the column line (vertical text
                            // anchors the central baseline, SVG §10.7.3) — ink
                            // straddles the column instead of hanging off one side.
                            val h =
                                g.layout.size.height
                                    .toFloat()
                            withTransform(
                                transformBlock = { rotate(degrees = 90f + extraRotate, pivot = Offset(g.x, y)) },
                            ) {
                                drawText(
                                    textLayoutResult = g.layout,
                                    color = color,
                                    topLeft = Offset(g.x, y - h / 2f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Draw a single `<textPath>` run: each glyph is translated to its
     * arc-length position, rotated so its baseline is tangent to the curve,
     * and vertically offset so its baseline sits on the path arc. Glyphs
     * already outside `[0, total]` are absent from the input list and are
     * not drawn. The per-glyph [PathPlacedGlyph.layout] carries the
     * pre-measured advance and baseline used here; no additional measurement
     * is performed.
     */
    private fun DrawScope.drawPathRun(
        run: ResolvedTextRun,
        placement: TextPathPlacement,
        runColor: ComposeColor,
        measurer: TextMeasurer,
    ) {
        val glyphs = placeGlyphsOnPath(run, placement, measurer)
        for (pg in glyphs) {
            val glyphAdv =
                pg.layout.size.width
                    .toFloat()
            withTransform(
                transformBlock = {
                    translate(pg.point.x, pg.point.y)
                    rotate(degrees = pg.angleRad * (180f / PI.toFloat()), pivot = Offset.Zero)
                    // Centre glyph horizontally on the mid-advance point and
                    // put the baseline on the path arc.
                    translate(-glyphAdv / 2f, -pg.layout.firstBaseline)
                },
            ) {
                drawText(
                    textLayoutResult = pg.layout,
                    color = runColor,
                    topLeft = Offset.Zero,
                )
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
        ambientScale: Float,
        srgbGradients: Boolean = false,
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
        // Total device-pixels-per-user-unit factor at this shape, for
        // pattern-tile bitmap resolution (see paintPath / patternBrush).
        val renderScale = ambientScale * node.ctm.scaleFactor()
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                withCompositingLayer(node.opacity, node.bounds, node.blendMode, isolated = false) {
                    drawShape(composePath, node.fill, stroke, node.paintOrder, renderScale, srgbGradients)
                }
            }
        }
    }

    /**
     * Paints fill/stroke in the resolved paint-order sequence.
     *
     * Each slot in [paintOrder] is visited in order; the MARKERS slot stays a
     * structural no-op here BY DESIGN (#185). Marker symbols are not painted at
     * this draw site: the projection stage synthesises one ordinary `<g>`
     * Renderable per marker vertex (see
     * `com.parsleyj.vektor.core.projection.internal.MarkerProjection`), so they
     * paint through the normal container/shape draw path — this slot never gains
     * draw logic. The canonical FILL→STROKE→MARKERS order produces byte-identical
     * output to the previous hardcoded fill-then-stroke implementation.
     */
    private fun DrawScope.drawShape(
        composePath: Path,
        fill: ResolvedPaint,
        stroke: ResolvedStroke?,
        paintOrder: ImmutableList<PaintOrderSlot>,
        renderScale: Float,
        srgbGradients: Boolean = false,
    ) {
        for (slot in paintOrder) {
            when (slot) {
                PaintOrderSlot.FILL -> {
                    paintPath(composePath, fill, Fill, renderScale, srgbGradients)
                }

                PaintOrderSlot.STROKE -> {
                    if (stroke != null) {
                        paintPath(composePath, stroke.paint, stroke.toComposeStroke(), renderScale, srgbGradients)
                    }
                }

                // Markers paint as ordinary <g> Renderables synthesised by the
                // projection stage (MarkerProjection, #185), NOT at this draw
                // site — so this slot is permanently inert, not merely deferred.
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
        renderScale: Float,
        srgbGradients: Boolean = false,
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
                    brush = gradientBrush(paint, srgbInterpolation = srgbGradients),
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
                    brush = patternBrush(paint, renderScale),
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
     * Composite everything [block] draws as ONE group, applying [opacity],
     * [blendMode], and [isolated] compositing semantics.
     *
     * A saveLayer is opened when any of the following applies:
     * - [opacity] is strictly less than `1f` (group-compositing alpha)
     * - [blendMode] is not [BlendMode.Normal] (non-standard compositing operator)
     * - [isolated] is `true` (explicit `isolation:isolate` forces an isolated group)
     *
     * `opacity <= 0` draws nothing (subtree invisible). The no-layer fast path
     * (opacity ≥ 1 && Normal && !isolated) is byte-identical to the pre-PAI-7
     * behaviour for every existing fixture.
     */
    private inline fun DrawScope.withCompositingLayer(
        opacity: Float,
        bounds: Rect,
        blendMode: BlendMode,
        isolated: Boolean,
        block: DrawScope.() -> Unit,
    ) {
        val needsLayer = opacity < 1f || blendMode != BlendMode.Normal || isolated
        when {
            opacity <= 0f -> {
                Unit
            }

            !needsLayer -> {
                block()
            }

            else -> {
                val composeBlend = blendMode.toComposeBlendMode()
                val canvas = drawContext.canvas
                canvas.saveLayer(
                    bounds.toComposeRect(),
                    ComposePaint().apply {
                        alpha = opacity
                        this.blendMode = composeBlend
                    },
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
     * at [opacity] with [blendMode] and [isolated] semantics, and, when
     * [effect] is non-null, applies the filter.
     *
     * - `effect == null` → delegates to [withCompositingLayer] (the fast path;
     *   no extra saveLayer when opacity is also ≥ 1, blend is Normal, and not
     *   isolated).
     * - `effect != null` → routes [block]'s draws through [renderWithEffect],
     *   which fully wraps them: it opens an effect layer using [bounds] (already
     *   outset by the effect's spread at projection time — see
     *   [FilterProjection.outsetBounds]), runs the children, and composites the
     *   layer back with the filter applied. Skiko attaches the native image-filter;
     *   Android records into a `RenderNode` (or an offscreen-bitmap fallback).
     *   This guarantees the blur halo has room to spread beyond the sharp edge.
     *
     * Known limitation: blend on a filtered group is not composited — the effect path passes
     * through opacity only.
     */
    private inline fun DrawScope.withGroupLayer(
        opacity: Float,
        bounds: Rect,
        effect: FilterGraphSpec?,
        blendMode: BlendMode,
        isolated: Boolean,
        noinline drawNodes: DrawScope.(List<Renderable>) -> Unit,
        noinline block: DrawScope.() -> Unit,
    ) {
        if (effect == null) {
            withCompositingLayer(opacity, bounds, blendMode, isolated, block)
        } else {
            // Known limitation: blend on a filtered group not composited
            renderWithEffect(this, bounds, effect, opacity, drawNodes, block)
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
     * The uniform area-scale factor `sqrt(|det|)` of this transform — the
     * device-pixels-per-user-unit factor it contributes regardless of any
     * rotation component.
     *
     * Unlike the column-magnitude `scaleX`/`scaleY` used elsewhere (e.g.
     * [patternBrush]'s own tile-cell scale), the determinant-based factor is
     * exactly multiplicative under composition — `sqrt(|det(A∘B)|) ==
     * sqrt(|det A|) * sqrt(|det B|)` — so accumulating it node-by-node while
     * walking the tree (see [drawContainer] / [drawPath]) yields the exact
     * total ancestor scale at any depth, even through rotated groups, without
     * needing an explicit composed-matrix stack.
     */
    private fun Affine.scaleFactor(): Float = sqrt(abs(a * d - b * c))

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
 * Map the VeKTor [BlendMode] to the Compose [ComposeBlendMode] constant used
 * in [ComposePaint.blendMode] for saveLayer compositing.
 *
 * Coverage: all 16 CSS `mix-blend-mode` keywords. Exhaustive `when` — no `else`
 * — so adding a new [BlendMode] member breaks here at compile time.
 *
 * Notable mappings:
 * - [BlendMode.Normal] → [ComposeBlendMode.SrcOver] (plain alpha compositing)
 * - [BlendMode.Multiply] → [ComposeBlendMode.Multiply] (Skia kMultiply;
 *   W3C CSS compositing spec §8.1. Empirically validated against resvg: Compose
 *   Multiply scores 99.95 SSIM vs resvg's multiply.svg; the prior Modulate
 *   mapping scored only 55.83 — Modulate is a fundamentally different Skia
 *   operator that multiplies all four channels including alpha.)
 * - [BlendMode.HardLight] → [ComposeBlendMode.Hardlight] (lowercase 'l')
 * - [BlendMode.SoftLight] → [ComposeBlendMode.Softlight] (lowercase 'l')
 * - [BlendMode.Color] → [ComposeBlendMode.Color] (alias resolves via `ComposeBlendMode`)
 */
private fun BlendMode.toComposeBlendMode(): ComposeBlendMode =
    when (this) {
        BlendMode.Normal -> ComposeBlendMode.SrcOver
        BlendMode.Multiply -> ComposeBlendMode.Multiply
        BlendMode.Screen -> ComposeBlendMode.Screen
        BlendMode.Overlay -> ComposeBlendMode.Overlay
        BlendMode.Darken -> ComposeBlendMode.Darken
        BlendMode.Lighten -> ComposeBlendMode.Lighten
        BlendMode.ColorDodge -> ComposeBlendMode.ColorDodge
        BlendMode.ColorBurn -> ComposeBlendMode.ColorBurn
        BlendMode.HardLight -> ComposeBlendMode.Hardlight
        BlendMode.SoftLight -> ComposeBlendMode.Softlight
        BlendMode.Difference -> ComposeBlendMode.Difference
        BlendMode.Exclusion -> ComposeBlendMode.Exclusion
        BlendMode.Hue -> ComposeBlendMode.Hue
        BlendMode.Saturation -> ComposeBlendMode.Saturation
        BlendMode.Color -> ComposeBlendMode.Color
        BlendMode.Luminosity -> ComposeBlendMode.Luminosity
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
 * stroke paint and no independent decoration colour are applied (known limitation;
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
