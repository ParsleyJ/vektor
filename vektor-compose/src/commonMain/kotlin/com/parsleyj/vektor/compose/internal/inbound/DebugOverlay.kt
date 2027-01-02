package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.sp
import com.parsleyj.vektor.compose.OverlayItem
import com.parsleyj.vektor.compose.OverlayKind
import com.parsleyj.vektor.compose.computeOverlay
import com.parsleyj.vektor.compose.flashAlpha
import com.parsleyj.vektor.document.geometry.Rect

/** Font size of overlay labels, in scaled pixels. */
private const val LABEL_FONT_SIZE_SP: Int = 10

/** Stroke width of slot-region outlines, in pixels. */
private const val SLOT_REGION_STROKE_WIDTH: Float = 1.5f

/** Nanoseconds in one millisecond, to convert the flash fade from milliseconds to frame time. */
internal const val NANOS_PER_MILLI: Long = 1_000_000L

private val NodeBoundsColor: Color = Color(color = 0xCCE91E63.toInt())
private val SlotRegionStrokeColor: Color = Color(color = 0xFF00BCD4.toInt())
private val SlotRegionFillColor: Color = Color(color = 0x1A00BCD4.toInt())
private val LabelBackingColor: Color = Color(color = 0x66000000.toInt())
internal val FlashHighlightColor: Color = Color(color = 0xFFFFEB3B.toInt())

/**
 * Renders [items] (as produced by [computeOverlay]) into [scope].
 * Supplies a [textMeasurer] to enable id-label drawing; pass `null` to skip labels.
 */
internal fun drawDebugOverlay(
    scope: DrawScope,
    items: List<OverlayItem>,
    textMeasurer: TextMeasurer?,
) {
    for (item in items) {
        val topLeft = Offset(x = item.rect.x, y = item.rect.y)
        val size = Size(width = item.rect.width, height = item.rect.height)
        when (item.kind) {
            OverlayKind.NodeBounds -> {
                scope.drawRect(
                    color = NodeBoundsColor,
                    topLeft = topLeft,
                    size = size,
                    style = Stroke(width = 1f),
                )
                drawOverlayLabel(scope = scope, item = item, textMeasurer = textMeasurer, color = NodeBoundsColor)
            }

            OverlayKind.SlotRegion -> {
                scope.drawRect(
                    color = SlotRegionFillColor,
                    topLeft = topLeft,
                    size = size,
                )
                scope.drawRect(
                    color = SlotRegionStrokeColor,
                    topLeft = topLeft,
                    size = size,
                    style = Stroke(width = SLOT_REGION_STROKE_WIDTH),
                )
                drawOverlayLabel(scope = scope, item = item, textMeasurer = textMeasurer, color = SlotRegionStrokeColor)
            }
        }
    }
}

private fun drawOverlayLabel(
    scope: DrawScope,
    item: OverlayItem,
    textMeasurer: TextMeasurer?,
    color: Color,
) {
    val label = item.label ?: return
    if (textMeasurer == null) {
        return
    }
    val style = TextStyle(color = color, fontSize = LABEL_FONT_SIZE_SP.sp)
    val measured = textMeasurer.measure(text = label, style = style)
    val labelTopLeft = Offset(x = item.rect.x, y = item.rect.y)
    scope.drawRect(
        color = LabelBackingColor,
        topLeft = labelTopLeft,
        size = Size(width = measured.size.width.toFloat(), height = measured.size.height.toFloat()),
    )
    scope.drawText(
        textLayoutResult = measured,
        topLeft = labelTopLeft,
    )
}

/** A canvas-space flash highlight with its current fade multiplier. */
internal data class FlashRect(
    val rect: Rect,
    val alpha: Float,
)

/**
 * Draws each flashed node's rect into [scope] as a FILLED highlight at its decaying
 * alpha.
 *
 * @param scope the draw scope of the overlay Canvas.
 * @param flashRects the rects to highlight, each paired with its current fade alpha
 *   (as produced by [flashAlpha]); rects are in canvas (device) space.
 * @param color the flash fill colour; the per-rect alpha is multiplied into it.
 */
internal fun drawFlash(
    scope: DrawScope,
    flashRects: List<FlashRect>,
    color: Color,
) {
    for (flash in flashRects) {
        val rect = flash.rect
        scope.drawRect(
            color = color.copy(alpha = color.alpha * flash.alpha),
            topLeft = Offset(x = rect.x, y = rect.y),
            size = Size(width = rect.width, height = rect.height),
        )
    }
}
