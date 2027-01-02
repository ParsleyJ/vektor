package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.internal.domain.inverseOrNull
import com.parsleyj.vektor.document.path.internal.domain.flattenedChords
import com.parsleyj.vektor.scene.projection.ClipChild
import com.parsleyj.vektor.scene.projection.ClipDefinition

/** Whether [point] passes [clip], or always when there is no clip. */
internal fun clipAccepts(
    clip: ClipDefinition?,
    point: Point,
): Boolean = clip == null || clipContains(clip = clip, point = point)

/**
 * Whether [point] (in the clipped element's space) lies in the union of the
 * clip's children, further restricted by the chained [ClipDefinition.intersect].
 * A clip with no children admits nothing.
 */
internal fun clipContains(
    clip: ClipDefinition,
    point: Point,
): Boolean =
    clip.children.any { child -> clipChildContains(child = child, point = point) } &&
        clipAccepts(clip = clip.intersect, point = point)

/**
 * Whether [point] lies in one clip child. The child's path is in its own space,
 * so the point is mapped through the inverse of [ClipChild.ctm], and its chained
 * clip is evaluated in that same child space.
 */
internal fun clipChildContains(
    child: ClipChild,
    point: Point,
): Boolean {
    val inverse = child.ctm.inverseOrNull() ?: return false
    val local = inverse.apply(p = point)
    return pointInChords(
        chords = child.path.flattenedChords(closeSubpaths = true),
        point = local,
        fillRule = child.fillRule,
    ) &&
        clipAccepts(clip = child.intersect, point = local)
}
