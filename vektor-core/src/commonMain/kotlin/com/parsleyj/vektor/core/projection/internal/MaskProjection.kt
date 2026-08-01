package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.MaskContentUnits
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgMask
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.withTransform
import com.parsleyj.vektor.core.projection.MaskSpec
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.style.MaskValue
import kotlinx.collections.immutable.toPersistentList

/**
 * Dependency-injection seam that lowers one `<mask>` child [node] (with
 * the current cycle-guard [visited] set) into a [Renderable], breaking
 * the recursion between [MaskProjection] and the main projection
 * dispatcher without a hard dependency between them.
 *
 * Mask children are projected with filters enabled — they contribute
 * full pixel coverage, not only silhouette geometry. Distinct from
 * [ClipChildLowering], which projects clip children with
 * silhouette-only mode (`ProjectionMode.ClipSilhouette`).
 */
internal fun interface MaskChildLowering {
    operator fun invoke(
        node: SvgNode,
        visited: Set<String>,
    ): Renderable?
}

/**
 * Resolves a `mask` reference to a [MaskResolution], computing the
 * region rect and content CTM relative to the masked element's bounding
 * box. Stateless; called once per masked node during projection.
 *
 * The projection dispatcher passes the injected [MaskChildLowering]
 * callback into every [resolve] call, so this object never depends
 * directly on the dispatcher. Mirrors [ClipProjection].
 */
internal object MaskProjection {
    /**
     * Outcome of resolving an element's `mask` property.
     *
     * Sealed → callers branch with an exhaustive `when` (no `else`).
     */
    sealed interface MaskResolution {
        /**
         * No mask applies — the element renders normally. Returned when
         * [Style.mask] is `null` or [MaskValue.None], when the ref id is
         * missing from the document, or when the cycle guard fires.
         */
        data object None : MaskResolution

        /** Mask through [spec]; the element's output is modulated by the coverage map. */
        data class Masked(
            /** The resolved mask spec carrying the lowered children, region, and coverage mode. */
            val spec: MaskSpec,
        ) : MaskResolution

        /**
         * The mask produces fully-transparent coverage — an empty `<mask>`
         * has no children, so every pixel is 0 coverage. The masked element
         * renders NOTHING (the container is pruned at projection time, not at
         * render time).
         */
        data object Hidden : MaskResolution
    }

    /**
     * Resolve [mask] against [doc] into a [MaskResolution] relative to the
     * masked element's geometry-only bounding box [targetBounds].
     *
     * Resolution sequence:
     * - `null` / [MaskValue.None] → [MaskResolution.None].
     * - [MaskValue.Ref] whose id is already in [visited] →
     *   [MaskResolution.None] (cycle guard, lenient, matches resvg oracle).
     * - [MaskValue.Ref] with an id not found in [doc] →
     *   [MaskResolution.None] (lenient; no issue emitted).
     * - [MaskValue.Ref] resolved to a `<mask>` with no children →
     *   [MaskResolution.Hidden].
     * - [MaskValue.Ref] with ≥1 lowered children →
     *   [MaskResolution.Masked].
     *
     * **Region computation:** when `x`/`y`/`width`/`height` are absent on
     * the `<mask>`, the SVG default `−10%..120%` outset of [targetBounds]
     * is used for BOTH [MaskUnits] modes (matching the resvg oracle). When
     * present, [MaskUnits.OBJECT_BOUNDING_BOX] interprets values as
     * fractions of the bbox; [MaskUnits.USER_SPACE_ON_USE] uses absolute
     * user-space values (`%` resolves against the bbox axis length).
     *
     * **Content CTM:** when `maskContentUnits=objectBoundingBox`, a
     * `translate(bx,by)·scale(bw,bh)` CTM is composed into each child's
     * node-local transform before [lower] is called. The `<mask>`
     * element's own `transform` attribute is IGNORED per SVG spec and
     * the resvg oracle.
     *
     * **Cycle guard:** [visited] is extended with the resolved ref id
     * before lowering children; any nested `mask` reference back to an
     * id already in [visited] resolves to [MaskResolution.None] (lenient).
     *
     * @param doc Document whose mask index ([SvgDocument.maskById]) is consulted.
     * @param mask The authored mask value from [Style.mask].
     * @param targetBounds Geometry-only bounding box of the masked element
     *   (in its local coordinate space), used for OBB unit resolution.
     * @param visited Cycle-guard set of SVG string ids on the current
     *   reference-resolution chain.
     * @param lower Callback that projects one mask child into a [Renderable].
     * @param fontSize The masked element's cascaded font-size, so `em`/`ex`
     *   region lengths resolve against the real computed value (issue #234).
     *   Defaults to the CSS `medium` 16 for callers with no font context.
     */
    fun resolve(
        doc: SvgDocument,
        mask: MaskValue?,
        targetBounds: Rect,
        visited: Set<String>,
        lower: MaskChildLowering,
        fontSize: Float = 16f,
    ): MaskResolution {
        val refId =
            when (mask) {
                null, MaskValue.None -> return MaskResolution.None
                is MaskValue.Ref -> mask.id
            }
        if (refId in visited) return MaskResolution.None
        val maskNode = doc.maskById(refId) ?: return MaskResolution.None
        val nextVisited = visited + refId
        val region = computeRegion(maskNode, targetBounds, fontSize)
        val contentCtm = computeContentCtm(maskNode.maskContentUnits, targetBounds)
        val renderables = lowerMaskChildren(maskNode, nextVisited, contentCtm, lower)
        if (renderables.isEmpty()) return MaskResolution.Hidden
        val maskType = maskNode.style.maskType ?: MaskType.LUMINANCE
        val spec = MaskSpec(content = renderables.toPersistentList(), region = region, maskType = maskType)
        return MaskResolution.Masked(spec)
    }

