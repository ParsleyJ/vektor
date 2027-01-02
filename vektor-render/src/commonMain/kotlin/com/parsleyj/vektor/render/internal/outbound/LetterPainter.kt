package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.ResolvedTextStyle
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.TextLinePaint
import com.parsleyj.vektor.document.style.PaintOrderSlot
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Paint as ComposePaint

/** What a text consists of, in the order it is painted. */
internal enum class TextPart {
    UNDERLINE,
    OVERLINE,
    LETTERS,
    LINE_THROUGH,
}

/** One colour for one [part] of a text, over its inside or along its outline. */
internal class Ink(
    internal val part: TextPart,
    internal val color: ComposeColor,
    internal val style: DrawStyle,
)

/**
 * Paints the [lines] of one [node]: colours directly, gradients and patterns by drawing the letters
 * into a layer whose ink [replaceInk] then replaces, in the area it is given. So one brush spans all
 * letters, whatever the transform that each of them is drawn with.
 */
internal class LetterPainter(
    private val node: TextLike,
    private val lines: List<PlacedLine>,
    private val replaceInk: DrawScope.(ResolvedPaint, area: Rect) -> Unit,
) {
    /**
     * Whether the opacity of the text needs a layer. Letters of one colour hardly overlap, so
     * their colour can take it, also with lines of the same colour.
     */
    private val isGroup: Boolean =
        node.opacity < 1f && node.runs.any { it.style.stroke != null || !hasOneColour(style = it.style) }

    private val inkOpacity: Float =
        if (isGroup) {
            1f
        } else {
            node.opacity
        }

    /** The box of the measured letters, which bounding-box units measure; the core only estimates it. */
    private val box: Rect by lazy(mode = LazyThreadSafetyMode.NONE) {
        lines.map { it.box }.reduce {
            all,
            one,
            ->
            all.union(other = one)
        }
    }

    /** Paint the lines in their order; in neighbours of one style, the outlines of a part come after all its fills. */
    internal fun paint(scope: DrawScope) {
        val visible = lines.filter { it.style.visible }
        if (isGroup) {
            scope.inLayer(bounds = node.localBounds, opacity = node.opacity) { paintAll(letters = visible) }
        } else {
            scope.paintAll(letters = visible)
        }
    }

    private fun DrawScope.paintAll(letters: List<PlacedLine>) {
        var start = 0
        while (start < letters.size) {
            val style = letters[start].style
            var end = start + 1
            while (end < letters.size && letters[end].style == style) {
                end++
            }
            for (part in TextPart.entries) {
                paintOf(part = part, style = style)?.let {
                    paintPart(
                        letters = letters.subList(fromIndex = start, toIndex = end),
                        part = part,
                        paint = it,
                        order = style.paintOrder,
                    )
                }
            }
            start = end
        }
    }

    private fun DrawScope.paintPart(
        letters: List<PlacedLine>,
        part: TextPart,
        paint: TextLinePaint,
        order: List<PaintOrderSlot>,
    ) {
        for (slot in order) {
            when (slot) {
                PaintOrderSlot.FILL -> paintWith(letters = letters, part = part, paint = paint.fill, style = Fill)

                PaintOrderSlot.STROKE ->
                    paint.stroke?.let {
                        paintWith(letters = letters, part = part, paint = it.paint, style = it.toComposeStroke())
                    }

                PaintOrderSlot.MARKERS -> Unit
            }
        }
    }

    private fun DrawScope.paintWith(
        letters: List<PlacedLine>,
        part: TextPart,
        paint: ResolvedPaint,
        style: DrawStyle,
    ) {
        when (paint) {
            ResolvedPaint.None -> {
                Unit
            }

            is ResolvedPaint.Solid -> {
                val color = paint.color
                val ink =
                    Ink(
                        part = part,
                        color =
                            ComposeColor(
                                red = color.r,
                                green = color.g,
                                blue = color.b,
                                alpha =
                                    color.a * inkOpacity,
                            ),
                        style = style,
                    )
                letters.forEach { it.draw(scope = this, ink = ink) }
            }

            is ResolvedPaint.Gradient,
            is ResolvedPaint.Pattern,
            -> {
                // Not the whole text: each change of style takes a layer.
                val area =
                    letters
                        .map { it.inkBox(fillOrOutline = style) }
                        .reduce {
                            all,
                            one,
                            ->
                            all.union(other = one)
                        }.intersect(other = node.localBounds)
                        ?: return
                inLayer(bounds = area, opacity = 1f) {
                    val ink = Ink(part = part, color = ComposeColor.Black, style = style)
                    letters.forEach { it.draw(scope = this, ink = ink) }
                    replaceInk(onLetters(paint = paint), area)
                }
            }
        }
    }

    /** [paint] with its bounding-box units on the real [box] of the letters. */
    private fun onLetters(paint: ResolvedPaint): ResolvedPaint =
        when (paint) {
            is ResolvedPaint.Linear -> movedToLetters(paint = paint)?.let { paint.copy(transform = it) } ?: paint

            is ResolvedPaint.Radial -> movedToLetters(paint = paint)?.let { paint.copy(transform = it) } ?: paint

            ResolvedPaint.None,
            is ResolvedPaint.Solid,
            is ResolvedPaint.Pattern,
            -> paint
        }

    private fun movedToLetters(paint: ResolvedPaint.Gradient): Affine? =
        paint.boundingBox?.let { boxToBox(from = it, to = box) }?.let { it * paint.transform }
}

/** The map from the box [from] to the box [to]; `null` when there is none. */
private fun boxToBox(
    from: Rect,
    to: Rect,
): Affine? {
    val scaleX = to.width / from.width
    val scaleY = to.height / from.height
    return if (scaleX > 0f && scaleX.isFinite() && scaleY > 0f && scaleY.isFinite()) {
        Affine.translate(tx = to.x, ty = to.y) * Affine.scale(sx = scaleX, sy = scaleY) *
            Affine.translate(tx = -from.x, ty = -from.y)
    } else {
        null
    }
}

/** What paints a [part] of a text with this [style]; `null` when it has no such line. */
private fun paintOf(
    part: TextPart,
    style: ResolvedTextStyle,
): TextLinePaint? =
    when (part) {
        TextPart.UNDERLINE -> style.textDecoration.underline
        TextPart.OVERLINE -> style.textDecoration.overline
        TextPart.LETTERS -> TextLinePaint(fill = style.fill, stroke = style.stroke)
        TextPart.LINE_THROUGH -> style.textDecoration.lineThrough
    }

private fun hasOneColour(style: ResolvedTextStyle): Boolean =
    hasOneColour(paint = style.fill) &&
        style.textDecoration.paints.all { it == TextLinePaint(fill = style.fill, stroke = style.stroke) }

private fun hasOneColour(paint: ResolvedPaint): Boolean =
    when (paint) {
        ResolvedPaint.None,
        is ResolvedPaint.Solid,
        -> true

        is ResolvedPaint.Gradient,
        is ResolvedPaint.Pattern,
        -> false
    }

private inline fun DrawScope.inLayer(
    bounds: Rect,
    opacity: Float,
    block: DrawScope.() -> Unit,
) {
    clipRect(left = bounds.x, top = bounds.y, right = bounds.right, bottom = bounds.bottom) {
        val canvas = drawContext.canvas
        canvas.saveLayer(bounds = bounds.toComposeRect(), paint = ComposePaint().apply { alpha = opacity })
        try {
            block()
        } finally {
            canvas.restore()
        }
    }
}
