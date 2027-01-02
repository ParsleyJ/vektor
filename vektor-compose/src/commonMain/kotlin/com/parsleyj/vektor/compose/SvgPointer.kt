package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.NodeId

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
