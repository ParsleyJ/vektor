package com.parsleyj.vektor.scene.projection

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.path.PathData
import com.parsleyj.vektor.document.style.FillRule
import kotlinx.collections.immutable.ImmutableList

// Clip and mask coverage (split from Renderable.kt): the resolved
// `clip-path` region and `mask` sub-tree a PathLike or Container carries.

/**
 * A resolved `<mask>` reference attached to a masked [Container]: the
 * LOWERED mask sub-tree plus the metadata the renderer needs to turn it
 * into per-pixel coverage.
 *
 * [content] is the mask's children already projected to [Renderable]s
 * (the renderer draws them into an offscreen layer to obtain coverage).
 * [region] is the mask clipping rectangle in the MASKED element's local
 * coordinate space (content outside it contributes no coverage). A glyph clip
 * has an unbounded region: its x and y are negative infinity, and its width and
 * height are positive infinity; render it within the current canvas clip.
 * [maskType] selects luminance (the default) vs alpha as the channel that
 * becomes coverage.
 *
 * Distinct from [ClipDefinition], which carries a hard 1-bit clip region;
 * a mask is a soft (anti-aliased, partial) coverage map.
 */
public data class MaskSpec(
    /** The lowered mask sub-tree — the renderables that paint the coverage map. */
    val content: ImmutableList<Renderable>,
    /** The mask clipping rect in masked-element-local space. */
    val region: Rect,
    /** Whether coverage comes from luminance (default) or alpha. */
    val maskType: MaskType,
)

/**
 * A resolved clip region attached to a [PathLike] or [Container]:
 * the UNION of [children]'s fill regions, optionally INTERSECTED with
 * [intersect] (a `clip-path` on the `<clipPath>` element itself —
 * chaining). The renderer materializes it with path booleans and
 * clips the node's drawing to it.
 */
public data class ClipDefinition(
    val children: ImmutableList<ClipChild>,
    val intersect: ClipDefinition? = null,
)

/**
 * One `<clipPath>` child's contribution to a [ClipDefinition]:
 * [path] in the child's local space, [ctm] mapping it into the
 * CLIPPED element's local space (clipPathUnits and the clipPath's own
 * transform are already composed in), the cascaded `clip-rule` as
 * [fillRule], and the child's own chained clip as [intersect].
 */
public data class ClipChild(
    val path: PathData,
    val ctm: Affine,
    val fillRule: FillRule,
    val intersect: ClipDefinition? = null,
)