    /**
     * Compute the mask clipping region rect in user space. Absent dimensions
     * fall back to the `−10%..120%` outset for BOTH unit modes (per resvg).
     */
    private fun computeRegion(
        maskNode: SvgMask,
        targetBounds: Rect,
        fontSize: Float,
    ): Rect {
        val defaultX = targetBounds.x - 0.1f * targetBounds.width
        val defaultY = targetBounds.y - 0.1f * targetBounds.height
        val defaultW = 1.2f * targetBounds.width
        val defaultH = 1.2f * targetBounds.height
        return when (maskNode.maskUnits) {
            MaskUnits.OBJECT_BOUNDING_BOX -> {
                val rx = resolveRegionLengthObb(maskNode.x, targetBounds.width, targetBounds.x, defaultX, fontSize)
                val ry = resolveRegionLengthObb(maskNode.y, targetBounds.height, targetBounds.y, defaultY, fontSize)
                val rw = resolveRegionSizeObb(maskNode.width, targetBounds.width, defaultW, fontSize)
                val rh = resolveRegionSizeObb(maskNode.height, targetBounds.height, defaultH, fontSize)
                Rect(x = rx, y = ry, width = rw, height = rh)
            }

            MaskUnits.USER_SPACE_ON_USE -> {
                val rx = resolveRegionLengthUser(maskNode.x, targetBounds.width, defaultX, fontSize)
                val ry = resolveRegionLengthUser(maskNode.y, targetBounds.height, defaultY, fontSize)
                val rw = resolveRegionSizeUser(maskNode.width, targetBounds.width, defaultW, fontSize)
                val rh = resolveRegionSizeUser(maskNode.height, targetBounds.height, defaultH, fontSize)
                Rect(x = rx, y = ry, width = rw, height = rh)
            }
        }
    }

    /**
     * Resolve a region position [length] in OBB units. A fraction of
     * [axisLength] offset from the bbox [origin]; absent → [default].
     */
    private fun resolveRegionLengthObb(
        length: Length?,
        axisLength: Float,
        origin: Float,
        default: Float,
        fontSize: Float,
    ): Float {
        length ?: return default
        val resolved = length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
        return if (length.unit == LengthUnit.PERCENT) origin + resolved else origin + resolved * axisLength
    }

    /**
     * Resolve a region size [length] in OBB units. A fraction of
     * [axisLength]; absent → [default].
     */
    private fun resolveRegionSizeObb(
        length: Length?,
        axisLength: Float,
        default: Float,
        fontSize: Float,
    ): Float {
        length ?: return default
        val resolved = length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
        return if (length.unit == LengthUnit.PERCENT) resolved else resolved * axisLength
    }

    /**
     * Resolve a region position [length] in user-space units. `%`
     * resolves against [axisLength]; absent → [default].
     */
    private fun resolveRegionLengthUser(
        length: Length?,
        axisLength: Float,
        default: Float,
        fontSize: Float,
    ): Float {
        length ?: return default
        return length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
    }

    /**
     * Resolve a region size [length] in user-space units. `%` resolves
     * against [axisLength]; absent → [default].
     */
    private fun resolveRegionSizeUser(
        length: Length?,
        axisLength: Float,
        default: Float,
        fontSize: Float,
    ): Float {
        length ?: return default
        return length.resolve(LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
    }

    /**
     * Compute the CTM to pre-multiply into each mask child's node-local
     * transform. [MaskContentUnits.OBJECT_BOUNDING_BOX] →
     * `translate(bx,by)·scale(bw,bh)` (maps child `(0,0)...(1,1)` to the
     * masked element's bbox); [MaskContentUnits.USER_SPACE_ON_USE] →
     * identity. The mask element's own `transform` attribute is IGNORED
     * per SVG spec and resvg oracle.
     */
    private fun computeContentCtm(
        maskContentUnits: MaskContentUnits,
        targetBounds: Rect,
    ): Affine =
        when (maskContentUnits) {
            MaskContentUnits.USER_SPACE_ON_USE -> {
                Affine.identity()
            }

            MaskContentUnits.OBJECT_BOUNDING_BOX -> {
                Affine.translate(targetBounds.x, targetBounds.y) *
                    Affine.scale(targetBounds.width, targetBounds.height)
            }
        }

    /**
     * Project each child of [maskNode] through [lower], with [contentCtm]
     * pre-multiplied into the child's node-local transform. Children that
     * project to `null` (definitional, degenerate, invisible) are dropped.
     */
    private fun lowerMaskChildren(
        maskNode: SvgMask,
        nextVisited: Set<String>,
        contentCtm: Affine,
        lower: MaskChildLowering,
    ): List<Renderable> =
        maskNode.children.mapNotNull { child ->
            lower(child.withTransform(contentCtm * child.transform), nextVisited)
        }
}
