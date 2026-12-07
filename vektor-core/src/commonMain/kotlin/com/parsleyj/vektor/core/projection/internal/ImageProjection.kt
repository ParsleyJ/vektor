package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.ProjectionScope
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.core.style.resolved

/**
 * Geometry lowering for `<image>` into an [ImageLike] (#267, split from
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
    ): ImageLike? {
        val dst = imageDestRect(node, scope.onIssue) ?: return null
        val resolved = node.style.resolved()
        val clipPathDefinition =
            when (
                val clip =
                    ClipProjection.project(
                        scope,
                        node.style.clipPath,
                        dst,
                        fontSize = resolved.fontSize,
                    )
            ) {
                ClipProjection.ClipResolution.Hidden -> return null
                ClipProjection.ClipResolution.None -> null
                is ClipProjection.ClipResolution.Clipped -> clip.definition
            }
        // clip="rect(...)" on <image> only. clip on non-image viewport elements not yet implemented (tracked #183).
        val deprecatedClip = ClipProjection.projectDeprecatedClip(resolved.clip, dst, resolved.fontSize)
        val clipDefinition =
            when {
                clipPathDefinition != null && deprecatedClip != null -> {
                    appendIntersect(clipPathDefinition, deprecatedClip)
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
                    SvgIssue(Severity.Warning, "image not loaded; reserving bounds and painting nothing", null),
                )
            }

            is ImageRef.Resolved -> {
                Unit
            }
        }
        return ImageLike(
            nodeId = node.nodeId,
            ctm = pivotedCtm(node.style, node.transform, scope.rootViewBox),
            source = node.href,
            dst = dst,
            fit = node.preserveAspectRatio,
            opacity = resolved.opacity,
            clip = clipDefinition,
            visible = resolved.visibility == Visibility.Visible,
            imageRendering = resolved.imageRendering,
        )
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
    val intrinsic = intrinsicSize(node.href)
    // SVG2 default sizing: a single auto dimension derives from the
    // declared one through the intrinsic ASPECT RATIO; both auto →
    // the intrinsic size itself.
    val width = intrinsic?.let { derivedExtent(node.width, node.height, it.first, it.second) } ?: node.width
    val height = intrinsic?.let { derivedExtent(node.height, node.width, it.second, it.first) } ?: node.height
    if (width == null || height == null) {
        onIssue.report(
            SvgIssue(
                Severity.Warning,
                "image is not loaded and has auto dimensions; nothing to render",
                null,
            ),
        )
        return null
    }
    if (width <= 0f || height <= 0f) {
        return null
    }
    return Rect(node.x, node.y, width, height)
}

/**
 * The intrinsic pixel size of [href] as `width to height`, or `null` when the
 * source is unresolved or has no TRUE intrinsic size.
 *
 * Content without a true intrinsic size (an SVG payload whose root has no
 * absolute width/height, issue #184a) must not feed the auto-sizing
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
        base.copy(intersect = appendIntersect(existingIntersect, extra))
    }
}
