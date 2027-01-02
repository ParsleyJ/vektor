package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.scene.projection.ClipDefinition
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.document.projection.internal.domain.pivotedCtm
import com.parsleyj.vektor.document.style.Visibility
import com.parsleyj.vektor.document.style.internal.domain.resolved

/**
 * Geometry lowering for `<image>` into an [ImageLike] (split from
 * `ProjectGeometry.kt`).
 *
 * A stateless collaborator of `BasicShapesProjectGeometry`, sibling to
 * [ShapeProjection]. It does NOT go through that object's `pathLike`
 * assembler: an `<image>` has no path, no paint servers and no stroke
 * outset — its bounds come from the declared or intrinsic size, and it is
 * the one element that still honours the deprecated `clip` property.
 */
internal object ImageProjection {
    /**
     * Project an `<image>` to an [ImageLike]. The destination rect
     * comes from the declared x/y/width/height; `auto` (null)
     * dimensions fall back to the resolved image's intrinsic size.
     * Lenient corners, all reported through the sink:
     * - unresolved source with usable dims → [ImageLike] emitted with
     *   the [ImageRef.Unresolved] source (bounds reserved, renderer
     *   paints nothing);
     * - unresolved source with `auto` dims → nothing (no size to
     *   reserve);
     * - non-positive dims → nothing (spec error semantics, silent
     *   like the shape guards).
     */
    internal fun image(
        node: SvgImage,
        scope: ProjectionScope,
    ): ProjectedLeaf<ImageLike>? {
        val dst = imageDestRect(node = node, onIssue = scope.onIssue) ?: return null
        val resolved = node.style.resolved()
        val clip =
            ClipProjection.project(
                scope = scope,
                clipPath = node.style.clipPath,
                targetBounds = dst,
                fontSize = resolved.fontSize,
            )
        if (clip == ClipProjection.ClipResolution.Hidden) {
            return null
        }
        val clipPathDefinition = clip.definition
        // clip="rect(...)" on <image> only. clip on non-image viewport elements not yet implemented.
        val deprecatedClip =
            ClipProjection.projectDeprecatedClip(
                clip = resolved.clip,
                refBounds = dst,
                fontSize = resolved.fontSize,
            )
        val clipDefinition =
            when {
                clipPathDefinition != null && deprecatedClip != null -> {
                    appendIntersect(base = clipPathDefinition, extra = deprecatedClip)
                }

                clipPathDefinition != null -> {
                    clipPathDefinition
                }

                else -> {
                    deprecatedClip
                }
            }
        when (node.href) {
            is ImageRef.Unresolved -> {
                scope.onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "image not loaded; reserving bounds and painting nothing",
                            source = null,
                        ),
                )
            }

            is ImageRef.Resolved -> {
                Unit
            }
        }
        val image =
            ImageLike(
                nodeId = node.nodeId,
                ctm = pivotedCtm(style = node.style, nodeTransform = node.transform, viewport = scope.viewport),
                source = node.href,
                dst = dst,
                fit = node.preserveAspectRatio,
                opacity = resolved.opacity,
                clip = clipDefinition,
                visible = resolved.visibility == Visibility.Visible,
                imageRendering = resolved.imageRendering,
            )
        return ProjectedLeaf(node = image, clipMask = clip.mask)
    }
}

/**
 * Derive the destination rect of an `<image>` from its declared
 * x/y/width/height, filling `auto` (null) dimensions from the resolved
 * image's intrinsic size (SVG2 default sizing).
 *
 * Returns `null` — nothing to render — when the size cannot be established:
 * - `auto` dimensions over a source that has no usable intrinsic size, which
 *   reports a Warning through [onIssue] (the caller has no bounds to reserve), or
 * - a non-positive extent (spec error semantics, silent like the shape guards).
 *
 * A file-level `private fun` (not a local fun) per house rules.
 */
private fun imageDestRect(
    node: SvgImage,
    onIssue: IssueSink,
): Rect? {
    val intrinsic = intrinsicSize(href = node.href)
    // SVG2 default sizing: a single auto dimension derives from the
    // declared one through the intrinsic ASPECT RATIO; both auto →
    // the intrinsic size itself.
    val width =
        intrinsic?.let {
            derivedExtent(
                declared = node.width,
                otherDeclared = node.height,
                intrinsicSelf = it.first,
                intrinsicOther = it.second,
            )
        }
            ?: node.width
    val height =
        intrinsic?.let {
            derivedExtent(
                declared = node.height,
                otherDeclared = node.width,
                intrinsicSelf = it.second,
                intrinsicOther = it.first,
            )
        }
            ?: node.height
    if (width == null || height == null) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "image is not loaded and has auto dimensions; nothing to render",
                    source = null,
                ),
        )
        return null
    }
    if (width <= 0f || height <= 0f) {
        return null
    }
    return Rect(x = node.x, y = node.y, width = width, height = height)
}

/**
 * The intrinsic pixel size of [href] as `width to height`, or `null` when the
 * source is unresolved or has no TRUE intrinsic size.
 *
 * Content without a true intrinsic size (an SVG payload whose root has no
 * absolute width/height) must not feed the auto-sizing
 * derivation — resvg renders nothing for an auto-sized `<image>` over such
 * content.
 */
private fun intrinsicSize(href: ImageRef): Pair<Float, Float>? =
    when (href) {
        is ImageRef.Resolved -> {
            if (href.hasIntrinsicSize) {
                href.width.toFloat() to href.height.toFloat()
            } else {
                null
            }
        }

        is ImageRef.Unresolved -> {
            null
        }
    }

/**
 * Resolve one axis of an `<image>`'s destination size against a known
 * intrinsic size: the [declared] length when present, otherwise
 * [otherDeclared] scaled through the intrinsic aspect ratio
 * ([intrinsicSelf] / [intrinsicOther]), otherwise [intrinsicSelf] itself.
 *
 * A zero or negative [intrinsicOther] makes the ratio meaningless, so the
 * intrinsic extent is used unscaled rather than dividing by zero.
 */
private fun derivedExtent(
    declared: Float?,
    otherDeclared: Float?,
    intrinsicSelf: Float,
    intrinsicOther: Float,
): Float =
    declared
        ?: otherDeclared?.let { other ->
            if (intrinsicOther > 0f) {
                other * intrinsicSelf / intrinsicOther
            } else {
                intrinsicSelf
            }
        }
        ?: intrinsicSelf

/**
 * Append [extra] to the tail of [base]'s `intersect` chain, rebuilding
 * each [ClipDefinition] link via `copy` (the type is immutable).
 *
 * The tail is the innermost [ClipDefinition] whose `intersect` is `null`.
 * Preserves every existing link in the chain so that a `<clipPath>` that
 * itself carries a `clip-path` (its `ownIntersect`) is not overwritten.
 */
private fun appendIntersect(
    base: ClipDefinition,
    extra: ClipDefinition,
): ClipDefinition {
    val existingIntersect = base.intersect
    return if (existingIntersect == null) {
        base.copy(intersect = extra)
    } else {
        base.copy(intersect = appendIntersect(base = existingIntersect, extra = extra))
    }
}
