package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style

/** The vertices a `marker-mid` leaves out. */
private const val END_VERTICES: Int = 2

/**
 * How an element refers to a definition that is built again for it.
 *
 * @property isPartOfSilhouette whether it is followed for the child of a
 *   `<clipPath>`, which becomes nothing but a path.
 */
internal enum class ReferenceKind(
    public val isPartOfSilhouette: Boolean,
) {
    CLIP_PATH(isPartOfSilhouette = true),
    MASK(isPartOfSilhouette = false),
    FILTER(isPartOfSilhouette = false),
    FILL(isPartOfSilhouette = true),
    STROKE(isPartOfSilhouette = true),
    VIEWPORT_FILL(isPartOfSilhouette = true),
    MARKER_START(isPartOfSilhouette = false),
    MARKER_MID(isPartOfSilhouette = false),
    MARKER_END(isPartOfSilhouette = false),

    /** The only one that is an element inside `<text>` and no property. */
    TREF(isPartOfSilhouette = false),
}

/** An element's reference to the definition [id], which is built [times] times for it. */
internal data class Reference(
    public val kind: ReferenceKind,
    public val id: String,
    public val times: Int = 1,
)

/**
 * What a drawn element refers to through its cascaded style, in the order it is
 * charged. Only a shape, with its [vertices], has paints and markers; those of a
 * text are its [paintReferences].
 */
internal fun Style.references(vertices: Int): List<Reference> =
    buildList {
        clipPathId(value = clipPath)?.let { add(element = Reference(kind = ReferenceKind.CLIP_PATH, id = it)) }
        maskId(value = mask)?.let { add(element = Reference(kind = ReferenceKind.MASK, id = it)) }
        filterId(value = filter)?.let { add(element = Reference(kind = ReferenceKind.FILTER, id = it)) }
        if (vertices == 0) {
            serverId(
                paint = viewportFill,
            )?.let { add(element = Reference(kind = ReferenceKind.VIEWPORT_FILL, id = it)) }
        } else {
            addAll(elements = paintReferences())
            markerStart?.ifEmpty { null }?.let { add(element = Reference(kind = ReferenceKind.MARKER_START, id = it)) }
            markerEnd?.ifEmpty { null }?.let { add(element = Reference(kind = ReferenceKind.MARKER_END, id = it)) }
        }
        if (vertices > END_VERTICES) {
            markerMid?.ifEmpty { null }?.let {
                add(
                    element =
                        Reference(
                            kind = ReferenceKind.MARKER_MID,
                            id = it,
                            times =
                                vertices - END_VERTICES,
                        ),
                )
            }
        }
    }

/** This style as if the element did not refer to anything through [kind]; a paint becomes its fallback. */
internal fun Style.without(kind: ReferenceKind): Style =
    when (kind) {
        ReferenceKind.CLIP_PATH -> copy(clipPath = null)
        ReferenceKind.MASK -> copy(mask = null)
        ReferenceKind.FILTER -> copy(filter = null)
        ReferenceKind.FILL -> copy(fill = fallbackOf(paint = fill))
        ReferenceKind.STROKE -> copy(stroke = fallbackOf(paint = stroke))
        ReferenceKind.VIEWPORT_FILL -> copy(viewportFill = fallbackOf(paint = viewportFill))
        ReferenceKind.MARKER_START -> copy(markerStart = null)
        ReferenceKind.MARKER_MID -> copy(markerMid = null)
        ReferenceKind.MARKER_END -> copy(markerEnd = null)
        ReferenceKind.TREF -> this
    }

private fun clipPathId(value: ClipPathValue?): String? =
    when (value) {
        is ClipPathValue.Ref -> value.id

        is ClipPathValue.Shape,
        null,
        -> null
    }

private fun maskId(value: MaskValue?): String? =
    when (value) {
        is MaskValue.Ref -> value.id

        MaskValue.None,
        null,
        -> null
    }

private fun filterId(value: FilterValue?): String? =
    when (value) {
        is FilterValue.Ref -> value.id

        is FilterValue.Inline,
        null,
        -> null
    }

/** The id of the gradient, pattern or `<solidColor>` that [paint] refers to. */
internal fun serverId(paint: Paint?): String? =
    when (paint) {
        is Paint.Ref -> paint.id

        is Paint.Solid,
        Paint.None,
        Paint.CurrentColor,
        Paint.ContextFill,
        Paint.ContextStroke,
        null,
        -> null
    }

private fun fallbackOf(paint: Paint?): Paint {
    val fallback =
        when (paint) {
            is Paint.Ref -> paint.fallback

            is Paint.Solid,
            Paint.None,
            Paint.CurrentColor,
            Paint.ContextFill,
            Paint.ContextStroke,
            null,
            -> null
        }
    return when (fallback) {
        is Paint.Solid,
        Paint.CurrentColor,
        -> fallback

        // a second reference is no fallback; projection paints nothing for it either
        is Paint.Ref,
        Paint.None,
        Paint.ContextFill,
        Paint.ContextStroke,
        null,
        -> Paint.None
    }
}
