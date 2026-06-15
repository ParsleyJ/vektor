package com.parsleyj.vektor.core.internal

import com.parsleyj.vektor.core.Affine
import com.parsleyj.vektor.core.ClipChild
import com.parsleyj.vektor.core.ClipDefinition
import com.parsleyj.vektor.core.ClipPathUnits
import com.parsleyj.vektor.core.Container
import com.parsleyj.vektor.core.FillRule
import com.parsleyj.vektor.core.ImageLike
import com.parsleyj.vektor.core.PathLike
import com.parsleyj.vektor.core.Rect
import com.parsleyj.vektor.core.Renderable
import com.parsleyj.vektor.core.SlotMarker
import com.parsleyj.vektor.core.SvgCircle
import com.parsleyj.vektor.core.SvgClipPath
import com.parsleyj.vektor.core.SvgDefs
import com.parsleyj.vektor.core.SvgDesc
import com.parsleyj.vektor.core.SvgDocument
import com.parsleyj.vektor.core.SvgEllipse
import com.parsleyj.vektor.core.SvgG
import com.parsleyj.vektor.core.SvgImage
import com.parsleyj.vektor.core.SvgInitialValues
import com.parsleyj.vektor.core.SvgLine
import com.parsleyj.vektor.core.SvgLinearGradient
import com.parsleyj.vektor.core.SvgMetadata
import com.parsleyj.vektor.core.SvgNode
import com.parsleyj.vektor.core.SvgPath
import com.parsleyj.vektor.core.SvgPolygon
import com.parsleyj.vektor.core.SvgPolyline
import com.parsleyj.vektor.core.SvgRadialGradient
import com.parsleyj.vektor.core.SvgRect
import com.parsleyj.vektor.core.SvgStylable
import com.parsleyj.vektor.core.SvgSvg
import com.parsleyj.vektor.core.SvgSymbol
import com.parsleyj.vektor.core.SvgText
import com.parsleyj.vektor.core.SvgTitle
import com.parsleyj.vektor.core.SvgUse
import com.parsleyj.vektor.core.TextLike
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
        // Resolve through the document-wide id index; a reference to a
        // node that is not a <clipPath> is lenient-ignored like a
        // missing id.
        val clipNode =
            when (val target = doc.elementsById[refId]) {
                is SvgClipPath -> target

                null,
                is SvgSvg,
                is SvgG,
                is SvgDefs,
                is SvgSymbol,
                is SvgUse,
                is SvgCircle,
                is SvgRect,
                is SvgEllipse,
                is SvgLine,
                is SvgPolygon,
                is SvgPolyline,
                is SvgPath,
                is SvgImage,
                is SvgText,
                is SvgTitle,
                is SvgDesc,
                is SvgMetadata,
                is SvgLinearGradient,
                is SvgRadialGradient,
                -> return ClipResolution.None
            }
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
            is SvgStylable -> node.style.clipRule ?: SvgInitialValues.CLIP_RULE

            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> SvgInitialValues.CLIP_RULE
        }
}
