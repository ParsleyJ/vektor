package com.parsleyj.vektor.samples

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Button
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.compose.DebugOverlay
import com.parsleyj.vektor.compose.FlashConfig
import com.parsleyj.vektor.compose.SlotResolver
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.rememberSvgPainter
import com.parsleyj.vektor.compose.slotResolver
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set

private const val DEMO_CONTROL_GAP_DP = 12
private const val INTERACTIVE_CANVAS_HEIGHT_DP = 220
private const val PAINTER_CANVAS_HEIGHT_DP = 140
private const val DEBUG_CANVAS_HEIGHT_DP = 260
private const val SCALE_OPTION_GAP_DP = 8
private const val SCALE_OPTION_CORNER_RADIUS_DP = 8
private const val SCALE_OPTION_VERTICAL_INSET_DP = 8

/**
 * **Content scale** demo: a [ContentScaleSwitcher] over a wide, fixed-height
 * canvas rendering the basic-shapes document. The frame's aspect ratio
 * differs from the square 200x200 viewBox, so Fit / Crop / FillBounds / None
 * are visibly distinct.
 */
@Composable
internal fun ContentScaleDemo() {
    val doc = remember { buildInitialDocument().doc }
    var contentScale by remember { mutableStateOf<ContentScale>(ContentScale.Fit) }
    Column(verticalArrangement = Arrangement.spacedBy(DEMO_CONTROL_GAP_DP.dp)) {
        ContentScaleSwitcher(selected = contentScale, onSelect = { contentScale = it })
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(INTERACTIVE_CANVAS_HEIGHT_DP.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline),
            contentAlignment = Alignment.Center,
        ) {
            Vektor(
                document = doc,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
        }
    }
}

/**
 * **Painter API** demo: the basic-shapes document consumed as a Compose
 * Painter — `Image` draws [rememberSvgPainter] exactly like any other
 * painter (no slot support; use [Vektor] for slots).
 */
@Composable
internal fun PainterApiDemo() {
    val doc = remember { buildInitialDocument().doc }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(PAINTER_CANVAS_HEIGHT_DP.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = rememberSvgPainter(doc, contentScale = ContentScale.Fit),
            contentDescription = "VeKTor sample via SvgPainter",
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * **Slot dispatch** demo: the basic-shapes document with its
 * `id="slotButton"` `<rect>` replaced by a real Material [Button] via
 * [Vektor]'s `slotResolver`. Clicking the button increments the counter
 * below the canvas, proving pointer input flows through the slot.
 */
@Composable
internal fun SlotDispatchDemo() {
    val doc = remember { buildInitialDocument().doc }
    var slotClicks by remember { mutableStateOf(0) }
    // remembered (no keys) so the resolver and its content lambda keep stable
    // identity across recompositions — the SlotBox stays skip-eligible.
    val slotResolver: SlotResolver =
        remember {
            slotResolver { node ->
                if (node.id == SLOT_BUTTON_ID) {
                    { _ -> SlotDemoButton(onClick = { slotClicks++ }) }
                } else {
                    null
                }
            }
        }
    Column(
        verticalArrangement = Arrangement.spacedBy(DEMO_CONTROL_GAP_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(INTERACTIVE_CANVAS_HEIGHT_DP.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline),
            contentAlignment = Alignment.Center,
        ) {
            Vektor(
                document = doc,
                modifier = Modifier.fillMaxSize(),
                slotResolver = slotResolver,
            )
        }
        Text(
            text = "Slot button clicks: $slotClicks",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

/**
 * **Reactive mutation** demo: a [Slider] drives the centre `<circle>`'s
 * radius through [SvgDocument.set]. The constant sibling `Text` below the
 * slider does not recompose during drags — proof the structural-sharing
 * invariant survives the Compose adapter end to end.
 */
@Composable
internal fun ReactiveMutationDemo() {
    val initial = remember { buildInitialDocument() }
    var doc by remember { mutableStateOf(initial.doc) }
    val circleId = initial.circleId
    Column(
        verticalArrangement = Arrangement.spacedBy(DEMO_CONTROL_GAP_DP.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(INTERACTIVE_CANVAS_HEIGHT_DP.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outline),
            contentAlignment = Alignment.Center,
        ) {
            Vektor(
                document = doc,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Slider(
            modifier = Modifier.fillMaxWidth(),
            value = doc.get(circleId, SvgCircle.R),
            onValueChange = { newR -> doc = doc.set(circleId, SvgCircle.R, newR) },
            valueRange = MIN_R..MAX_R,
        )
        Text(text = "constant", style = MaterialTheme.typography.bodyMedium)
        BasicText(text = "(sibling does not recompose during slider drag)")
    }
}

/**
 * **Debug overlay** demo: the basic-shapes document rendered with [Vektor]'s
 * `debug` overlay enabled — node bounds, ids, and a recomposition flash
 * drawn on top of the scene.
 */
@Composable
internal fun DebugOverlayDemo() {
    val doc = remember { buildInitialDocument().doc }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(DEBUG_CANVAS_HEIGHT_DP.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline),
        contentAlignment = Alignment.Center,
    ) {
        Vektor(
            document = doc,
            modifier = Modifier.fillMaxSize(),
            debug = DebugOverlay(bounds = true, ids = true, flash = FlashConfig()),
        )
    }
}

/**
 * The Compose [Button] that slot dispatch overlays onto the
 * `id="slotButton"` `<rect>`: the rect itself never paints — [Vektor]
 * replaces it with this real Material button, sized and clipped to the
 * rect's bounds, and forwards pointer input so [onClick] fires.
 */
@Composable
private fun SlotDemoButton(onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxSize()) {
        Text("Slot!")
    }
}

/**
 * A compact row of selectable labels that picks the [ContentScale] applied
 * to the demo canvas, so a viewer can watch the same document fit a
 * non-square frame four different ways.
 *
 * The options are reference-identity singletons on [ContentScale] (`Fit`,
 * `Crop`, `FillBounds`, `None`); the [selected] one is rendered filled, the
 * rest tonal.
 */
@Composable
private fun ContentScaleSwitcher(
    selected: ContentScale,
    onSelect: (ContentScale) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(SCALE_OPTION_GAP_DP.dp),
    ) {
        for (option in CONTENT_SCALE_OPTIONS) {
            val label = option.first
            val scale = option.second
            val isSelected = scale === selected
            val background =
                if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                }
            val foreground =
                if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            Surface(
                color = background,
                shape = RoundedCornerShape(SCALE_OPTION_CORNER_RADIUS_DP.dp),
                modifier =
                    Modifier
                        .weight(1f)
                        .clickable { onSelect(scale) },
            ) {
                Text(
                    text = label,
                    color = foreground,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = SCALE_OPTION_VERTICAL_INSET_DP.dp),
                )
            }
        }
    }
}

/**
 * The ContentScale options offered by [ContentScaleSwitcher], in display
 * order. Held as an ordered `(label, scale)` list rather than switched over,
 * because [ContentScale] is an open Compose interface (its members are
 * reference-identity singletons), not a Kotlin sealed type.
 */
private val CONTENT_SCALE_OPTIONS: List<Pair<String, ContentScale>> =
    listOf(
        "Fit" to ContentScale.Fit,
        "Crop" to ContentScale.Crop,
        "FillBounds" to ContentScale.FillBounds,
        "None" to ContentScale.None,
    )
