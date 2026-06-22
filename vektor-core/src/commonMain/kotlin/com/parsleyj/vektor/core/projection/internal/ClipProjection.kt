package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.projection.ClipChild
import com.parsleyj.vektor.core.projection.ClipDefinition
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.SvgInitialValues
import com.parsleyj.vektor.core.style.resolved
import kotlinx.collections.immutable.toPersistentList

/**
 * The injected back-edge that breaks the projector↔clip recursion: lowers a
 * single clipPath child [node] (with the current cycle-guard [visited] set)
 * into a [Renderable] using the dispatcher's normal `project` walk, without
 * `ClipProjection` depending on `BasicShapesProjectGeometry`.
 *
 * The dispatcher passes `ClipChildLowering { n, v -> project(n, v) }` into
 * every [ClipProjection.resolve] call.
 */
internal fun interface ClipChildLowering {
    operator fun invoke(
        node: SvgNode,
        visited: Set<String>,
    ): Renderable?
}

/**
 * `clip-path` reference resolution. A stateless collaborator of
 * `BasicShapesProjectGeometry` (the projection-stage contract owner) that
 * depends only on the [SvgDocument] and the injected [ClipChildLowering] —
 * never on the class or the slot gate.
 */
internal object ClipProjection {
    /** Outcome of resolving an element's `clip-path` reference. */
    sealed interface ClipResolution {
        /** No clip applies (unset, `none`, or a lenient missing id). */
        data object None : ClipResolution

        /** Clip to [definition]. */
        data class Clipped(
            val definition: ClipDefinition,
        ) : ClipResolution

        /**
         * The clip region is empty (an empty `<clipPath>`): the element renders
         * NOTHING. (Reference cycles do NOT land here — they are leniently
         * ignored, per the resvg oracle.)
         */
        data object Hidden : ClipResolution
    }

    /**
     * Resolve [refId] against [doc]'s clipPath index into a [ClipResolution]
     * relative to the clipped element's geometry-only [targetBounds] (used by
     * OBJECT_BOUNDING_BOX units).
     *
     * Clip children are lowered through [lower] with [visited] extended by
     * [refId] (added BEFORE the children are lowered, so it guards the cycle):
     * a child's own `clip-path` lands on its PathLike.clip and becomes
     * [ClipChild.intersect] (its OBJECT_BOUNDING_BOX, if any, resolves against
     * the CHILD's bounds — the child is the referencing element). The
     * `<clipPath>` element's own `clip-path` chains as [ClipDefinition.intersect]
     * against [targetBounds].
     *
     * Lenient corners (both pinned by resvg's masking fixtures): a missing id
     * resolves to [ClipResolution.None], and a reference CYCLE is ignored at the
     * repeating edge (the [visited] set still guarantees termination).
     */
    fun resolve(
        doc: SvgDocument,
        refId: String?,
        targetBounds: Rect,
        visited: Set<String>,
        lower: ClipChildLowering,
    ): ClipResolution {
        if (refId == null) return ClipResolution.None
        // A cyclic reference is IGNORED (as if this clip-path were
        // absent), matching resvg's masking/clipPath/recursive* oracle —
        // NOT the spec's render-nothing error semantics.
        if (refId in visited) return ClipResolution.None
        // Resolve through the typed clipPath accessor; a reference to a
        // node that is not a <clipPath> (or a missing id) is
        // lenient-ignored as ClipResolution.None.
        val clipNode = doc.clipPathById(refId) ?: return ClipResolution.None
        val nextVisited = visited + refId
        val unitsCtm =
            when (clipNode.clipPathUnits) {
                ClipPathUnits.USER_SPACE_ON_USE -> {
                    Affine.identity()
                }

                ClipPathUnits.OBJECT_BOUNDING_BOX -> {
                    Affine.translate(targetBounds.x, targetBounds.y) *
                        Affine.scale(targetBounds.width, targetBounds.height)
                }
            }
        // The clipPath's transform applies in USER space, OUTSIDE the
        // units mapping (transform ∘ units ∘ childCtm) — pinned by the
        // transform-on-clipPath fixture, whose translate would otherwise
        // be read in bounding-box fractions.
        val baseCtm = clipNode.transform * unitsCtm
        val children = mutableListOf<ClipChild>()
        for (child in clipNode.children) {
            when (val lowered = lower(child, nextVisited)) {
                is PathLike -> {
                    children +=
                        ClipChild(
                            path = lowered.path,
                            ctm = baseCtm * lowered.ctm,
                            fillRule = clipRuleOf(child),
                            intersect = lowered.clip,
                        )
                }

                // Containers, images, and text are invalid inside
                // <clipPath> as we model it (children are restricted
                // to shapes) — skipped. A slot-matched clip child is
                // likewise ignored: a composable cannot contribute clip
                // geometry, so it lenient-drops like the others.
                is Container -> {
                    Unit
                }

                is ImageLike -> {
                    Unit
                }

                is TextLike -> {
                    Unit
                }

                is SlotMarker -> {
                    Unit
                }

                null -> {
                    Unit
                }
            }
        }
        if (children.isEmpty()) return ClipResolution.Hidden
        val ownIntersect =
            when (val r = resolve(doc, clipNode.style.clipPath, targetBounds, nextVisited, lower)) {
                ClipResolution.None -> null
                is ClipResolution.Clipped -> r.definition
                ClipResolution.Hidden -> return ClipResolution.Hidden
            }
        return ClipResolution.Clipped(ClipDefinition(children.toPersistentList(), ownIntersect))
    }

    /** The cascaded `clip-rule` of a clipPath child (initial: nonzero). */
    private fun clipRuleOf(node: SvgNode): FillRule =
        when (node) {
            is SvgStylable -> node.style.resolved().clipRule

            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> SvgInitialValues.CLIP_RULE
        }
}
