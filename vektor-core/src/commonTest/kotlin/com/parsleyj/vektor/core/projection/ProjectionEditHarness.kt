package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.RootFitToCanvas
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.testsupport.node
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/*
 * Shared harness for the edit-then-re-project tests
 * (StrokeEditProjectionTest, VisibilityEditProjectionTest,
 * CtmEditProjectionTest, RootViewBoxEditProjectionTest, and the pipeline
 * parity probe in StageOrderContractTest).
 *
 * Every case warms one BasicShapesProjectGeometry(cache) over
 * InliningExpandUses and InheritingCascadeStyle, edits through the public
 * `set`, re-projects with the same cache, and compares against a
 * ProjectionCache(maxEntries = 0) projection of the edited document: the
 * stale-geometry check.
 */

/** SVG id of the leaf whose projection an edit is expected to change. */
internal const val EDITED_ID: String = "edited"

/** SVG id of a root-level shape no edit touches. */
internal const val SIBLING_ID: String = "sibling"

/** SVG id of the group that holds the edited leaf, when there is one. */
internal const val GROUP_ID: String = "group"

/** SVG id of a shape inside [GROUP_ID] that no edit touches. */
internal const val INNER_ID: String = "inner"

/** Misses after a root-level leaf edit: the root `<svg>` and the leaf. */
internal const val ROOT_AND_LEAF: Int = 2

/** Misses after an edit on a leaf inside one group: root, group, leaf. */
internal const val ROOT_GROUP_AND_LEAF: Int = 3

/** Misses after an edit that restyles a two-child group: root, group, both children. */
internal const val ROOT_GROUP_AND_TWO_CHILDREN: Int = 4

/** One document edit, projected under [viewport] before and after. */
internal class ProjectionEdit(
    val before: SvgDocument,
    val after: SvgDocument,
    val viewport: Rect? = null,
) {
    /** The [NodeId] of the node carrying SVG id [svgId]; edits keep node ids. */
    fun nodeId(svgId: String): NodeId = after.node(svgId = svgId).nodeId
}

/** The three projections of a [ProjectionEdit] and the cache misses of the re-projection. */
internal class EditedProjection(
    val before: List<Renderable>,
    val after: List<Renderable>,
    val reference: List<Renderable>,
    val missesAfterEdit: Int,
) {
    fun before(nodeId: NodeId): Renderable? = findRenderable(tree = before, nodeId = nodeId)

    fun after(nodeId: NodeId): Renderable? = findRenderable(tree = after, nodeId = nodeId)

    fun reference(nodeId: NodeId): Renderable? = findRenderable(tree = reference, nodeId = nodeId)
}

/** Warm a fresh cache on [ProjectionEdit.before], then re-project [ProjectionEdit.after] with it. */
internal fun projectEdit(edit: ProjectionEdit): EditedProjection {
    val cache = ProjectionCache()
    val before = projectThrough(cache = cache, doc = edit.before, viewport = edit.viewport)
    cache.resetMisses()
    val after = projectThrough(cache = cache, doc = edit.after, viewport = edit.viewport)
    return EditedProjection(
        before = before,
        after = after,
        reference = projectThrough(cache = ProjectionCache(maxEntries = 0), doc = edit.after, viewport = edit.viewport),
        missesAfterEdit = cache.misses,
    )
}

/**
 * Run [edit] and assert the incremental contract: the re-projection equals
 * the no-memo reference, the [EDITED_ID] leaf changed, every [reusedIds]
 * renderable is the pre-edit instance, and the misses stay within [spineDepth].
 */
internal fun assertIncrementalEdit(
    edit: ProjectionEdit,
    spineDepth: Int,
    reusedIds: List<String>,
): EditedProjection {
    val projection = projectEdit(edit = edit)
    assertEquals(
        expected = projection.reference,
        actual = projection.after,
        message = "cached re-projection after the edit must equal the no-memo reference",
    )
    val edited = edit.nodeId(svgId = EDITED_ID)
    assertNotEquals(
        illegal = projection.before(nodeId = edited),
        actual = projection.after(nodeId = edited),
        message = "the edited leaf must re-project to a new value",
    )
    for (svgId in reusedIds) {
        val reused = edit.nodeId(svgId = svgId)
        val previous =
            projection.before(nodeId = reused).let {
                assertNotNull(actual = it, message = "\"$svgId\" missing before the edit")
            }
        assertSame(
            expected = previous,
            actual = projection.after(nodeId = reused),
            message = "\"$svgId\" is untouched and must be the pre-edit instance",
        )
    }
    assertTrue(
        actual = projection.missesAfterEdit <= spineDepth,
        message = "misses ${projection.missesAfterEdit} exceed the spine depth $spineDepth",
    )
    return projection
}

/** Replace the style of the node carrying SVG id [svgId] with [restyled] of its current one. */
internal fun SvgDocument.restyle(
    svgId: String,
    restyled: (Style) -> Style,
): SvgDocument =
    set(svgId = svgId, attr = Attributes.Style, value = restyled(get(svgId = svgId, attr = Attributes.Style)))

/** The cache-backed pipeline every edit case runs through, built by constructor. */
internal fun projectThrough(
    cache: ProjectionCache,
    doc: SvgDocument,
    viewport: Rect?,
): List<Renderable> =
    VektorPipeline(
        expandUses = InliningExpandUses(),
        cascadeStyle = InheritingCascadeStyle(),
        projectGeometry = BasicShapesProjectGeometry(cache = cache),
        fitToCanvas = RootFitToCanvas(),
    ).renderTree(document = doc, viewport = viewport)

/** Every edit-then-re-project case, for the pipeline parity probe. */
internal fun allProjectionEdits(): List<ProjectionEdit> = strokeEdits() + visibilityEdits() + ctmEdits()

/** The first renderable in [tree], depth-first, whose node id is [nodeId]. */
internal fun findRenderable(
    tree: List<Renderable>,
    nodeId: NodeId,
): Renderable? {
    for (renderable in tree) {
        if (renderable.nodeId == nodeId) {
            return renderable
        }
        val nested: Renderable? =
            when (renderable) {
                is Container -> findRenderable(tree = renderable.children, nodeId = nodeId)

                is PathLike,
                is ImageLike,
                is TextLike,
                is SlotMarker,
                -> null
            }
        if (nested != null) {
            return nested
        }
    }
    return null
}
