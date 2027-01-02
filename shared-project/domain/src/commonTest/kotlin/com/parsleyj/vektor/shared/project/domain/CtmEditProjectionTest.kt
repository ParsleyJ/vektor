package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * Transform edits through the projection memo.
 *
 * A child's own `transform` is part of its cache key, so editing it misses
 * on the spine. Editing only a parent's `transform` leaves the child
 * value-equal, yet two projection inputs depend on the parent CTM: the
 * non-scaling stroke width and the `Cell`-bucket cull test. The other tests
 * edit only the parent and pin that the unchanged descendant re-projects
 * exactly as the no-memo reference does, including when the non-scaling
 * stroke sits in `<mask>` content reached by reference.
 */
class CtmEditProjectionTest {
    @Test
    fun `a child transform edit sets its local ctm and reuses its siblings`() {
        val edit = childTransformEdit()
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_LEAF,
                reusedIds = listOf(INNER_ID, SIBLING_ID),
            )
        val leaf =
            projection.after(nodeId = edit.nodeId(svgId = EDITED_ID)).let {
                assertNotNull(actual = it, message = "the edited leaf must project")
            }
        assertEquals(
            expected = childShift,
            actual = leaf.ctm,
            message = "a renderable's ctm is node-local: the child's own new transform",
        )
    }

    @Test
    fun `a parent scale edit re-derives the non-scaling stroke of an unchanged child`() {
        assertUnchangedChildMatchesReference(edit = nonScalingStrokeParentEdit())
    }

    @Test
    fun `a parent scale edit re-derives a non-scaling stroke inside a referenced mask`() {
        assertUnchangedChildMatchesReference(edit = nonScalingMaskParentEdit())
    }

    @Test
    fun `a parent transform edit that moves an unchanged child into the bucket projects it`() {
        assertUnchangedChildMatchesReference(
            edit = parentMovesChildEdit(childCx = OFF_BUCKET_CX, parentShift = intoBucket),
        )
    }

    @Test
    fun `a parent transform edit that moves an unchanged child out of the bucket culls it`() {
        assertUnchangedChildMatchesReference(
            edit = parentMovesChildEdit(childCx = IN_BUCKET_CX, parentShift = outOfBucket),
        )
    }
}

/** A child centre outside the `[0,100)` bucket that `viewport` quantises to. */
private const val OFF_BUCKET_CX: Float = 150f

/** A child centre inside the `[0,100)` bucket. */
private const val IN_BUCKET_CX: Float = 50f

/** The non-scaling stroke width; under a 2× parent scale it projects as half this. */
private const val NON_SCALING_WIDTH: Float = 4f

private const val PARENT_SCALE: Float = 2f

private const val MASK_ID: String = "nonScalingMask"

private val childShift: Affine = Affine.translate(tx = 10f, ty = 0f)

private val intoBucket: Affine = Affine.translate(tx = -100f, ty = 0f)

private val outOfBucket: Affine = Affine.translate(tx = 100f, ty = 0f)

/** Quantises to the bucket `[0,100)×[0,100)`. */
private val viewport: Rect = Rect(x = 0f, y = 0f, width = 80f, height = 100f)

/** The transform edits of this file, for the pipeline parity probe. */
internal fun ctmEdits(): List<ProjectionEdit> =
    listOf(
        childTransformEdit(),
        nonScalingStrokeParentEdit(),
        nonScalingMaskParentEdit(),
        parentMovesChildEdit(childCx = OFF_BUCKET_CX, parentShift = intoBucket),
        parentMovesChildEdit(childCx = IN_BUCKET_CX, parentShift = outOfBucket),
    )

private fun childTransformEdit(): ProjectionEdit {
    val doc =
        svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            g(id = GROUP_ID) {
                circle(cx = 20f, cy = 50f, r = 5f, id = EDITED_ID)
                circle(cx = 60f, cy = 50f, r = 5f, id = INNER_ID)
            }
            circle(cx = 80f, cy = 50f, r = 5f, id = SIBLING_ID)
        }
    return ProjectionEdit(
        before = doc,
        after = doc.set(svgId = EDITED_ID, attr = Attributes.Transform, value = childShift),
    )
}

private fun nonScalingStrokeParentEdit(): ProjectionEdit {
    val stroke =
        Style(
            stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            strokeWidth = NON_SCALING_WIDTH,
            vectorEffect = VectorEffect.NonScalingStroke,
        )
    val doc =
        svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            g(id = GROUP_ID) {
                circle(cx = 20f, cy = 20f, r = 5f, style = stroke, id = EDITED_ID)
            }
        }
    return ProjectionEdit(
        before = doc,
        after =
            doc.set(
                svgId = GROUP_ID,
                attr = Attributes.Transform,
                value = Affine.scale(sx = PARENT_SCALE, sy = PARENT_SCALE),
            ),
    )
}

/**
 * A plainly stroked circle under a group references a `<mask>` whose child
 * has a non-scaling stroke; only the group's scale changes. The circle's own
 * subtree holds no non-scaling stroke, so a per-subtree check would miss it.
 * A `<mask>`, not a `<marker>`: marker instances get fresh node ids on every
 * projection, so they never equal the no-memo reference.
 */
private fun nonScalingMaskParentEdit(): ProjectionEdit {
    val nonScaling =
        Style(
            stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            strokeWidth = NON_SCALING_WIDTH,
            vectorEffect = VectorEffect.NonScalingStroke,
        )
    val mask =
        Build.mask(
            children = persistentListOf(Build.circle(cx = 20f, cy = 20f, r = 5f, style = nonScaling)),
            id = MASK_ID,
        )
    val plainStroke =
        Style(
            stroke = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f)),
            mask = MaskValue.Ref(id = MASK_ID),
        )
    val masked = Build.circle(cx = 20f, cy = 20f, r = 5f, style = plainStroke, id = EDITED_ID)
    val group = Build.g(children = persistentListOf(masked), id = GROUP_ID)
    val doc =
        Build.document(
            root =
                Build.svg(
                    viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                    children = persistentListOf(mask, group),
                ),
        )
    return ProjectionEdit(
        before = doc,
        after =
            doc.set(
                svgId = GROUP_ID,
                attr = Attributes.Transform,
                value = Affine.scale(sx = PARENT_SCALE, sy = PARENT_SCALE),
            ),
    )
}

/** Only the group's transform changes; the child at [childCx] and the in-view sibling stay value-equal. */
private fun parentMovesChildEdit(
    childCx: Float,
    parentShift: Affine,
): ProjectionEdit {
    val doc =
        svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 300f, height = 100f)) {
            g(id = GROUP_ID) {
                circle(cx = childCx, cy = 50f, r = 10f, id = EDITED_ID)
            }
            circle(cx = 30f, cy = 50f, r = 10f, id = SIBLING_ID)
        }
    return ProjectionEdit(
        before = doc,
        after = doc.set(svgId = GROUP_ID, attr = Attributes.Transform, value = parentShift),
        viewport = viewport,
    )
}

/**
 * The unchanged [EDITED_ID] child first, so a failure shows the child's
 * expected and actual renderable, then the whole tree.
 */
private fun assertUnchangedChildMatchesReference(edit: ProjectionEdit) {
    val projection = projectEdit(edit = edit)
    val child = edit.nodeId(svgId = EDITED_ID)
    assertEquals(
        expected = projection.reference(nodeId = child),
        actual = projection.after(nodeId = child),
        message = "unchanged child under an edited parent transform: cached re-projection vs no-memo reference",
    )
    assertEquals(
        expected = projection.reference,
        actual = projection.after,
        message = "cached re-projection vs no-memo reference",
    )
}
