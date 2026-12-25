package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.path.internal.domain.pathTightBounds
import com.parsleyj.vektor.core.projection.ResolvedTextRun
import com.parsleyj.vektor.core.projection.TextLengthGroup
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.projection.TextPathPlacement
import com.parsleyj.vektor.core.style.WritingMode
import kotlin.math.abs

/** Half the height of the box around a line, in font sizes: one for the glyphs, one to spare. */
private const val LINE_REACH_EM: Float = 2f

private val NOTHING: Rect = Rect(0f, 0f, 0f, 0f)

/**
 * A deliberately GENEROUS glyph-less estimate of a [TextLike]'s extent. Core
 * cannot measure (R5); used only where some box is structurally required:
 * container bounds unions and the group-alpha saveLayer rect, where an
 * overestimate is safe and an underestimate clips glyphs.
 *
 * Every glyph counts as one font size wide. A line reaches that far to both
 * sides of its start, whatever its `text-anchor` and direction are.
 */
internal fun estimatedTextBounds(
    anchor: Point,
    runs: List<ResolvedTextRun>,
    lengthGroups: List<TextLengthGroup> = emptyList(),
    writingMode: WritingMode = WritingMode.HORIZONTAL_TB,
): Rect {
    val extent =
        TextExtent(
            anchor = anchor,
            vertical = writingMode != WritingMode.HORIZONTAL_TB,
            stretch = lengthGroups.maxOfOrNull { group -> group.targetLength } ?: 0f,
        )
    for (run in runs) {
        extent.add(run)
    }
    return extent.box()
}

/**
 * Follows the pen from run to run and collects one box for each stretch of text
 * on one line. "Along" is the direction of writing, "across" the other axis.
 */
private class TextExtent(
    anchor: Point,
    private val vertical: Boolean,
    private val stretch: Float,
) {
    private var start = along(anchor.x, anchor.y)
    private var line = across(anchor.x, anchor.y)
    private var length = stretch
    private var reach = 0f
    private var finished = NOTHING

    /** The last path text ran on and its box: each character can be a run of its own. */
    private var path: TextPathPlacement? = null
    private var pathBox: Rect? = null

    fun add(run: ResolvedTextRun) {
        val fontSize = run.style.fontSize
        val placement = run.textPath
        if (placement != null) {
            addOnPath(placement, LINE_REACH_EM * fontSize)
            return
        }
        val newLine = (across(run.x, run.y) ?: line) + across(run.dx, run.dy)
        val newStart = along(run.x, run.y)
        if (newLine != line || newStart != null) {
            finished = finished.union(lineBox())
            reach = 0f
            line = newLine
        }
        if (newStart != null) {
            start = newStart
            length = stretch
        }
        val spacing = run.style.letterSpacing.coerceAtLeast(0f) + run.style.wordSpacing.coerceAtLeast(0f)
        length += run.content.length * (fontSize + spacing) + abs(along(run.dx, run.dy))
        reach = maxOf(reach, LINE_REACH_EM * fontSize, fontSize + abs(run.baselineShift))
    }

    fun box(): Rect = finished.union(lineBox())

    private fun addOnPath(
        placement: TextPathPlacement,
        reach: Float,
    ) {
        if (placement !== path) {
            path = placement
            pathBox = pathTightBounds(placement.path)?.let { bounds -> placement.pathTransform.apply(bounds) }
        }
        val box = pathBox ?: return
        finished = finished.union(Rect(box.x - reach, box.y - reach, box.width + 2f * reach, box.height + 2f * reach))
    }

    private fun lineBox(): Rect =
        if (vertical) {
            Rect(line - reach, start - length, 2f * reach, 2f * length)
        } else {
            Rect(start - length, line - reach, 2f * length, 2f * reach)
        }

    private fun <T> along(
        x: T,
        y: T,
    ): T =
        if (vertical) {
            y
        } else {
            x
        }

    private fun <T> across(
        x: T,
        y: T,
    ): T =
        if (vertical) {
            x
        } else {
            y
        }
}
