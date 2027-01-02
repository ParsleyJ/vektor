package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.path.internal.domain.flattenedChords
import com.parsleyj.vektor.scene.internal.domain.GLYPH_CLIP_REGION
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike

// Per-variant hit predicates for hit testing (ADR-0032). Each takes the point already
// mapped into the node's local space; the traversal in HitTest.kt does the mapping.

/** Whether [point] is inside [rect], edges included. */
internal fun containsClosed(
    rect: Rect,
    point: Point,
): Boolean = point.x >= rect.x && point.x <= rect.right && point.y >= rect.y && point.y <= rect.bottom

/**
 * Fill or stroke hit on a path leaf. The local bounds are a quick reject; the
 * clip is applied last so it only runs for points that already hit the geometry.
 */
internal fun pathHits(
    node: PathLike,
    local: Point,
): Boolean =
    node.visible &&
        containsClosed(rect = node.localBounds, point = local) &&
        clipAccepts(clip = node.clip, point = local) &&
        (fillHit(node = node, local = local) || strokeHit(node = node, local = local))

private fun fillHit(
    node: PathLike,
    local: Point,
): Boolean =
    node.fill != ResolvedPaint.None &&
        pointInChords(chords = node.path.flattenedChords(closeSubpaths = true), point = local, fillRule = node.fillRule)

private fun strokeHit(
    node: PathLike,
    local: Point,
): Boolean {
    val stroke = node.stroke
    return stroke != null &&
        anyChordWithin(
            chords = node.path.flattenedChords(closeSubpaths = false),
            point = local,
            radius =
                stroke.width / 2f,
        )
}

/** Image hit: inside the destination rectangle of a visible image. */
internal fun imageHits(
    node: ImageLike,
    local: Point,
): Boolean =
    node.visible && containsClosed(rect = node.dst, point = local) && clipAccepts(clip = node.clip, point = local)

/** Text hit: inside the glyph-less [TextLike.geometryBox], when at least one run is visible. */
internal fun textHits(
    node: TextLike,
    local: Point,
): Boolean {
    val box = node.geometryBox
    return box != null &&
        node.runs.any { run -> run.style.visible } &&
        containsClosed(rect = box, point = local) &&
        clipAccepts(clip = node.clip, point = local)
}

/** Slot hit: inside the slot's bounds. */
internal fun slotHits(
    node: SlotMarker,
    local: Point,
): Boolean = containsClosed(rect = node.bounds, point = local)

/**
 * Whether a group's clip admits [local]; failing it hides the subtree. The viewport rectangle does not
 * gate hits: the painter fills it but never clips to it, so what is painted outside it stays hittable.
 */
internal fun containerAccepts(
    node: Container,
    local: Point,
): Boolean {
    val mask = node.mask
    return clipAccepts(clip = node.clip, point = local) &&
        (mask?.region != GLYPH_CLIP_REGION || mask.content.hitTest(point = local) != null)
}
