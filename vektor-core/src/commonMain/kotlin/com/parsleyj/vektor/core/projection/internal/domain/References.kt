package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.Style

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

/** The vertices of the shapes at or below [node] that have markers, their own or, with [inheritsMarkers], those of a parent. */
internal fun markedVertices(
    node: SvgNode,
    inheritsMarkers: Boolean,
): Long =
    when (node) {
        is SvgContainer -> {
            val hasMarkers = inheritsMarkers || hasMarkers(node.style)
            node.children.sumOf { markedVertices(it, hasMarkers) }
        }

        is SvgGraphic -> {
            if (inheritsMarkers || hasMarkers(node.style)) {
                verticesOf(node).toLong()
            } else {
                0L
            }
        }

        is SvgUse,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        is SvgLinearGradient,
        is SvgRadialGradient,
        is SvgPattern,
        -> {
            0L
        }
    }

private fun hasMarkers(style: Style): Boolean =
    !style.markerStart.isNullOrEmpty() || !style.markerMid.isNullOrEmpty() || !style.markerEnd.isNullOrEmpty()

/**
 * What a drawn element refers to through its cascaded style, in the order it is
 * charged. Only a shape, with its [vertices], has paints and markers; those of a
 * text are its [paintReferences].
 */
internal fun Style.references(vertices: Int): List<Reference> =
    buildList {
        clipPathId(clipPath)?.let { add(Reference(ReferenceKind.CLIP_PATH, it)) }
        maskId(mask)?.let { add(Reference(ReferenceKind.MASK, it)) }
        filterId(filter)?.let { add(Reference(ReferenceKind.FILTER, it)) }
        if (vertices == 0) {
            serverId(viewportFill)?.let { add(Reference(ReferenceKind.VIEWPORT_FILL, it)) }
        } else {
            addAll(paintReferences())
            markerStart?.let {
                if (it.isNotEmpty()) {
                    add(Reference(ReferenceKind.MARKER_START, it))
                }
            }
            markerEnd?.let {
                if (it.isNotEmpty()) {
                    add(Reference(ReferenceKind.MARKER_END, it))
                }
            }
        }
        if (vertices > END_VERTICES) {
            markerMid?.let {
                if (it.isNotEmpty()) {
                    add(Reference(ReferenceKind.MARKER_MID, it, vertices - END_VERTICES))
                }
            }
        }
    }

/** This style as if the element did not refer to anything through [kind]; a paint becomes its fallback. */
internal fun Style.without(kind: ReferenceKind): Style =
    when (kind) {
        ReferenceKind.CLIP_PATH -> copy(clipPath = null)
        ReferenceKind.MASK -> copy(mask = null)
        ReferenceKind.FILTER -> copy(filter = null)
        ReferenceKind.FILL -> copy(fill = fallbackOf(fill))
        ReferenceKind.STROKE -> copy(stroke = fallbackOf(stroke))
        ReferenceKind.VIEWPORT_FILL -> copy(viewportFill = fallbackOf(viewportFill))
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
