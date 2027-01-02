package com.parsleyj.vektor.samples

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import androidx.compose.ui.graphics.Color as ComposeColor

private const val PLAYGROUND_RECT_ID: String = "playgroundRect"
private const val PLAYGROUND_SIBLING_ID: String = "playgroundSibling"
private const val PLAYGROUND_RECT_X: Float = 25f
private const val PLAYGROUND_RECT_Y: Float = 45f
private const val PLAYGROUND_RECT_WIDTH: Float = 150f
private const val PLAYGROUND_RECT_HEIGHT: Float = 110f
private const val PLAYGROUND_SIBLING_CX: Float = 160f
private const val PLAYGROUND_SIBLING_CY: Float = 160f
private const val PLAYGROUND_SIBLING_R: Float = 22f
private const val PLAYGROUND_INITIAL_STROKE_WIDTH: Float = 4f
private const val PLAYGROUND_MAX_STROKE_WIDTH: Float = 16f
private const val PLAYGROUND_MAX_CORNER_RADIUS: Float = 50f
private const val PLAYGROUND_SWATCH_SIZE_DP: Int = 36
private const val PLAYGROUND_SWATCH_GAP_DP: Int = 8
private const val PLAYGROUND_LABEL_GAP_DP: Int = 6
private const val SIBLING_CSS: String = "#9aa5b1"
private const val CORAL_CSS: String = "#e4572e"
private const val CORAL_ARGB: Long = 0xFFE4572EL
private const val TEAL_CSS: String = "#29a19c"
private const val TEAL_ARGB: Long = 0xFF29A19CL
private const val INDIGO_CSS: String = "#3b3bb3"
private const val INDIGO_ARGB: Long = 0xFF3B3BB3L
private const val AMBER_CSS: String = "#f3a712"
private const val AMBER_ARGB: Long = 0xFFF3A712L
private const val INK_CSS: String = "#1d1d1f"
private const val INK_ARGB: Long = 0xFF1D1D1FL
private const val FILL_LABEL: String = "Fill"
private const val STROKE_LABEL: String = "Stroke"
private const val STROKE_WIDTH_LABEL: String = "stroke-width"
private const val OPACITY_LABEL: String = "opacity"
private const val RX_LABEL: String = "rx"
private const val MAX_OPACITY: Float = 1f
private const val MIN_SLIDER_VALUE: Float = 0f

/**
 * A colour the playground can paint with: [paint] is the vektor colour written into the
 * document, [display] is the same colour drawn by the swatch chip.
 */
private class PlaygroundSwatch(
    css: String,
    argb: Long,
) {
    val paint: Color = color(css = css)
    val display: ComposeColor = ComposeColor(color = argb)
}

private val PLAYGROUND_CORAL: PlaygroundSwatch = PlaygroundSwatch(css = CORAL_CSS, argb = CORAL_ARGB)
private val PLAYGROUND_INK: PlaygroundSwatch = PlaygroundSwatch(css = INK_CSS, argb = INK_ARGB)
private val PLAYGROUND_SWATCHES: List<PlaygroundSwatch> =
    listOf(
        PLAYGROUND_CORAL,
        PlaygroundSwatch(css = TEAL_CSS, argb = TEAL_ARGB),
        PlaygroundSwatch(css = INDIGO_CSS, argb = INDIGO_ARGB),
        PlaygroundSwatch(css = AMBER_CSS, argb = AMBER_ARGB),
        PLAYGROUND_INK,
    )

/**
 * **Style playground** demo: swatches and sliders edit `fill`, `stroke`, `stroke-width`,
 * `opacity` and `rx` of one rect through `SvgDocument.set`. The readout shows how many
 * nodes kept their instance across the last edit: the untouched circle always does.
 */
