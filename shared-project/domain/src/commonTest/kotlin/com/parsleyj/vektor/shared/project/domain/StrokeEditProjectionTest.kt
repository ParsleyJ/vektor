package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Stroke-only edits through the projection memo: the cache key carries the
 * post-cascade subtree, so a stroke change must miss along the spine, match
 * the no-memo reference, and leave untouched siblings as the same instances.
 * See [projectEdit] for the shared stale-geometry check.
 */
class StrokeEditProjectionTest {
    @Test
    fun `a stroke-width edit on a leaf re-projects only that leaf`() {
        assertIncrementalEdit(
            edit = leafStrokeWidthEdit(),
            spineDepth = ROOT_AND_LEAF,
            reusedIds = listOf(element = SIBLING_ID),
        )
    }

    @Test
    fun `a stroke paint edit on a leaf re-projects only that leaf`() {
        assertIncrementalEdit(
            edit = leafStrokePaintEdit(),
            spineDepth = ROOT_AND_LEAF,
            reusedIds = listOf(element = SIBLING_ID),
        )
    }

    @Test
    fun `a stroke-width edit on a parent group reaches the child through the cascade`() {
        assertIncrementalEdit(
            edit = groupStrokeWidthEdit(),
            spineDepth = ROOT_GROUP_AND_LEAF,
            reusedIds = listOf(element = SIBLING_ID),
        )
    }

    @Test
    fun `growing the stroke halo of an off-bucket leaf across the edge brings it into view`() {
        val edit = strokeHaloEdit()
        val projection =
            assertIncrementalEdit(edit = edit, spineDepth = ROOT_AND_LEAF, reusedIds = listOf(element = SIBLING_ID))
        val edited = edit.nodeId(svgId = EDITED_ID)
        assertNull(
            actual = projection.before(nodeId = edited),
            message = "with a thin stroke the leaf is outside the bucket and culled",
        )
        assertNotNull(
            actual = projection.after(nodeId = edited),
            message = "the grown halo crosses the bucket edge, so the leaf must project",
        )
    }
}

/** Stroke width of the fixtures before the edit. */
private const val THIN_STROKE: Float = 2f

/** Stroke width after the width edits; wide enough for the halo to cross the bucket edge. */
private const val WIDE_STROKE: Float = 20f

private val black: Paint = Paint.Solid(color = Color.Resolved(r = 0f, g = 0f, b = 0f, a = 1f))

private val red: Paint = Paint.Solid(color = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f))

private val thinBlackStroke: Style = Style(stroke = black, strokeWidth = THIN_STROKE)

/** The stroke edits of this file, for the pipeline parity probe. */
internal fun strokeEdits(): List<ProjectionEdit> =
    listOf(leafStrokeWidthEdit(), leafStrokePaintEdit(), groupStrokeWidthEdit(), strokeHaloEdit())

private fun leafStrokeWidthEdit(): ProjectionEdit {
    val doc = twoStrokedLeaves()
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = EDITED_ID) { it.copy(strokeWidth = WIDE_STROKE) })
}

private fun leafStrokePaintEdit(): ProjectionEdit {
    val doc = twoStrokedLeaves()
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = EDITED_ID) { it.copy(stroke = red) })
}

/** The group carries the stroke; the leaf inherits it and has no stroke of its own. */
private fun groupStrokeWidthEdit(): ProjectionEdit {
    val doc =
        svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
            g(style = thinBlackStroke, id = GROUP_ID) {
                circle(cx = 20f, cy = 50f, r = 5f, id = EDITED_ID)
            }
            circle(cx = 60f, cy = 50f, r = 5f, style = thinBlackStroke, id = SIBLING_ID)
        }
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = GROUP_ID) { it.copy(strokeWidth = WIDE_STROKE) })
}

/**
 * The viewport `[0,80)` quantises to the bucket `[0,100)`. The leaf's geometry
 * `[107,113)` sits outside it; a 2-wide stroke keeps the halo at `[106,114)`,
 * a 20-wide one widens it to `[97,123)`, across the edge.
 */
private fun strokeHaloEdit(): ProjectionEdit {
    val doc =
        svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
            circle(cx = 110f, cy = 50f, r = 3f, style = thinBlackStroke, id = EDITED_ID)
            circle(cx = 30f, cy = 50f, r = 10f, id = SIBLING_ID)
        }
    return ProjectionEdit(
        before = doc,
        after = doc.restyle(svgId = EDITED_ID) { it.copy(strokeWidth = WIDE_STROKE) },
        viewport = Rect(x = 0f, y = 0f, width = 80f, height = 100f),
    )
}

private fun twoStrokedLeaves(): SvgDocument =
    svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
        circle(cx = 20f, cy = 50f, r = 5f, style = thinBlackStroke, id = EDITED_ID)
        circle(cx = 60f, cy = 50f, r = 5f, style = thinBlackStroke, id = SIBLING_ID)
    }
