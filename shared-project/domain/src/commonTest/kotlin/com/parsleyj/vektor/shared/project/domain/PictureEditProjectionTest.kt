package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test

/**
 * Edits of a document that shows a decoded picture. The parts that hold the
 * picture are projected on every call; the others must still be reused.
 */
class PictureEditProjectionTest {
    @Test
    fun `an edit beside a picture reuses the parts without the picture`() {
        val before = documentWithPicture()
        val edit =
            ProjectionEdit(before = before, after = before.restyle(svgId = EDITED_ID) { it.copy(opacity = 0.5f) })

        assertIncrementalEdit(edit = edit, spineDepth = GROUP_AND_LEAF, reusedIds = listOf(SIBLING_ID, INNER_ID))
    }
}

/** Misses after the edit: the group and the leaf. The root holds the picture, so the cache is not asked for it. */
private const val GROUP_AND_LEAF: Int = 2

private object StubPicture : ImageRef.CustomKey

private fun documentWithPicture(): SvgDocument =
    svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
        image(href = ImageRef.Resolved(key = StubPicture, width = 8, height = 8), width = 8f, height = 8f)
        circle(cx = 80f, cy = 80f, r = 10f, style = Style(), id = SIBLING_ID)
        g(id = GROUP_ID) {
            circle(cx = 20f, cy = 20f, r = 10f, style = Style(), id = EDITED_ID)
            circle(cx = 50f, cy = 50f, r = 10f, style = Style(), id = INNER_ID)
        }
    }
