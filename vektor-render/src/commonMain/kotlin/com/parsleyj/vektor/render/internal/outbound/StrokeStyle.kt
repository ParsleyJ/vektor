package com.parsleyj.vektor.render.internal.outbound

import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.StrokeLineJoin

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
internal fun ResolvedStroke.toComposeStroke(): Stroke =
    Stroke(
        width = width,
        miter = miterLimit,
        cap = lineCap.toStrokeCap(),
        join = lineJoin.toStrokeJoin(),
        pathEffect =
            if (dashArray.isEmpty()) {
                null
            } else {
                PathEffect.dashPathEffect(intervals = dashArray.toFloatArray(), phase = dashOffset)
            },
    )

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
