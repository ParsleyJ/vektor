package com.parsleyj.vektor.samples

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.color
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.StrokeLineCap
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf

private const val SPINNER_RING_RADIUS: Float = 70f
private const val SPINNER_STROKE_WIDTH: Float = 12f
private const val SPINNER_ARC_FRACTION: Float = 0.3f
private const val SPINNER_ROTATION_PERIOD_SECONDS: Float = 1.6f
internal const val SPINNER_CRAWL_PERIOD_SECONDS: Float = 2.4f
private const val SPINNER_PULSE_PERIOD_SECONDS: Float = 1.2f
internal const val SPINNER_DOT_MIN_RADIUS: Float = 6f
internal const val SPINNER_DOT_MAX_RADIUS: Float = 14f
private const val SPINNER_ARC_CSS = "#4fa1ff"
private const val SPINNER_DOT_CSS = "#ffb347"

/**
 * **Spinner loader** demo: a dashed arc ring rotated by a `<g>` transform
 * while its `stroke-dashoffset` crawls, with a centre dot whose `r` pulses.
 * Proves rotation and dash-offset mutations on one document, per frame.
 */
@Composable
internal fun SpinnerDemo() {
    var scene by remember { mutableStateOf(value = buildSpinnerScene()) }
    var phase by remember { mutableFloatStateOf(value = 0f) }
    var playing by remember { mutableStateOf(value = true) }
    PlaybackFrames(playing = playing) { delta ->
        phase += delta
        scene = applySpinnerFrame(scene = scene, phase = phase)
    }
    Column(verticalArrangement = Arrangement.spacedBy(space = ANIMATED_CONTROL_GAP_DP.dp)) {
        AnimatedCanvas(doc = scene.doc)
        SvgSourceBox(document = scene.doc)
        PlayPauseButton(playing = playing) { playing = !playing }
    }
}

/** Ring rotation in radians after [phase] seconds. */
internal fun spinnerRotationRadians(phase: Float): Float =
    periodicProgress(phase = phase, period = SPINNER_ROTATION_PERIOD_SECONDS) * TAU

/** Dash-pattern offset that makes the arc crawl once around a ring of [circumference]. */
internal fun spinnerDashOffset(
    phase: Float,
    circumference: Float,
): Float = periodicProgress(phase = phase, period = SPINNER_CRAWL_PERIOD_SECONDS) * circumference

/** Centre-dot radius: eases between the min and max radius and back once per pulse period. */
internal fun spinnerDotRadius(phase: Float): Float =
    lerpFloat(
        from = SPINNER_DOT_MIN_RADIUS,
        to = SPINNER_DOT_MAX_RADIUS,
        progress =
            easeInOutSine(
                progress =
                    triangleWave(
                        progress = periodicProgress(phase = phase, period = SPINNER_PULSE_PERIOD_SECONDS),
                    ),
            ),
    )

/** Spinner scene: the document plus the ids and base style the per-frame update mutates. */
private class SpinnerScene(
    val doc: SvgDocument,
    val ringId: NodeId,
    val arcId: NodeId,
    val dotId: NodeId,
    val arcStyle: Style,
)

private fun buildSpinnerScene(): SpinnerScene {
    val circumference = TAU * SPINNER_RING_RADIUS
    val arcLength = circumference * SPINNER_ARC_FRACTION
    val arcStyle =
        Style(
            stroke = Paint.Solid(color = color(css = SPINNER_ARC_CSS)),
            strokeWidth = SPINNER_STROKE_WIDTH,
            strokeLineCap = StrokeLineCap.Round,
            strokeDashArray = persistentListOf(arcLength, circumference - arcLength),
        )
    val arc =
        Build.circle(
            cx = ANIMATED_CANVAS_CENTRE,
            cy = ANIMATED_CANVAS_CENTRE,
            r = SPINNER_RING_RADIUS,
            style = arcStyle,
        )
    val ring = Build.g(children = persistentListOf<SvgNode>(arc))
    val dot =
        Build.circle(
            cx = ANIMATED_CANVAS_CENTRE,
            cy = ANIMATED_CANVAS_CENTRE,
            r = SPINNER_DOT_MIN_RADIUS,
            style = Style(fill = Paint.Solid(color = color(css = SPINNER_DOT_CSS))),
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = ANIMATED_CANVAS_SIZE, height = ANIMATED_CANVAS_SIZE),
            children = persistentListOf<SvgNode>(ring, dot),
        )
    return SpinnerScene(
        doc = Build.document(root = root),
        ringId = ring.nodeId,
        arcId = arc.nodeId,
        dotId = dot.nodeId,
        arcStyle = arcStyle,
    )
}

private fun applySpinnerFrame(
    scene: SpinnerScene,
    phase: Float,
): SpinnerScene {
    val circumference = TAU * SPINNER_RING_RADIUS
    val doc =
        scene.doc
            .set(
                id = scene.ringId,
                attr = Attributes.Transform,
                value =
                    Affine.rotate(
                        radians = spinnerRotationRadians(phase = phase),
                        cx = ANIMATED_CANVAS_CENTRE,
                        cy = ANIMATED_CANVAS_CENTRE,
                    ),
            ).set(
                id = scene.arcId,
                attr = Attributes.Style,
                value =
                    scene.arcStyle.copy(
                        strokeDashOffset = spinnerDashOffset(phase = phase, circumference = circumference),
                    ),
            ).set(id = scene.dotId, attr = SvgCircle.R, value = spinnerDotRadius(phase = phase))
    return SpinnerScene(
        doc = doc,
        ringId = scene.ringId,
        arcId = scene.arcId,
        dotId = scene.dotId,
        arcStyle = scene.arcStyle,
    )
}
