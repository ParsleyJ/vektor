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
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.sin

internal const val BLOB_ANCHOR_COUNT: Int = 5
internal const val BLOB_BASE_RADIUS: Float = 60f
internal const val BLOB_WOBBLE_AMPLITUDE: Float = 14f
private const val BLOB_PERIOD_SECONDS: Float = 5f
private const val BLOB_WOBBLE_PHASE_STEP: Float = 1.7f
private const val CATMULL_ROM_DIVISOR: Float = 6f
private const val BLOB_GRADIENT_PERIOD_SECONDS: Float = 8f
private const val BLOB_GRADIENT_ID = "blobGradient"
private const val BLOB_A_RED: Float = 0.31f
private const val BLOB_A_GREEN: Float = 0.63f
private const val BLOB_A_BLUE: Float = 1f
private const val BLOB_B_RED: Float = 0.98f
private const val BLOB_B_GREEN: Float = 0.45f
private const val BLOB_B_BLUE: Float = 0.6f

private val BLOB_COLOR_A: Color.Resolved =
    Color.Resolved(
        r = BLOB_A_RED,
        g = BLOB_A_GREEN,
        b = BLOB_A_BLUE,
        a = OPAQUE_ALPHA,
    )
private val BLOB_COLOR_B: Color.Resolved =
    Color.Resolved(
        r = BLOB_B_RED,
        g = BLOB_B_GREEN,
        b = BLOB_B_BLUE,
        a = OPAQUE_ALPHA,
    )

/**
 * **Morphing blob** demo: a closed Catmull-Rom path whose anchors wobble
 * on their own phases, filled with a linear gradient whose stop colours
 * shift back and forth. The path's `d` and the gradient node are both
 * replaced per frame; untouched siblings keep their identity.
 */
@Composable
internal fun MorphingBlobDemo() {
    var scene by remember { mutableStateOf(value = buildBlobScene()) }
    var phase by remember { mutableFloatStateOf(value = 0f) }
    var playing by remember { mutableStateOf(value = true) }
    PlaybackFrames(playing = playing) { delta ->
        phase += delta
        scene = applyBlobFrame(scene = scene, phase = phase)
    }
    Column(verticalArrangement = Arrangement.spacedBy(space = ANIMATED_CONTROL_GAP_DP.dp)) {
        AnimatedCanvas(doc = scene.doc)
        SvgSourceBox(document = scene.doc)
        PlayPauseButton(playing = playing) { playing = !playing }
    }
}

/**
 * Blob anchor points after [phase] seconds: [BLOB_ANCHOR_COUNT] points evenly
 * spaced on angles around the canvas centre, each with its own wobble phase.
 */
internal fun blobAnchors(phase: Float): List<Point> =
    List(size = BLOB_ANCHOR_COUNT) { index ->
        val angle = TAU * index / BLOB_ANCHOR_COUNT
        val wobble = sin(x = TAU * phase / BLOB_PERIOD_SECONDS + index * BLOB_WOBBLE_PHASE_STEP)
        orbitPoint(
            centre = Point(x = ANIMATED_CANVAS_CENTRE, y = ANIMATED_CANVAS_CENTRE),
            radius = BLOB_BASE_RADIUS + BLOB_WOBBLE_AMPLITUDE * wobble,
            angle = angle,
        )
    }

/** Closed smooth path through [blobAnchors] at [phase], built from Catmull-Rom cubic segments. */
internal fun blobPathData(phase: Float): PathData {
    val anchors = blobAnchors(phase = phase)
    val commands =
        buildList<PathCommand> {
            add(element = PathCommand.MoveTo(x = anchors[0].x, y = anchors[0].y))
            for (index in anchors.indices) {
                add(element = catmullRomSegment(anchors = anchors, index = index))
            }
            add(element = PathCommand.Close)
        }
    return PathData(commands = commands.toPersistentList())
}

/** Gradient stops after [phase] seconds: the two stop colours swap back and forth. */
internal fun blobGradientStops(phase: Float): ImmutableList<SvgStop> {
    val progress =
        easeInOutSine(
            progress = triangleWave(progress = periodicProgress(phase = phase, period = BLOB_GRADIENT_PERIOD_SECONDS)),
        )
    return persistentListOf(
        SvgStop(offset = 0f, stopColor = lerpColor(from = BLOB_COLOR_A, to = BLOB_COLOR_B, progress = progress)),
        SvgStop(offset = 1f, stopColor = lerpColor(from = BLOB_COLOR_B, to = BLOB_COLOR_A, progress = progress)),
    )
}

/** One Catmull-Rom segment from `anchors[index]` to the next anchor, as a cubic. */
private fun catmullRomSegment(
    anchors: List<Point>,
    index: Int,
): PathCommand.CubicTo {
    val count = anchors.size
    val previous = anchors[(index - 1 + count) % count]
    val start = anchors[index]
    val end = anchors[(index + 1) % count]
    val after = anchors[(index + 2) % count]
    return PathCommand.CubicTo(
        x1 = start.x + (end.x - previous.x) / CATMULL_ROM_DIVISOR,
        y1 = start.y + (end.y - previous.y) / CATMULL_ROM_DIVISOR,
        x2 = end.x - (after.x - start.x) / CATMULL_ROM_DIVISOR,
        y2 = end.y - (after.y - start.y) / CATMULL_ROM_DIVISOR,
        x = end.x,
        y = end.y,
    )
}

/** Blob scene: the document, the path id, and the id of the gradient node currently in it. */
private class BlobScene(
    val doc: SvgDocument,
    val pathId: NodeId,
    val gradientId: NodeId,
)

private fun buildBlobScene(): BlobScene {
    val gradient =
        Build.linearGradient(
            id = BLOB_GRADIENT_ID,
            stops = blobGradientStops(phase = 0f),
        )
    val path =
        Build.path(
            d = blobPathData(phase = 0f),
            style = Style(fill = Paint.Ref(id = BLOB_GRADIENT_ID)),
        )
    val root =
        Build.svg(
            viewBox = Rect(x = 0f, y = 0f, width = ANIMATED_CANVAS_SIZE, height = ANIMATED_CANVAS_SIZE),
            children = persistentListOf<SvgNode>(Build.defs(children = persistentListOf<SvgNode>(gradient)), path),
        )
    return BlobScene(doc = Build.document(root = root), pathId = path.nodeId, gradientId = gradient.nodeId)
}

private fun applyBlobFrame(
    scene: BlobScene,
    phase: Float,
): BlobScene {
    val gradient = Build.linearGradient(id = BLOB_GRADIENT_ID, stops = blobGradientStops(phase = phase))
    val doc =
        scene.doc
            .set(id = scene.pathId, attr = SvgPath.D, value = blobPathData(phase = phase))
            .replace(nodeId = scene.gradientId, new = gradient)
    return BlobScene(doc = doc, pathId = scene.pathId, gradientId = gradient.nodeId)
}
