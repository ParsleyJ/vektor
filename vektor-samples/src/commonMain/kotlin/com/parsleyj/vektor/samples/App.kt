package com.parsleyj.vektor.samples

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.core.Build
import com.parsleyj.vektor.core.Color
import com.parsleyj.vektor.core.NodeId
import com.parsleyj.vektor.core.Paint
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Style
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.get
import com.parsleyj.vektor.core.set

/**
 * The tracer-bullet sample composable consumed by every demo app.
 *
 * Holds a [SvgDocument] in `mutableStateOf` and drives a single
 * `<circle>`'s radius from a Material slider. The constant sibling
 * `Text` element below the slider does *not* recompose during slider
 * drags — proof that the structural-sharing invariant from
 * `SvgDocument.set` is preserved end-to-end through the Compose
 * adapter.
 *
 * Future slices add slot dispatch, off-screen rasterize, and the
 * remaining SVG shapes; the App body grows accordingly.
 */
@Composable
fun App() {
    MaterialTheme {
        Surface {
            val initial = remember { buildInitialDocument() }
            var doc by remember { mutableStateOf(initial.doc) }
            val circleId = initial.circleId

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Vektor(
                        document = doc,
                        modifier = Modifier
                            .size(VIEWBOX_SIZE.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outline),
                    )
                }
                Slider(
                    modifier = Modifier.fillMaxWidth(),
                    value = doc.get(circleId, SvgCircle.R),
                    onValueChange = { newR ->
                        doc = doc.set(circleId, SvgCircle.R, newR)
                    },
                    valueRange = MIN_R..MAX_R,
                )
                Text(
                    text = "constant",
                    style = MaterialTheme.typography.bodyMedium,
                )
                BasicText(text = "(sibling does not recompose during slider drag)")
            }
        }
    }
}

/**
 * Initial-document fixture: a single green `<circle>` at the center
 * of a 200x200 viewBox.
 */
private data class InitialDocument(val doc: SvgDocument, val circleId: NodeId)

private fun buildInitialDocument(): InitialDocument {
    var circleNodeId: NodeId? = null
    val doc = Build.document {
        svg(viewBox = Rect(0f, 0f, VIEWBOX_SIZE, VIEWBOX_SIZE)) {
            circleNodeId = circle(
                cx = VIEWBOX_SIZE / 2f,
                cy = VIEWBOX_SIZE / 2f,
                r = INITIAL_R,
                style = Style(fill = Paint.Solid(Color.Resolved(0.2f, 0.7f, 0.3f, 1f))),
            ).nodeId
        }
    }
    return InitialDocument(
        doc = doc,
        circleId = requireNotNull(circleNodeId) { "DSL block did not register a circle" },
    )
}

private const val VIEWBOX_SIZE: Float = 200f
private const val MIN_R: Float = 5f
private const val MAX_R: Float = 95f
private const val INITIAL_R: Float = 40f
