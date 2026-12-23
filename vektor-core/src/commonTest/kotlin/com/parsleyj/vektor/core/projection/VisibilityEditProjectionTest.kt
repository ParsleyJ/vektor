package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.Visibility
import com.parsleyj.vektor.testsupport.asContainer
import com.parsleyj.vektor.testsupport.asPathLike
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Visibility and display edits through the projection memo, the edit-time
 * counterpart of [VisibilityProjectionTest]: `visibility` flips the
 * [PathLike.visible] flag without pruning, so the group bbox keeps the hidden
 * rect, while `display: none` prunes the group. Every case also passes the
 * shared stale-geometry check of [assertIncrementalEdit].
 */
class VisibilityEditProjectionTest {
    @Test
    fun `showing a hidden group makes its children visible`() {
        val edit = groupVisibilityEdit(from = Visibility.Hidden, to = Visibility.Visible)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_TWO_CHILDREN, listOf(SIBLING_ID))
        assertEditedLeafVisible(edit, projection, isVisible = true)
        assertGroupBoundsKeepHiddenRect(edit, projection)
    }

    @Test
    fun `hiding a visible group hides its children but keeps them in the bbox`() {
        val edit = groupVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_TWO_CHILDREN, listOf(SIBLING_ID))
        assertEditedLeafVisible(edit, projection, isVisible = false)
        assertGroupBoundsKeepHiddenRect(edit, projection)
    }

    @Test
    fun `showing a hidden leaf re-projects only that leaf`() {
        val edit = leafVisibilityEdit(from = Visibility.Hidden, to = Visibility.Visible)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_LEAF, listOf(INNER_ID, SIBLING_ID))
        assertEditedLeafVisible(edit, projection, isVisible = true)
        assertGroupBoundsKeepHiddenRect(edit, projection)
    }

    @Test
    fun `hiding a visible leaf keeps it in the group bbox`() {
        val edit = leafVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_LEAF, listOf(INNER_ID, SIBLING_ID))
        assertEditedLeafVisible(edit, projection, isVisible = false)
        assertGroupBoundsKeepHiddenRect(edit, projection)
    }

    @Test
    fun `display none to inline on a group brings the group back`() {
        val edit = groupDisplayEdit(from = Display.None, to = Display.Inline)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_TWO_CHILDREN, listOf(SIBLING_ID))
        val group = edit.nodeId(GROUP_ID)
        assertNull(projection.before(group), "a display:none group is pruned")
        assertNotNull(projection.after(group), "a display:inline group projects")
    }

    @Test
    fun `display inline to none on a group prunes the group`() {
        val edit = groupDisplayEdit(from = Display.Inline, to = Display.None)
        val projection = assertIncrementalEdit(edit, ROOT_GROUP_AND_TWO_CHILDREN, listOf(SIBLING_ID))
        val group = edit.nodeId(GROUP_ID)
        assertNotNull(projection.before(group), "a display:inline group projects")
        assertNull(projection.after(group), "a display:none group is pruned")
    }
}

/** Bounds of the group: the 100×100 [EDITED_ID] rect contains the small [INNER_ID] circle. */
private val groupBounds: Rect = Rect(0f, 0f, 100f, 100f)

/** The visibility and display edits of this file, for the pipeline parity probe. */
internal fun visibilityEdits(): List<ProjectionEdit> =
    listOf(
        groupVisibilityEdit(from = Visibility.Hidden, to = Visibility.Visible),
        groupVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden),
        leafVisibilityEdit(from = Visibility.Hidden, to = Visibility.Visible),
        leafVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden),
        groupDisplayEdit(from = Display.None, to = Display.Inline),
        groupDisplayEdit(from = Display.Inline, to = Display.None),
    )

private fun groupVisibilityEdit(
    from: Visibility,
    to: Visibility,
): ProjectionEdit {
    val doc = groupedDoc(groupStyle = Style(visibility = from), editedStyle = Style())
    return ProjectionEdit(doc, doc.restyle(GROUP_ID) { it.copy(visibility = to) })
}

private fun leafVisibilityEdit(
    from: Visibility,
    to: Visibility,
): ProjectionEdit {
    val doc = groupedDoc(groupStyle = Style(), editedStyle = Style(visibility = from))
    return ProjectionEdit(doc, doc.restyle(EDITED_ID) { it.copy(visibility = to) })
}

private fun groupDisplayEdit(
    from: Display,
    to: Display,
): ProjectionEdit {
    val doc = groupedDoc(groupStyle = Style(display = from), editedStyle = Style())
    return ProjectionEdit(doc, doc.restyle(GROUP_ID) { it.copy(display = to) })
}

/** A group holding the large [EDITED_ID] rect and the small [INNER_ID] circle, plus a root-level [SIBLING_ID]. */
private fun groupedDoc(
    groupStyle: Style,
    editedStyle: Style,
): SvgDocument =
    svgDoc(viewBox = Rect(0f, 0f, 200f, 100f)) {
        g(style = groupStyle, id = GROUP_ID) {
            rect(x = 0f, y = 0f, width = 100f, height = 100f, style = editedStyle, id = EDITED_ID)
            circle(cx = 10f, cy = 10f, r = 5f, id = INNER_ID)
        }
        circle(cx = 150f, cy = 50f, r = 5f, id = SIBLING_ID)
    }

private fun assertEditedLeafVisible(
    edit: ProjectionEdit,
    projection: EditedProjection,
    isVisible: Boolean,
) {
    val leaf =
        projection
            .after(edit.nodeId(EDITED_ID))
            .let { assertNotNull(it, "visibility never prunes the edited rect") }
            .let(::asPathLike)
    assertEquals(isVisible, leaf.visible, "the edited rect's visible flag after the edit")
}

private fun assertGroupBoundsKeepHiddenRect(
    edit: ProjectionEdit,
    projection: EditedProjection,
) {
    val group = edit.nodeId(GROUP_ID)
    for (tree in listOf(projection.before(group), projection.after(group))) {
        val container = tree.let { assertNotNull(it, "visibility never prunes the group") }.let(::asContainer)
        assertEquals(groupBounds, container.bounds, "the group bbox must keep the rect whether it is hidden or not")
    }
}
