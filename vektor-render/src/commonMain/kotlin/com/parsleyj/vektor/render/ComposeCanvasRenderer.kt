package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ClipOp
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.ClipDefinition
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.FillRule
import com.parsleyj.vektor.core.FontStyle
import com.parsleyj.vektor.core.ImageLike
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.ResolvedPaint
import com.parsleyj.vektor.core.ResolvedStroke
import com.parsleyj.vektor.core.ResolvedTextRun
import com.parsleyj.vektor.core.ResolvedTextStyle
import com.parsleyj.vektor.core.SlotMarker
import com.parsleyj.vektor.core.StrokeLineCap
import com.parsleyj.vektor.core.StrokeLineJoin
import com.parsleyj.vektor.core.TextAnchor
import com.parsleyj.vektor.core.TextLike
import com.parsleyj.vektor.core.viewBoxFit
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import com.parsleyj.vektor.core.Size as CoreSize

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
     * key minted by a foreign decoder (not [BitmapKey]) is treated
     * the same way.
     */
    private fun drawImage(
        scope: DrawScope,
        node: ImageLike,
        paths: PathTranslator,
    ) {
        val bitmap =
            when (val source = node.source) {
                is ImageRef.Unresolved -> {
                    return
                }

                is ImageRef.Resolved -> {
                    when (val key = source.key) {
                        is BitmapKey -> key.bitmap
                        else -> return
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
                clipRect(dst.x, dst.y, dst.x + dst.width, dst.y + dst.height) {
                    applyCtm(fit) {
                        drawImage(bitmap, alpha = node.opacity)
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
                withGroupAlpha(container.opacity, container.bounds) {
                    for (child in container.children) drawNode(this, child, textMeasurer, paths)
                }
            }
        }
    }

    /**
     * Lay out and draw a [TextLike] through [textMeasurer] (no
     * measurer → nothing drawn; the caller surfaced the issue).
     *
     * Layout model: a PEN starts at the element anchor; each run may
     * reset it absolutely (`x`/`y`, starting a new anchor CHUNK) and
     * shift it relatively (`dx`/`dy`), then advances by its measured
     * width. Each chunk is shifted as a whole per its first run's
     * `text-anchor` (START 0, MIDDLE −w/2, END −w). SVG's `y` is the
     * BASELINE, so each run draws at `pen.y − firstBaseline`.
     *
     * Measurement passes an explicit `Density(1f)` — SVG user units
     * are the drawing units; any device scale arrives through the
     * canvas transform, never through font scaling.
     *
     * Element opacity multiplies into each run's fill alpha rather
     * than paying an offscreen layer (runs of one text element do not
     * meaningfully overlap).
     */
    private fun drawTextNode(
        scope: DrawScope,
        node: TextLike,
        textMeasurer: TextMeasurer?,
        paths: PathTranslator,
    ) {
        if (textMeasurer == null) return

        class Placed(
            val run: ResolvedTextRun,
            val layout: TextLayoutResult,
            val x: Float,
            val y: Float,
        )

        var penX = node.anchor.x
        var penY = node.anchor.y
        val chunks = mutableListOf<MutableList<Placed>>()
        for (run in node.runs) {
            val layout =
                textMeasurer.measure(
                    text = AnnotatedString(run.content),
                    style = run.style.toComposeTextStyle(),
                    softWrap = false,
                    density = MEASURE_DENSITY,
                    layoutDirection = LayoutDirection.Ltr,
                )
            val startsChunk = chunks.isEmpty() || run.x != null
            run.x?.let { penX = it }
            run.y?.let { penY = it }
            penX += run.dx
            penY += run.dy
            if (startsChunk) chunks += mutableListOf<Placed>()
            chunks.last() += Placed(run, layout, penX, penY)
            penX += layout.size.width.toFloat()
        }
        scope.applyCtm(node.ctm) {
            withClip(node.clip, paths) {
                for (chunk in chunks) {
                    val first = chunk.first()
                    val width =
                        (
                            chunk.last().x +
                                chunk
                                    .last()
                                    .layout.size.width
                        ) - first.x
                    val shift =
                        when (first.run.style.textAnchor) {
                            TextAnchor.START -> 0f
                            TextAnchor.MIDDLE -> -width / 2f
                            TextAnchor.END -> -width
                        }
                    for (placed in chunk) {
                        val fill = placed.run.style.fill ?: continue
                        drawText(
                            textLayoutResult = placed.layout,
                            color = ComposeColor(fill.r, fill.g, fill.b, fill.a * node.opacity),
                            topLeft =
                                Offset(
                                    placed.x + shift,
                                    placed.y - placed.layout.firstBaseline,
                                ),
                        )
                    }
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
    private fun drawPath(
        scope: DrawScope,
        node: PathLike,
        paths: PathTranslator,
    ) {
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
                    drawShape(composePath, node.fill, stroke)
                }
            }
        }
    }

    /** Fill-then-stroke draw of one translated path (SVG paint order). */
    private fun DrawScope.drawShape(
        composePath: Path,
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
                drawPath(
                    path = composePath,
                    brush = gradientBrush(paint),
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

    /**
     * Lower a run style to a Compose [TextStyle]. Font sizes are in
     * SP only nominally — measurement always passes `Density(1f)`, so
     * one sp IS one user unit. Family names map onto the CSS generic
     * families; any other name falls back to the platform default
     * (by-name lookup needs platform font APIs — out of v1 scope).
     */
    private fun ResolvedTextStyle.toComposeTextStyle(): TextStyle =
        TextStyle(
            fontSize = fontSize.sp,
            fontWeight = FontWeight(fontWeight),
            fontStyle =
                when (fontStyle) {
                    FontStyle.NORMAL -> ComposeFontStyle.Normal
                    FontStyle.ITALIC -> ComposeFontStyle.Italic
                },
            fontFamily =
                when (fontFamily?.lowercase()) {
                    null -> FontFamily.Default
                    "serif" -> FontFamily.Serif
                    "sans-serif" -> FontFamily.SansSerif
                    "monospace" -> FontFamily.Monospace
                    "cursive" -> FontFamily.Cursive
                    else -> FontFamily.Default
                },
        )

    /** Map the winding rule onto Compose's [PathFillType]. */
    private fun FillRule.toPathFillType(): PathFillType =
        when (this) {
            FillRule.NonZero -> PathFillType.NonZero
            FillRule.EvenOdd -> PathFillType.EvenOdd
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

    private companion object {
        /** SVG user units ARE the layout units — see [drawTextNode]. */
        val MEASURE_DENSITY: Density = Density(1f)
    }
}
