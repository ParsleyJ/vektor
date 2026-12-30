package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.clipRect
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.ResolvedTextStyle
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextLinePaint
import com.parsleyj.vektor.core.style.PaintOrderSlot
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
        node.opacity < 1f && node.runs.any { it.style.stroke != null || !hasOneColour(it.style) }

    private val inkOpacity: Float =
        if (isGroup) {
            1f
        } else {
            node.opacity
        }

    /** The box of the measured letters, which bounding-box units measure; the core only estimates it. */
    private val box: Rect by lazy(LazyThreadSafetyMode.NONE) { lines.map { it.box }.reduce { all, one -> all.union(one) } }

    /** Paint the lines in their order; in neighbours of one style, the outlines of a part come after all its fills. */
    internal fun paint(scope: DrawScope) {
        val visible = lines.filter { it.style.visible }
        if (isGroup) {
            scope.inLayer(node.localBounds, node.opacity) { paintAll(visible) }
        } else {
            scope.paintAll(visible)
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
                paintOf(part, style)?.let { paintPart(letters.subList(start, end), part, it, style.paintOrder) }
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
                PaintOrderSlot.FILL -> paintWith(letters, part, paint.fill, Fill)
                PaintOrderSlot.STROKE -> paint.stroke?.let { paintWith(letters, part, it.paint, it.toComposeStroke()) }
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
                val ink = Ink(part, ComposeColor(color.r, color.g, color.b, color.a * inkOpacity), style)
                letters.forEach { it.draw(this, ink) }
            }

            is ResolvedPaint.Gradient,
            is ResolvedPaint.Pattern,
            -> {
                // Not the whole text: each change of style takes a layer.
                val area = letters.map { it.inkBox(style) }.reduce { all, one -> all.union(one) }.intersect(node.localBounds) ?: return
                inLayer(area, opacity = 1f) {
                    val ink = Ink(part, ComposeColor.Black, style)
                    letters.forEach { it.draw(this, ink) }
                    replaceInk(onLetters(paint), area)
                }
            }
        }
    }

    /** [paint] with its bounding-box units on the real [box] of the letters. */
    private fun onLetters(paint: ResolvedPaint): ResolvedPaint =
        when (paint) {
            is ResolvedPaint.Linear -> movedToLetters(paint)?.let { paint.copy(transform = it) } ?: paint

            is ResolvedPaint.Radial -> movedToLetters(paint)?.let { paint.copy(transform = it) } ?: paint

            ResolvedPaint.None,
            is ResolvedPaint.Solid,
            is ResolvedPaint.Pattern,
            -> paint
        }

    private fun movedToLetters(paint: ResolvedPaint.Gradient): Affine? =
        paint.boundingBox?.let { boxToBox(it, box) }?.let { it * paint.transform }
}

/** The map from the box [from] to the box [to]; `null` when there is none. */
private fun boxToBox(
    from: Rect,
    to: Rect,
): Affine? {
    val scaleX = to.width / from.width
    val scaleY = to.height / from.height
    return if (scaleX > 0f && scaleX.isFinite() && scaleY > 0f && scaleY.isFinite()) {
        Affine.translate(to.x, to.y) * Affine.scale(scaleX, scaleY) * Affine.translate(-from.x, -from.y)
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
        TextPart.LETTERS -> TextLinePaint(style.fill, style.stroke)
        TextPart.LINE_THROUGH -> style.textDecoration.lineThrough
    }

private fun hasOneColour(style: ResolvedTextStyle): Boolean =
    hasOneColour(style.fill) && style.textDecoration.paints.all { it == TextLinePaint(style.fill, style.stroke) }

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
    clipRect(bounds.x, bounds.y, bounds.right, bounds.bottom) {
        val canvas = drawContext.canvas
        canvas.saveLayer(bounds.toComposeRect(), ComposePaint().apply { alpha = opacity })
        try {
            block()
        } finally {
            canvas.restore()
        }
    }
}
