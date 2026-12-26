package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.internal.domain.EPSILON_DETERMINANT
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.path.internal.domain.flattenedChords
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import kotlin.math.abs

// Per-variant hit predicates for hit testing (ADR-0032). Each takes the point already
// mapped into the node's local space; the traversal in HitTest.kt does the mapping.

/** Whether [point] is inside [rect], edges included. */
internal fun containsClosed(
    rect: Rect,
    point: Point,
): Boolean = point.x >= rect.x && point.x <= rect.right && point.y >= rect.y && point.y <= rect.bottom

/** The inverse of this transform, or `null` when it is too close to singular to invert. */
internal fun Affine.inverseOrNull(): Affine? {
    val determinant = a * d - b * c
    if (abs(determinant) < EPSILON_DETERMINANT) {
        return null
    }
    return inverse()
}

/**
 * Fill or stroke hit on a path leaf. The local bounds are a quick reject; the
 * clip is applied last so it only runs for points that already hit the geometry.
 */
internal fun pathHits(
    node: PathLike,
    local: Point,
): Boolean =
    node.visible &&
        containsClosed(node.localBounds, local) &&
        clipAccepts(node.clip, local) &&
        (fillHit(node, local) || strokeHit(node, local))

private fun fillHit(
    node: PathLike,
    local: Point,
): Boolean =
    node.fill != ResolvedPaint.None &&
        pointInChords(node.path.flattenedChords(closeSubpaths = true), local, node.fillRule)

private fun strokeHit(
    node: PathLike,
    local: Point,
): Boolean {
    val stroke = node.stroke
    return stroke != null &&
        anyChordWithin(node.path.flattenedChords(closeSubpaths = false), local, stroke.width / 2f)
}

/** Image hit: inside the destination rectangle of a visible image. */
internal fun imageHits(
    node: ImageLike,
    local: Point,
): Boolean = node.visible && containsClosed(node.dst, local) && clipAccepts(node.clip, local)

/** Text hit: inside the glyph-less [TextLike.geometryBox], when at least one run is visible. */
internal fun textHits(
    node: TextLike,
    local: Point,
): Boolean {
    val box = node.geometryBox
    return box != null &&
        node.runs.any { run -> run.style.visible } &&
        containsClosed(box, local) &&
        clipAccepts(node.clip, local)
}

/** Slot hit: inside the slot's bounds. */
internal fun slotHits(
    node: SlotMarker,
    local: Point,
): Boolean = containsClosed(node.bounds, local)

/**
 * Whether a group's clip admits [local]; failing it hides the subtree. The viewport rectangle does not
 * gate hits: the painter fills it but never clips to it, so what is painted outside it stays hittable.
 */
internal fun containerAccepts(
    node: Container,
    local: Point,
): Boolean = clipAccepts(node.clip, local)