@Composable
internal fun StylePlaygroundDemo() {
    val initial = remember { buildPlaygroundDocument() }
    var state by remember { mutableStateOf(value = EditedDocument(previous = initial, current = initial)) }
    val doc = state.current
    val style = doc.get(svgId = PLAYGROUND_RECT_ID, attr = Attributes.Style)
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc)
        SvgSourceBox(document = doc)
        SwatchRow(label = FILL_LABEL) { picked -> state = state.edit { it.withFill(fill = picked.paint) } }
        SwatchRow(label = STROKE_LABEL) { picked -> state = state.edit { it.withStroke(stroke = picked.paint) } }
        LabeledSlider(
            label = STROKE_WIDTH_LABEL,
            value = style.strokeWidth ?: MIN_SLIDER_VALUE,
            range = MIN_SLIDER_VALUE..PLAYGROUND_MAX_STROKE_WIDTH,
        ) { value -> state = state.edit { it.withStrokeWidth(width = value) } }
        LabeledSlider(
            label = OPACITY_LABEL,
            value = style.opacity ?: MAX_OPACITY,
            range = MIN_SLIDER_VALUE..MAX_OPACITY,
        ) { value -> state = state.edit { it.withOpacity(opacity = value) } }
        LabeledSlider(
            label = RX_LABEL,
            value = doc.get(svgId = PLAYGROUND_RECT_ID, attr = SvgRect.Rx) ?: MIN_SLIDER_VALUE,
            range = MIN_SLIDER_VALUE..PLAYGROUND_MAX_CORNER_RADIUS,
        ) { value -> state = state.edit { it.withCornerRadius(radius = value) } }
        IdentityReadout(shared = doc.sharedNodeCount(previous = state.previous), total = doc.nodeList().size)
    }
}

/**
 * The fixture for the style playground: a styled rect the controls edit, and an untouched
 * circle beside it, under a 200x200 root.
 */
internal fun buildPlaygroundDocument(): SvgDocument {
    val rect =
        Build.rect(
            x = PLAYGROUND_RECT_X,
            y = PLAYGROUND_RECT_Y,
            width = PLAYGROUND_RECT_WIDTH,
            height = PLAYGROUND_RECT_HEIGHT,
            style =
                Style(
                    fill = Paint.Solid(color = PLAYGROUND_CORAL.paint),
                    stroke = Paint.Solid(color = PLAYGROUND_INK.paint),
                    strokeWidth = PLAYGROUND_INITIAL_STROKE_WIDTH,
                ),
            id = PLAYGROUND_RECT_ID,
        )
    val sibling =
        Build.circle(
            cx = PLAYGROUND_SIBLING_CX,
            cy = PLAYGROUND_SIBLING_CY,
            r = PLAYGROUND_SIBLING_R,
            style = Style(fill = Paint.Solid(color = color(css = SIBLING_CSS))),
            id = PLAYGROUND_SIBLING_ID,
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            children = persistentListOf<SvgNode>(rect, sibling),
        )
    return Build.document(root = root)
}

/** Applies [transform] to the rect's [Style], written back through `set`. */
internal fun SvgDocument.updateRectStyle(transform: (Style) -> Style): SvgDocument =
    set(
        svgId = PLAYGROUND_RECT_ID,
        attr = Attributes.Style,
        value = transform(get(svgId = PLAYGROUND_RECT_ID, attr = Attributes.Style)),
    )

/** Sets the rect's solid fill to [fill]. */
internal fun SvgDocument.withFill(fill: Color): SvgDocument =
    updateRectStyle { it.copy(fill = Paint.Solid(color = fill)) }

/** Sets the rect's solid stroke to [stroke]. */
internal fun SvgDocument.withStroke(stroke: Color): SvgDocument =
    updateRectStyle { it.copy(stroke = Paint.Solid(color = stroke)) }

/** Sets the rect's `stroke-width` to [width]. */
internal fun SvgDocument.withStrokeWidth(width: Float): SvgDocument = updateRectStyle { it.copy(strokeWidth = width) }

/** Sets the rect's element `opacity` to [opacity]. */
internal fun SvgDocument.withOpacity(opacity: Float): SvgDocument = updateRectStyle { it.copy(opacity = opacity) }

/** Sets the rect's `rx` corner radius to [radius]. */
internal fun SvgDocument.withCornerRadius(radius: Float): SvgDocument =
    set(svgId = PLAYGROUND_RECT_ID, attr = SvgRect.Rx, value = radius)

/** A row of tappable colour swatches under a [label]; calls [onPick] with the tapped swatch. */
@Composable
private fun SwatchRow(
    label: String,
    onPick: (PlaygroundSwatch) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(space = PLAYGROUND_LABEL_GAP_DP.dp)) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(space = PLAYGROUND_SWATCH_GAP_DP.dp),
        ) {
            for (swatch in PLAYGROUND_SWATCHES) {
                Box(
                    modifier =
                        Modifier
                            .size(size = PLAYGROUND_SWATCH_SIZE_DP.dp)
                            .clip(shape = CircleShape)
                            .background(color = swatch.display)
                            .clickable { onPick(swatch) },
                )
            }
        }
    }
}
