package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

internal const val CHART_BAR_COUNT: Int = 6
internal const val CHART_MAX_VALUE: Float = 100f
internal const val CHART_STEP: Float = 10f
private const val CHART_MAX_STEPS: Int = 10
private const val CHART_RANDOM_SEED: Int = 42
private const val CHART_BASELINE_Y: Float = 180f
private const val CHART_MAX_BAR_HEIGHT: Float = 150f
private const val CHART_LEFT_MARGIN: Float = 20f
private const val CHART_BAR_WIDTH: Float = 22f
private const val CHART_BAR_SPACING: Float = 8f
private const val CHART_AXIS_WIDTH: Float = 160f
private const val CHART_AXIS_THICKNESS: Float = 2f
private const val CHART_EASE_RATE: Float = 6f
private const val CHART_SNAP_DISTANCE: Float = 0.05f
private const val CHART_BAR_CSS: String = "#4fa1ff"
private const val CHART_AXIS_CSS: String = "#1d1d1f"
private const val CHART_STEP_DOWN: Int = -1
private const val CHART_STEP_UP: Int = 1
private const val CHART_BAR_LABEL: String = "Bar"
private const val CHART_DOWN_LABEL: String = "-"
private const val CHART_UP_LABEL: String = "+"
private const val CHART_RANDOMISE_LABEL: String = "Randomise"
private const val CHART_VALUES_LABEL: String = "Values"
private const val CHART_VALUE_SEPARATOR: String = ", "

/** Where one bar sits and how tall it is, in viewBox units. */
internal class BarGeometry(
    internal val x: Float,
    internal val y: Float,
    internal val width: Float,
    internal val height: Float,
)

/** A built bar chart: its document and the node ids of its bars, in value order. */
internal class ChartScene(
    internal val doc: SvgDocument,
    internal val barIds: List<NodeId>,
)

/** The starting values: a rising ramp, so every bar starts at a distinct height. */
internal fun initialChartValues(): List<Float> = List(size = CHART_BAR_COUNT) { index -> (index + 1) * CHART_STEP }

/** Geometry of bar [index] for [value]: its height scales with the value and it stands on the baseline. */
internal fun barGeometry(
    index: Int,
    value: Float,
): BarGeometry {
    val height = value / CHART_MAX_VALUE * CHART_MAX_BAR_HEIGHT
    return BarGeometry(
        x = CHART_LEFT_MARGIN + index * (CHART_BAR_WIDTH + CHART_BAR_SPACING),
        y = CHART_BASELINE_Y - height,
        width = CHART_BAR_WIDTH,
        height = height,
    )
}

/**
 * One animation step from [current] toward [target]: an exponential ease over [deltaSeconds],
 * snapped onto [target] once within [CHART_SNAP_DISTANCE] so the transition ends exactly.
 */
internal fun approachValue(
    current: Float,
    target: Float,
    deltaSeconds: Float,
): Float {
    val next = current + (target - current) * (1f - exp(x = -CHART_EASE_RATE * deltaSeconds))
    if (abs(x = target - next) < CHART_SNAP_DISTANCE) {
        return target
    }
    return next
}

/** [CHART_BAR_COUNT] random values, each a whole number of [CHART_STEP]s, drawn from [random]. */
internal fun randomValues(random: Random): List<Float> =
    List(size = CHART_BAR_COUNT) {
        random.nextInt(
            until =
                CHART_MAX_STEPS + 1,
        ) *
            CHART_STEP
    }

/** [value] moved by [steps] whole steps, clamped to the chart range. */
internal fun stepChartValue(
    value: Float,
    steps: Int,
): Float = (value + steps * CHART_STEP).coerceIn(minimumValue = 0f, maximumValue = CHART_MAX_VALUE)

/** [values] with only the entry at [index] stepped by [steps]. */
internal fun List<Float>.stepBar(
    index: Int,
    steps: Int,
): List<Float> =
    mapIndexed { position, value ->
        if (position == index) {
            stepChartValue(value = value, steps = steps)
        } else {
            value
        }
    }

