package com.parsleyj.vektor.compose.internal.inbound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.compose.SvgPointerEvent
import com.parsleyj.vektor.compose.SvgPointerKind
import com.parsleyj.vektor.compose.Vektor
import com.parsleyj.vektor.compose.VektorViewState
import com.parsleyj.vektor.compose.internal.domain.PointerCapture
import com.parsleyj.vektor.compose.internal.domain.pointerToDocument
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.hitTest

/**
 * The inputs pointer dispatch reads at event time. Built on every composition and kept live through
 * `rememberUpdatedState`, so a mid-drag re-projection or fit change is seen by the next event without
 * restarting the pointer loop and losing its captures.
 */
internal class PointerScene(
    internal val tree: List<Renderable>,
    internal val viewBox: Rect?,
    internal val contentScale: ContentScale,
    internal val alignment: Alignment,
    internal val layoutDirection: LayoutDirection,
    internal val viewState: VektorViewState,
)

/**
 * Builds the pointer modifier for a [Vektor] that has a pointer callback. Called only in that case, so
 * the scene is never built on the null path.
 */
@Composable
internal fun rememberSvgPointerModifier(
    tree: List<Renderable>,
    viewBox: Rect?,
    contentScale: ContentScale,
    alignment: Alignment,
    viewState: VektorViewState,
    emit: (SvgPointerEvent) -> Unit,
): Modifier {
    val scene =
        rememberUpdatedState(
            PointerScene(
                tree = tree,
                viewBox = viewBox,
                contentScale = contentScale,
                alignment = alignment,
                layoutDirection = LocalLayoutDirection.current,
                viewState = viewState,
            ),
        )
    return Modifier.svgPointerInput(scene, emit)
}

/**
 * Attaches pointer dispatch to this container: converts raw Compose pointer events into
 * [SvgPointerEvent]s and passes each to [emit]. Only scrolls and moves of a pressed pointer
 * are consumed, and only when the event reports a node. A captured node still counts when
 * the pointer moves outside its bounds.
 *
 * Document positions do not depend on padding passed through the caller's modifier: the pointer input sits
 * after that padding, so the pixel offset it reads is already canvas-relative.
 */
internal fun Modifier.svgPointerInput(
    scene: State<PointerScene>,
    emit: (SvgPointerEvent) -> Unit,
): Modifier =
    pointerInput(scene, emit) {
        val capture = PointerCapture()
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                dispatchPointerEvent(event, this@pointerInput.size, scene.value, capture, emit)
            }
        }
    }

/**
 * The per-event values every changed pointer in one raw event needs: the fit (view included) that maps pixels to
 * document space, the viewBox that fit is built from, the tree to hit-test, and the Shift state.
 */
internal class PointerFrame(
    internal val fit: Affine,
    internal val viewBox: Rect,
    internal val tree: List<Renderable>,
    internal val shift: Boolean,
)

/**
 * Dispatches one raw [event] given the canvas [canvasSize]. Zero-sized canvases emit nothing, because
 * their fit cannot be inverted.
 */
private fun dispatchPointerEvent(
    event: PointerEvent,
    canvasSize: IntSize,
    scene: PointerScene,
    capture: PointerCapture,
    emit: (SvgPointerEvent) -> Unit,
) {
    if (canvasSize.width <= 0 || canvasSize.height <= 0) {
        return
    }
    val canvas = Size(canvasSize.width.toFloat(), canvasSize.height.toFloat())
    val fit =
        scene.viewState.viewTransform *
            composeContentFit(
                viewBox = scene.viewBox,
                canvasSize = canvas,
                contentScale = scene.contentScale,
                alignment = scene.alignment,
                layoutDirection = scene.layoutDirection,
            )
    val viewBox = scene.viewBox ?: Rect(0f, 0f, canvas.width, canvas.height)
    val frame =
        PointerFrame(fit = fit, viewBox = viewBox, tree = scene.tree, shift = event.keyboardModifiers.isShiftPressed)
    val scroll = event.type == PointerEventType.Scroll
    for (change in event.changes) {
        dispatchChange(change, scroll, frame, capture, emit)
    }
}

/**
 * Emits the event(s) for one pointer [change], applying the consumption policy of [consumesPointerChange].
 */
private fun dispatchChange(
    change: PointerInputChange,
    scroll: Boolean,
    frame: PointerFrame,
    capture: PointerCapture,
    emit: (SvgPointerEvent) -> Unit,
) {
    val position = pointerToDocument(Point(change.position.x, change.position.y), frame.fit) ?: return
    val pointerId = change.id.value
    val hitAtPointer: () -> NodeId? = { frame.tree.hitTest(position) }
    if (scroll) {
        val delta = change.scrollDelta
        val hit = hitAtPointer()
        emit(svgPointerEvent(SvgPointerKind.Scroll, pointerId, position, hit, frame, Point(delta.x, delta.y)))
        if (consumesPointerChange(SvgPointerKind.Scroll, hit, change.pressed)) {
            change.consume()
        }
    } else if (change.changedToDownIgnoreConsumed()) {
        emit(svgPointerEvent(SvgPointerKind.Down, pointerId, position, capture.onDown(pointerId, hitAtPointer()), frame))
    } else if (change.changedToUpIgnoreConsumed()) {
        emit(svgPointerEvent(SvgPointerKind.Up, pointerId, position, capture.onUp(pointerId, hitAtPointer), frame))
    } else if (change.positionChangedIgnoreConsumed()) {
        val hit =
            if (change.pressed) {
                capture.onMove(pointerId, hitAtPointer)
            } else {
                capture.onHover(pointerId, hitAtPointer)
            }
        emit(svgPointerEvent(SvgPointerKind.Move, pointerId, position, hit, frame))
        if (consumesPointerChange(SvgPointerKind.Move, hit, change.pressed)) {
            change.consume()
        }
    }
}

/**
 * Whether the raw change behind a [kind] event with reported [node] is consumed, so an enclosing
 * scrollable does not act on it. A scroll or pressed move must report a node to be consumed.
 * A press over empty space captures nothing, so its drag moves pass through.
 */
internal fun consumesPointerChange(
    kind: SvgPointerKind,
    node: NodeId?,
    pressed: Boolean,
): Boolean =
    node != null &&
        (kind == SvgPointerKind.Scroll || (kind == SvgPointerKind.Move && pressed))

private fun svgPointerEvent(
    kind: SvgPointerKind,
    pointerId: Long,
    position: Point,
    hit: NodeId?,
    frame: PointerFrame,
    scrollDelta: Point = Point(0f, 0f),
): SvgPointerEvent =
    SvgPointerEvent(
        kind = kind,
        pointerId = pointerId,
        position = position,
        viewBox = frame.viewBox,
        hit = hit,
        scrollDelta = scrollDelta,
        shift = frame.shift,
    )
