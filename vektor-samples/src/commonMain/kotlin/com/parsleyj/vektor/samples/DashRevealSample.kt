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
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.cubicTo
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.path.lineTo
import com.parsleyj.vektor.core.path.moveTo
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.svg
import kotlinx.collections.immutable.persistentListOf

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
fun DashRevealSample() {
    MaterialTheme {
        Surface {
            val sample = remember { buildDashRevealDocument() }
            val pathLen = remember { sample.pathData.length() }

            val transition = rememberInfiniteTransition(label = "dashReveal")
            val progress by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec =
                    infiniteRepeatable(
                        animation = tween(durationMillis = 2500, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart,
                    ),
                label = "dashRevealProgress",
            )

            val doc =
                sample.doc.set(
                    sample.pathId,
                    Attributes.Style,
                    sample.baseStyle.copy(strokeDashOffset = dashOffsetFor(pathLen, progress)),
                )

            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline),
                contentAlignment = Alignment.Center,
            ) {
                Vektor(
                    document = doc,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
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
): Float = pathLength * (1f - progress.coerceIn(0f, 1f))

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

    val strokeColor = Paint.Solid(Color.Resolved(0.15f, 0.45f, 0.85f, 1f))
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
                    Rect(0f, 0f, 200f, 200f),
            ) {
                val svgPath =
                    path(style = baseStyle) {
                        // A checkmark-like stroke with visible curvature.
                        moveTo(30f, 120f)
                        cubicTo(50f, 140f, 70f, 160f, 90f, 130f)
                        lineTo(170f, 50f)
                    }
                capturedPathId = svgPath.nodeId
                capturedPathData = svgPath.d
                capturedBaseStyle = svgPath.style
            }
        }

    val pathId = requireNotNull(capturedPathId) { "DSL block did not register a path" }
    val pathData = requireNotNull(capturedPathData) { "DSL block did not capture path data" }
    val style = requireNotNull(capturedBaseStyle) { "DSL block did not capture path style" }

    // Compute initial dash array from path length and set it in the document.
    val pathLength = pathData.length()
    val dashedStyle = style.copy(strokeDashArray = persistentListOf(pathLength))
    val dashedDoc = doc.set(pathId, Attributes.Style, dashedStyle)

    return DashRevealDocumentSnapshot(
        doc = dashedDoc,
        pathId = pathId,
        pathData = pathData,
        baseStyle = dashedStyle,
    )
}