/** Builds the chart document for [values]: one rect per bar plus a baseline axis, under a 200x200 root. */
internal fun buildChartScene(values: List<Float>): ChartScene {
    val bars: List<SvgRect> =
        values.mapIndexed { index, value ->
            val geometry = barGeometry(index = index, value = value)
            Build.rect(
                x = geometry.x,
                y = geometry.y,
                width = geometry.width,
                height = geometry.height,
                style = Style(fill = Paint.Solid(color = color(css = CHART_BAR_CSS))),
            )
        }
    val axis =
        Build.rect(
            x = CHART_LEFT_MARGIN,
            y = CHART_BASELINE_Y,
            width = CHART_AXIS_WIDTH,
            height = CHART_AXIS_THICKNESS,
            style = Style(fill = Paint.Solid(color = color(css = CHART_AXIS_CSS))),
        )
    val children: List<SvgNode> = bars + axis
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = REACTIVE_VIEWBOX_SIZE, height = REACTIVE_VIEWBOX_SIZE),
            children = children.toPersistentList(),
        )
    return ChartScene(doc = Build.document(root = root), barIds = bars.map { it.nodeId })
}

/**
 * Moves the bars whose value differs between [from] and [to]: only their `y` and `height`
 * are written, through `set`, so every other bar keeps its node instance.
 */
internal fun SvgDocument.moveBars(
    barIds: List<NodeId>,
    from: List<Float>,
    to: List<Float>,
): SvgDocument {
    var moved = this
    for (index in barIds.indices) {
        if (from[index] != to[index]) {
            val geometry = barGeometry(index = index, value = to[index])
            moved =
                moved
                    .set(id = barIds[index], attr = SvgRect.Y, value = geometry.y)
                    .set(id = barIds[index], attr = SvgRect.Height, value = geometry.height)
        }
    }
    return moved
}

/**
 * **Data-driven chart** demo: a bar chart built once from a list of numbers. Steppers and
 * randomise change the target values; an animated transition eases the bars toward them,
 * writing only the bars that move through `set`, never rebuilding the document.
 */
@Composable
internal fun DataChartDemo() {
    val scene = remember { buildChartScene(values = initialChartValues()) }
    var target by remember { mutableStateOf(value = initialChartValues()) }
    var shown by remember { mutableStateOf(value = initialChartValues()) }
    var doc by remember { mutableStateOf(value = scene.doc) }
    var selectedBar by remember { mutableStateOf(value = 0) }
    var seed by remember { mutableStateOf(value = CHART_RANDOM_SEED) }
    PlaybackFrames(playing = shown != target) { delta ->
        val next =
            shown.zip(
                other = target,
            ) { current, goal -> approachValue(current = current, target = goal, deltaSeconds = delta) }
        doc = doc.moveBars(barIds = scene.barIds, from = shown, to = next)
        shown = next
    }
    Column(verticalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
        ReactiveCanvas(doc = doc)
        SvgSourceBox(document = doc)
        Row(horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
            for (index in 0 until CHART_BAR_COUNT) {
                SelectableChip(label = "$CHART_BAR_LABEL ${index + 1}", selected = index == selectedBar) {
                    selectedBar = index
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(space = REACTIVE_CONTROL_GAP_DP.dp)) {
            OutlinedButton(onClick = { target = target.stepBar(index = selectedBar, steps = CHART_STEP_DOWN) }) {
                Text(text = CHART_DOWN_LABEL)
            }
            OutlinedButton(onClick = { target = target.stepBar(index = selectedBar, steps = CHART_STEP_UP) }) {
                Text(text = CHART_UP_LABEL)
            }
            Button(onClick = {
                target = randomValues(random = Random(seed = seed))
                seed += 1
            }) {
                Text(text = CHART_RANDOMISE_LABEL)
            }
        }
        Text(
            text = "$CHART_VALUES_LABEL: ${shown.joinToString(
                separator = CHART_VALUE_SEPARATOR,
            ) { it.toInt().toString() }}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
