package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.model.MaskContentUnits
import com.parsleyj.vektor.document.model.MaskUnits
import com.parsleyj.vektor.document.model.SvgMask
import com.parsleyj.vektor.document.model.internal.domain.withTransform
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE
import com.parsleyj.vektor.scene.projection.MaskSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.document.projection.internal.domain.withFoldedOrigin
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.internal.domain.maskProp
import com.parsleyj.vektor.document.style.internal.domain.maskTypeProp
import kotlinx.collections.immutable.toPersistentList

/**
 * Resolves a `mask` reference to a [MaskResolution], computing the
 * region rect and content CTM relative to the masked element's bounding
 * box. Stateless; called once per masked node during projection.
 *
 * Mask children are projected with filters enabled — through
 * [ProjectionScope.lower] in [ProjectionMode.Rendered] — they contribute
 * full pixel coverage, not only silhouette geometry. Distinct from
 * [ClipProjection], which projects clip children with silhouette-only mode
 * ([ProjectionMode.ClipSilhouette]).
 */
internal object MaskProjection {
    /**
     * Outcome of resolving an element's `mask` property.
     *
     * Sealed → callers branch with an exhaustive `when` (no `else`).
     */
    internal sealed interface MaskResolution {
        /**
         * No mask applies — the element renders normally. Returned when
         * [Style.mask] is `null` or [MaskValue.None], when the ref id is
         * missing from the document, or when the cycle guard fires.
         */
        public data object None : MaskResolution

        /** Mask through [spec]; the element's output is modulated by the coverage map. */
        public data class Masked(
            /** The resolved mask spec carrying the lowered children, region, and coverage mode. */
            val spec: MaskSpec,
        ) : MaskResolution

        /**
         * The mask produces fully-transparent coverage — an empty `<mask>`
         * has no children, so every pixel is 0 coverage. The masked element
         * renders NOTHING (the container is pruned at projection time, not at
         * render time).
         */
        public data object Hidden : MaskResolution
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
     * the `<mask>`, they stand for `−10%` and `120%`, the same as if these were
     * written out (SVG 1.1 §14.4). [MaskUnits.OBJECT_BOUNDING_BOX] interprets
     * values as fractions of [targetBounds]; [MaskUnits.USER_SPACE_ON_USE] uses
     * absolute user-space values, whose `%` measures the viewport the `<mask>`
     * stands in (see [viewportAround]). In a document without a viewport,
     * [targetBounds] takes its place, and a `%` position counts from its corner.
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
     *   region lengths resolve against the real computed value.
     *   Defaults to the CSS `medium` 16 for callers with no font context.
     */
    internal fun project(
        scope: ProjectionScope,
        mask: MaskValue?,
        targetBounds: Rect,
        fontSize: Float = DEFAULT_FONT_SIZE,
    ): MaskResolution {
        val refId =
            when (mask) {
                null, MaskValue.None -> return MaskResolution.None
                is MaskValue.Ref -> mask.id
            }
        val visited = scope.visited
        if (refId in visited) {
            return MaskResolution.None
        }
        val maskNode = scope.doc.maskById(svgId = refId)
        if (maskNode == null) {
            scope.onIssue.reportMissing(property = maskProp, id = refId)
            return MaskResolution.None
        }
        val nextVisited = visited + refId
        val around = scope.ctx.viewportLookup.around(nodeId = maskNode.nodeId)
        val viewport =
            around?.let { size -> Rect(x = 0f, y = 0f, width = size.width, height = size.height) } ?: targetBounds
        val region =
            computeRegion(maskNode = maskNode, targetBounds = targetBounds, viewport = viewport, fontSize = fontSize)
        reportEmptyRegion(id = refId, region = region, bbox = targetBounds, onIssue = scope.onIssue)
        val contentCtm = computeContentCtm(maskContentUnits = maskNode.maskContentUnits, targetBounds = targetBounds)
        val renderables =
            lowerMaskChildren(
                maskNode = maskNode,
                nextVisited = nextVisited,
                contentCtm = contentCtm,
                scope = scope.inside(viewport = around),
            )
        if (renderables.isEmpty()) {
            return MaskResolution.Hidden
        }
        val maskType = maskNode.style.maskType ?: maskTypeProp.resolvedDefault
        val spec = MaskSpec(content = renderables.toPersistentList(), region = region, maskType = maskType)
        return MaskResolution.Masked(spec = spec)
    }

