package com.parsleyj.vektor.compose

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
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.hitTest
import kotlin.math.abs

/**
 * The kind of a [SvgPointerEvent] (ADR-0033).
 */
public enum class SvgPointerKind {
    /** A pointer went down. [SvgPointerEvent.hit] is the node under it, and that node is captured for the pointer. */
    Down,

    /** A pointer moved. A pressed pointer reports its captured node; a hovering pointer reports the node under it. */
    Move,

    /** A pointer was released. Reports the node captured at its [Down]. */
    Up,

    /**
     * A pointer gesture was cancelled. The capture is released and reports the captured node.
     * The Compose adapter does not synthesize this kind yet: raw pointer events carry no cancel signal.
     */
    Cancel,

    /** A wheel or trackpad scroll. [SvgPointerEvent.scrollDelta] is set and [SvgPointerEvent.hit] is a fresh hit test. */
    Scroll,
}

/**
 * One pointer event delivered to the `onPointerEvent` callback of [Vektor] (ADR-0033).
 *
 * @property kind what happened: press, move, release, cancel or scroll.
 * @property pointerId the Compose pointer id of the finger or mouse, so concurrent pointers stay apart.
 * @property position the pointer position in document user space, after the inverse of the content fit
 *   and of the [VektorViewState.viewTransform].
 * @property viewBox the document-space rectangle [position] was mapped through: the viewBox the scene the
 *   event was dispatched with used. A document without a viewBox maps pixels one to one, so it is the canvas
 *   rectangle in pixels. Read [position] against this value, not against a viewBox from a later composition.
 * @property hit the topmost node under the pointer, or `null` when nothing is hit. See [SvgPointerKind] for how
 *   a captured pointer reports its node.
 * @property scrollDelta the raw wheel delta for a [SvgPointerKind.Scroll] event; zero for every other kind.
 *   It is not converted into document units.
 * @property shift `true` while the Shift key is held.
 */
public data class SvgPointerEvent(
    val kind: SvgPointerKind,
    val pointerId: Long,
    val position: Point,
    val viewBox: Rect,
    val hit: NodeId?,
    val scrollDelta: Point,
    val shift: Boolean,
)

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
 * Pointer capture (ADR-0033): remembers, per pointer id, the node under the pointer at Down, so
 * Move, Up and Cancel of that pointer keep reporting it while the pointer leaves the node. Each pointer
 * has its own entry, so two simultaneous pointers capture independently.
 *
 * Every function returns the node the event should report.
 */
internal class PointerCapture {
    private val capturedNodes = mutableMapOf<Long, NodeId?>()

    /** Captures [hit] for [pointerId] and returns it. */
    internal fun onDown(
        pointerId: Long,
        hit: NodeId?,
    ): NodeId? {
        capturedNodes[pointerId] = hit
        return hit
    }

    /** Returns the node captured for [pointerId], or [hitAtPointer] when that pointer is not down. */
    internal fun onMove(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? = capturedOrHit(pointerId, hitAtPointer)

    /** Releases the capture for [pointerId] and returns its node, or [hitAtPointer] when it was not down. */
    internal fun onUp(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? = releaseCapture(pointerId, hitAtPointer)

    /** Releases the capture for [pointerId] and returns its node, or `null` when it was not down. */
    internal fun onCancel(pointerId: Long): NodeId? = releaseCapture(pointerId) { null }

    /** Whether [pointerId] went down and has not been released yet. */
    internal fun isCaptured(pointerId: Long): Boolean = capturedNodes.containsKey(pointerId)

    /**
     * A move of a pointer that is not pressed is hover. Any capture still held for [pointerId] is stale
     * (its Up was lost), so it is released, and the node under the pointer is reported.
     */
    internal fun onHover(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        capturedNodes.remove(pointerId)
        return hitAtPointer()
    }

    /** The captured node of [pointerId] while it is down, leaving the capture in place. */
    private fun capturedOrHit(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        if (isCaptured(pointerId)) {
            return capturedNodes[pointerId]
        }
        return hitAtPointer()
    }

    /** Removes the capture of [pointerId] and returns its node, or [hitAtPointer] when it was not down. */
    private fun releaseCapture(
        pointerId: Long,
        hitAtPointer: () -> NodeId?,
    ): NodeId? {
        if (isCaptured(pointerId)) {
            return capturedNodes.remove(pointerId)
        }
        return hitAtPointer()
    }
}

/** Mirrors the singularity threshold of core's `Affine.inverse` (`EPSILON_DETERMINANT`, internal there). */
private const val MIN_ABS_DETERMINANT: Float = 1e-7f

/**
 * Maps a composable-local [pixel] point into document user space by inverting [fit].
 *
 * Returns `null` when [fit] is not invertible (zero or non-finite determinant), so the caller drops the
 * event instead of letting [Affine.inverse] throw.
 */
internal fun pointerToDocument(
    pixel: Point,
    fit: Affine,
): Point? = fit.inverseOrNull()?.apply(pixel)

/** The inverse of this transform, or `null` when its determinant is zero or not finite. */
internal fun Affine.inverseOrNull(): Affine? {
    val determinant = a * d - b * c
    return if (!determinant.isFinite() || abs(determinant) < MIN_ABS_DETERMINANT) {
        null
    } else {
        inverse()
    }
}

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
 * [SvgPointerEvent]s and passes each to [emit]. Events are not consumed, so overlays above the canvas
 * keep working. A Scroll or a drag Move of a pressed pointer is consumed only when it reports a node,
 * so an enclosing scrollable does not move while the document is being dragged or scrolled over content.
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
 * scrollable does not act on it. Only a scroll over a node, or a drag of a pressed pointer over a node,
 * is consumed. A press over empty space captures nothing, so its drag moves pass through.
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
