package com.parsleyj.vektor.samples

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.cubicTo
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.path.length
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import com.parsleyj.vektor.build.document

private const val DASH_REVEAL_DURATION_MS = 2500
private const val DASH_REVEAL_TRANSITION_LABEL = "dashReveal"
private const val DASH_REVEAL_PROGRESS_LABEL = "dashRevealProgress"
private const val DASH_REVEAL_PREVIEW_HEIGHT_DP = 220

/**
 * Demonstrates the self-drawing-path animation technique:
 * a stroked `<path>` is revealed frame-by-frame by animating
 * `strokeDashOffset` from `pathLength` down to `0` using
 * `rememberInfiniteTransition`.
 *
 * The path's total length is measured once via `PathData.length()`;
 * `strokeDashArray` is set to `[pathLength]` (doubled to `[len, len]` by
 * the renderer), so the dash cycle equals the full stroke. Animating the
 * offset from `len → 0` slides the visible dash over the path, creating
 * a "write-on" effect. Only the path's `Style` changes per frame —
 * structural sharing via `SvgDocument.set` keeps other nodes stable.
 */
@Composable
internal fun DashRevealSample() {
    val sample = remember { buildDashRevealDocument() }
    val pathLen = remember { sample.pathData.length() }

    val transition = rememberInfiniteTransition(label = DASH_REVEAL_TRANSITION_LABEL)
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = DASH_REVEAL_DURATION_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = DASH_REVEAL_PROGRESS_LABEL,
    )

    val doc =
        sample.doc.set(
            id = sample.pathId,
            attr = Attributes.Style,
            value = sample.baseStyle.copy(strokeDashOffset = dashOffsetFor(pathLength = pathLen, progress = progress)),
        )

    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height = DASH_REVEAL_PREVIEW_HEIGHT_DP.dp)
                .border(width = 1.dp, color = MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(
            document = doc,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Computes the `strokeDashOffset` for a given animation [progress] in `[0, 1]`.
 *
 * [progress] = 0 → offset is [pathLength] (path fully hidden).
 * [progress] = 1 → offset is 0 (path fully revealed).
 * Values outside `[0, 1]` are clamped.
 */
internal fun dashOffsetFor(
    pathLength: Float,
    progress: Float,
): Float = pathLength * (1f - progress.coerceIn(minimumValue = 0f, maximumValue = 1f))

/** Snapshot of the dash-reveal document components needed per frame. */
private data class DashRevealDocumentSnapshot(
    val doc: SvgDocument,
    val pathId: NodeId,
    val pathData: PathData,
    val baseStyle: Style,
)

private fun buildDashRevealDocument(): DashRevealDocumentSnapshot {
    var capturedPathId: NodeId? = null
    var capturedPathData: PathData? = null
    var capturedBaseStyle: Style? = null

    val strokeColor = Paint.Solid(color = Color.Resolved(r = 0.15f, g = 0.45f, b = 0.85f, a = 1f))
    val baseStyle =
        Style(
            fill = Paint.None,
            stroke = strokeColor,
            strokeWidth = 5f,
            strokeLineCap = StrokeLineCap.Round,
        )

    val doc =
        Build.document {
            svg(
                viewBox =
                    Rect(x = 0f, y = 0f, width = 200f, height = 200f),
            ) {
                val svgPath =
                    path(style = baseStyle) {
                        // A checkmark-like stroke with visible curvature.
                        moveTo(x = 30f, y = 120f)
                        cubicTo(x1 = 50f, y1 = 140f, x2 = 70f, y2 = 160f, x = 90f, y = 130f)
                        lineTo(x = 170f, y = 50f)
                    }
                capturedPathId = svgPath.nodeId
                capturedPathData = svgPath.d
                capturedBaseStyle = svgPath.style
            }
        }

    val pathId = requireNotNull(value = capturedPathId) { "DSL block did not register a path" }
    val pathData = requireNotNull(value = capturedPathData) { "DSL block did not capture path data" }
    val style = requireNotNull(value = capturedBaseStyle) { "DSL block did not capture path style" }

    // Compute initial dash array from path length and set it in the document.
    val pathLength = pathData.length()
    val dashedStyle = style.copy(strokeDashArray = persistentListOf(pathLength))
    val dashedDoc = doc.set(id = pathId, attr = Attributes.Style, value = dashedStyle)

    return DashRevealDocumentSnapshot(
        doc = dashedDoc,
        pathId = pathId,
        pathData = pathData,
        baseStyle = dashedStyle,
    )
}