    /**
     * Compute the mask clipping region rect in user space. What percentages
     * measure, [targetBounds] or [viewport] depending on the units, is also what
     * the `−10%` and `120%` of absent dimensions are taken of.
     */
    private fun computeRegion(
        maskNode: SvgMask,
        targetBounds: Rect,
        viewport: Rect,
        fontSize: Float,
    ): Rect {
        val reference =
            when (maskNode.maskUnits) {
                MaskUnits.OBJECT_BOUNDING_BOX -> targetBounds
                MaskUnits.USER_SPACE_ON_USE -> viewport
            }
        val defaultX = reference.x - DEFAULT_REGION_OUTSET * reference.width
        val defaultY = reference.y - DEFAULT_REGION_OUTSET * reference.height
        val defaultW = DEFAULT_REGION_SIZE * reference.width
        val defaultH = DEFAULT_REGION_SIZE * reference.height
        return when (maskNode.maskUnits) {
            MaskUnits.OBJECT_BOUNDING_BOX -> {
                val rx =
                    resolveRegionLengthObb(
                        length = maskNode.x,
                        axisLength = targetBounds.width,
                        origin = targetBounds.x,
                        default = defaultX,
                        fontSize = fontSize,
                    )
                val ry =
                    resolveRegionLengthObb(
                        length = maskNode.y,
                        axisLength = targetBounds.height,
                        origin = targetBounds.y,
                        default = defaultY,
                        fontSize = fontSize,
                    )
                val rw =
                    resolveRegionSizeObb(
                        length = maskNode.width,
                        axisLength = targetBounds.width,
                        default = defaultW,
                        fontSize = fontSize,
                    )
                val rh =
                    resolveRegionSizeObb(
                        length = maskNode.height,
                        axisLength = targetBounds.height,
                        default = defaultH,
                        fontSize = fontSize,
                    )
                Rect(x = rx, y = ry, width = rw, height = rh)
            }

            MaskUnits.USER_SPACE_ON_USE -> {
                val rx =
                    resolveRegionLengthUser(
                        length = maskNode.x,
                        axisLength = viewport.width,
                        origin = viewport.x,
                        default = defaultX,
                        fontSize = fontSize,
                    )
                val ry =
                    resolveRegionLengthUser(
                        length = maskNode.y,
                        axisLength = viewport.height,
                        origin = viewport.y,
                        default = defaultY,
                        fontSize = fontSize,
                    )
                val rw =
                    resolveRegionSizeUser(
                        length = maskNode.width,
                        axisLength = viewport.width,
                        default = defaultW,
                        fontSize = fontSize,
                    )
                val rh =
                    resolveRegionSizeUser(
                        length = maskNode.height,
                        axisLength = viewport.height,
                        default = defaultH,
                        fontSize = fontSize,
                    )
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
        val resolved = length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
        return if (length.unit == LengthUnit.PERCENT) {
            origin + resolved
        } else {
            origin + resolved * axisLength
        }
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
        val resolved = length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
        return if (length.unit == LengthUnit.PERCENT) {
            resolved
        } else {
            resolved * axisLength
        }
    }

    /**
     * Resolve a region position [length] in user-space units. `%`
     * resolves against [axisLength], from [origin] on; absent → [default].
     */
    private fun resolveRegionLengthUser(
        length: Length?,
        axisLength: Float,
        origin: Float,
        default: Float,
        fontSize: Float,
    ): Float {
        length ?: return default
        val resolved = length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
        return if (length.unit == LengthUnit.PERCENT) {
            origin + resolved
        } else {
            resolved
        }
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
        return length.resolve(ctx = LengthContext(viewportRefLength = axisLength, fontSize = fontSize))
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
                Affine.translate(tx = targetBounds.x, ty = targetBounds.y) *
                    Affine.scale(sx = targetBounds.width, sy = targetBounds.height)
            }
        }

    /**
     * Project each child of [maskNode] through [scope]'s
     * [ProjectionScope.lower] in [ProjectionMode.Rendered], with [contentCtm]
     * pre-multiplied into the child's node-local transform. Children that
     * project to `null` (definitional, degenerate, invisible) are dropped.
     */
    private fun lowerMaskChildren(
        maskNode: SvgMask,
        nextVisited: Set<String>,
        contentCtm: Affine,
        scope: ProjectionScope,
    ): List<Renderable> =
        maskNode.children.mapNotNull { child ->
            val placed = child.withoutCopyGroup(viewport = scope.viewport).withFoldedOrigin(viewport = scope.viewport)
            scope.lower(
                node = placed.withTransform(transform = contentCtm * placed.transform),
                visited = nextVisited,
                mode = ProjectionMode.Rendered,
            )
        }
}
