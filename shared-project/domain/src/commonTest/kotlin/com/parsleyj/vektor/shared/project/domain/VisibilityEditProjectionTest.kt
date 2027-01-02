package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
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
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_TWO_CHILDREN,
                reusedIds = listOf(element = SIBLING_ID),
            )
        assertEditedLeafVisible(edit = edit, projection = projection, isVisible = true)
        assertGroupBoundsKeepHiddenRect(edit = edit, projection = projection)
    }

    @Test
    fun `hiding a visible group hides its children but keeps them in the bbox`() {
        val edit = groupVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden)
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_TWO_CHILDREN,
                reusedIds = listOf(element = SIBLING_ID),
            )
        assertEditedLeafVisible(edit = edit, projection = projection, isVisible = false)
        assertGroupBoundsKeepHiddenRect(edit = edit, projection = projection)
    }

    @Test
    fun `showing a hidden leaf re-projects only that leaf`() {
        val edit = leafVisibilityEdit(from = Visibility.Hidden, to = Visibility.Visible)
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_LEAF,
                reusedIds = listOf(INNER_ID, SIBLING_ID),
            )
        assertEditedLeafVisible(edit = edit, projection = projection, isVisible = true)
        assertGroupBoundsKeepHiddenRect(edit = edit, projection = projection)
    }

    @Test
    fun `hiding a visible leaf keeps it in the group bbox`() {
        val edit = leafVisibilityEdit(from = Visibility.Visible, to = Visibility.Hidden)
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_LEAF,
                reusedIds = listOf(INNER_ID, SIBLING_ID),
            )
        assertEditedLeafVisible(edit = edit, projection = projection, isVisible = false)
        assertGroupBoundsKeepHiddenRect(edit = edit, projection = projection)
    }

    @Test
    fun `display none to inline on a group brings the group back`() {
        val edit = groupDisplayEdit(from = Display.None, to = Display.Inline)
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_TWO_CHILDREN,
                reusedIds = listOf(element = SIBLING_ID),
            )
        val group = edit.nodeId(svgId = GROUP_ID)
        assertNull(actual = projection.before(nodeId = group), message = "a display:none group is pruned")
        assertNotNull(actual = projection.after(nodeId = group), message = "a display:inline group projects")
    }

    @Test
    fun `display inline to none on a group prunes the group`() {
        val edit = groupDisplayEdit(from = Display.Inline, to = Display.None)
        val projection =
            assertIncrementalEdit(
                edit = edit,
                spineDepth = ROOT_GROUP_AND_TWO_CHILDREN,
                reusedIds = listOf(element = SIBLING_ID),
            )
        val group = edit.nodeId(svgId = GROUP_ID)
        assertNotNull(actual = projection.before(nodeId = group), message = "a display:inline group projects")
        assertNull(actual = projection.after(nodeId = group), message = "a display:none group is pruned")
    }
}

/** Bounds of the group: the 100×100 [EDITED_ID] rect contains the small [INNER_ID] circle. */
private val groupBounds: Rect = Rect(x = 0f, y = 0f, width = 100f, height = 100f)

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
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = GROUP_ID) { it.copy(visibility = to) })
}

private fun leafVisibilityEdit(
    from: Visibility,
    to: Visibility,
): ProjectionEdit {
    val doc = groupedDoc(groupStyle = Style(), editedStyle = Style(visibility = from))
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = EDITED_ID) { it.copy(visibility = to) })
}

private fun groupDisplayEdit(
    from: Display,
    to: Display,
): ProjectionEdit {
    val doc = groupedDoc(groupStyle = Style(display = from), editedStyle = Style())
    return ProjectionEdit(before = doc, after = doc.restyle(svgId = GROUP_ID) { it.copy(display = to) })
}

/** A group holding the large [EDITED_ID] rect and the small [INNER_ID] circle, plus a root-level [SIBLING_ID]. */
private fun groupedDoc(
    groupStyle: Style,
    editedStyle: Style,
): SvgDocument =
    svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f)) {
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
            .after(nodeId = edit.nodeId(svgId = EDITED_ID))
            .let { assertNotNull(actual = it, message = "visibility never prunes the edited rect") }
            .let(block = ::asPathLike)
    assertEquals(expected = isVisible, actual = leaf.visible, message = "the edited rect's visible flag after the edit")
}

private fun assertGroupBoundsKeepHiddenRect(
    edit: ProjectionEdit,
    projection: EditedProjection,
) {
    val group = edit.nodeId(svgId = GROUP_ID)
    for (tree in listOf(projection.before(nodeId = group), projection.after(nodeId = group))) {
        val container =
            tree
                .let {
                    assertNotNull(actual = it, message = "visibility never prunes the group")
                }.let(block = ::asContainer)
        assertEquals(
            expected = groupBounds,
            actual = container.bounds,
            message = "the group bbox must keep the rect whether it is hidden or not",
        )
    }
}
