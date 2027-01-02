package com.parsleyj.vektor.samples.slots

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.parsleyj.vektor.compose.SlotGeometry
import com.parsleyj.vektor.compose.SlotPlacement
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.rememberVektorViewState
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import kotlinx.coroutines.launch

private const val GLIDE_NANOS: Float = 600_000_000f
private const val TARGET_KEY: String = "target"
private val TargetBox: Rect = Rect(x = 70f, y = 30f, width = 60f, height = 40f)
private const val TARGET_ROTATION_DEGREES: Float = 15f
private const val HANDLE_RADIUS_PX: Float = 14f
private const val HANDLE_STROKE_PX: Float = 4f
private val HandleColor: Color = Color(color = 0xFF00C853)

/** Six tile slots on the board: dragging one moves it without recomposing any slot's content. */
@Composable
internal fun DragSixTilesDemo() {
    val viewState = rememberVektorViewState()
    val offsets = remember { BOARD_TILES.map { mutableStateOf(value = Offset.Zero) } }
    val recompositions = remember { BOARD_TILES.map { Counter() } }
    val scope = rememberCoroutineScope()
    DemoColumn(
        caption =
            "Drag any tile around: the fps stays high and every 'recomposed' count stays at 0. " +
                "Glide moves tile 1 onto tile 2's frame by itself.",
    ) {
        Button(
            onClick = {
                scope.launch {
                    glide(
                        state = offsets.first(),
                        dx = BOARD_TILES[1].box.x - BOARD_TILES[0].box.x,
                        dy = BOARD_TILES[1].box.y - BOARD_TILES[0].box.y,
                    )
                }
            },
        ) {
            Text(text = "Glide tile 1 to tile 2")
        }
        Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.boardFrame(), viewState = viewState) {
            TileSlots(geometryOf = { tile ->
                offsets[BOARD_TILES.indexOf(element = tile)].value.let { tile.geometryAt(dx = it.x, dy = it.y) }
            }) { tile ->
                val index = BOARD_TILES.indexOf(element = tile)
                CountRecompositions(counter = recompositions[index])
                TileFill(
                    color = tile.color,
                    modifier =
                        Modifier.pointerInput(key1 = tile.id) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val pixelsPerUnit = viewState.templateToScreen?.a ?: 1f
                                offsets[index].value += drag / pixelsPerUnit
                            }
                        },
                    label = tile.id,
                )
            }
        }
        Hud {
            listOf(
                element =
                    "recomposed since mount: " +
                        BOARD_TILES.indices.joinToString { index -> "${index + 1}=${recompositions[index].value - 1}" },
            )
        }
    }
}

/** Moves [state] by ([dx], [dy]) over [GLIDE_NANOS], one step per frame. */
private suspend fun glide(
    state: MutableState<Offset>,
    dx: Float,
    dy: Float,
) {
    val from = state.value
    var start = -1L
    var progress = 0f
    while (progress < 1f) {
        val now = withFrameNanos { it }
        if (start < 0L) {
            start = now
        }
        progress = minOf(a = 1f, b = (now - start) / GLIDE_NANOS)
        state.value = Offset(x = from.x + dx * progress, y = from.y + dy * progress)
    }
}

/** A rotated slot with handles drawn in screen space from its transform: they stay glued at every zoom. */
@Composable
internal fun ZoomAlignmentDemo() {
    val viewState = rememberVektorViewState()
    DemoColumn(caption = "Pinch and drag the board: the green handles stay glued to the tilted card at every zoom.") {
        Button(onClick = { viewState.viewTransform = Affine.identity() }) { Text(text = "Reset") }
        Box(modifier = Modifier.boardFrame().panZoomGestures(viewState = viewState)) {
            Vektor(svg = REFERENCE_BOARD_SVG, modifier = Modifier.fillMaxSize(), viewState = viewState) {
                TileSlots { tile -> TileFill(color = tile.color) }
                Slot(
                    key = TARGET_KEY,
                    placement = SlotPlacement.Top,
                    geometry = { SlotGeometry(box = TargetBox, rotationDegrees = TARGET_ROTATION_DEGREES) },
                ) {
                    TileFill(color = Color(color = 0xCCFFFFFF), label = TARGET_KEY)
                }
            }
            Canvas(modifier = Modifier.fillMaxSize()) { drawHandles(viewState = viewState) }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHandles(viewState: VektorViewState) {
    val toScreen = viewState.slotTransform(key = TARGET_KEY) ?: return
    val corners =
        listOf(
            Point(x = 0f, y = 0f),
            Point(x = TargetBox.width, y = 0f),
            Point(x = TargetBox.width, y = TargetBox.height),
            Point(x = 0f, y = TargetBox.height),
        ).map { corner -> toScreen.apply(p = corner) }
    val outline = Path()
    corners.forEachIndexed { index, corner ->
        if (index == 0) {
            outline.moveTo(x = corner.x, y = corner.y)
        } else {
            outline.lineTo(x = corner.x, y = corner.y)
        }
    }
    outline.close()
    drawPath(path = outline, color = HandleColor, style = Stroke(width = HANDLE_STROKE_PX))
    corners.forEach { corner ->
        drawCircle(color = HandleColor, radius = HANDLE_RADIUS_PX, center = Offset(x = corner.x, y = corner.y))
    }
}
