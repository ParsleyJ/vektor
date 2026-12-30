# Animated dash reveal (self-drawing path)

Stroke a `<path>` with a single-element `strokeDashArray` equal to its
total `length()`, then animate `strokeDashOffset` from `len → 0` to reveal
the stroke incrementally — the "write-on" effect with zero extra nodes.

```kotlin
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.cubicTo
import com.parsleyj.vektor.build.lineTo
import com.parsleyj.vektor.build.moveTo
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Color
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.path.length
import com.parsleyj.vektor.core.style.StrokeLineCap
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf

@Composable
fun DashRevealSample() {
    // 1. Build the document once; capture pathId and pathData.
    val sample = remember { buildDocument() }
    val pathLen = remember { sample.pathData.length() }

    // 2. Animate progress 0 → 1 on an infinite loop.
    val transition = rememberInfiniteTransition(label = "dashReveal")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "dashRevealProgress",
    )

    // 3. Per frame: derive doc as a plain val from the remembered base —
    //    do NOT store it in mutableStateOf; writing state during composition
    //    causes an infinite-recomposition loop. Structural sharing keeps
    //    every other node stable (no recomposition of siblings).
    val offset = pathLen * (1f - progress.coerceIn(0f, 1f))
    val doc = sample.doc.set(
        sample.pathId,
        Attributes.Style,
        sample.baseStyle.copy(strokeDashOffset = offset),
    )

    Vektor(document = doc, modifier = Modifier.fillMaxSize())
}

private data class DashRevealSnapshot(
    val doc: SvgDocument,
    val pathId: NodeId,
    val pathData: PathData,
    val baseStyle: Style,
)

private fun buildDocument(): DashRevealSnapshot {
    var capturedId: NodeId? = null
    var capturedData: PathData? = null
    val stroke = Style(
        fill = Paint.None,
        stroke = Paint.Solid(Color.Resolved(0.15f, 0.45f, 0.85f, 1f)),
        strokeWidth = 5f,
        strokeLineCap = StrokeLineCap.Round,
    )
    val doc = Build.document {
        svg(viewBox = Rect(0f, 0f, 200f, 200f)) {
            val p = path(style = stroke) {
                moveTo(30f, 120f)
                cubicTo(50f, 140f, 70f, 160f, 90f, 130f)
                lineTo(170f, 50f)
            }
            capturedId = p.nodeId
            capturedData = p.d
        }
    }
    val id = requireNotNull(capturedId)
    val data = requireNotNull(capturedData)
    val len = data.length()
    val dashedStyle = stroke.copy(strokeDashArray = persistentListOf(len))
    return DashRevealSnapshot(
        doc = doc.set(id, Attributes.Style, dashedStyle),
        pathId = id,
        pathData = data,
        baseStyle = dashedStyle,
    )
}
```

> **`length()` precision** — results are exact for straight lines and
> `Close` segments; Bézier curves and arcs use adaptive polyline
> flattening (see `PathLength.kt` KDoc) and are very close but not
> pixel-perfect. For a reveal animation the approximation is
> imperceptible.
>
> **Single-element dash doubling** — a `strokeDashArray` of `[len]` is
> interpreted as `[len, len]` per the SVG spec (odd-count arrays are
> doubled), so one full dash covers the path and one full gap follows.
> Animating the offset from `len → 0` slides the dash onto the path.
>
> **Structural sharing** — `SvgDocument.set` replaces only the path's
> `Style` node; all other nodes in the document are reused by reference.
> Sibling shapes do not recompose during the animation.
