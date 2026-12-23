package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Root viewBox edits through the projection memo.
 *
 * A `transform-origin` pivot resolves against the root viewBox, which lives
 * outside the pivoted node's subtree. Editing only the root viewBox leaves
 * the child value-equal, so the cache key must carry the viewBox itself.
 */
class RootViewBoxEditProjectionTest {
    @Test
    fun `a root viewBox edit re-derives the pivot of an unchanged child`() {
        val pivoted =
            Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f)))
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                g(id = GROUP_ID) {
                    circle(cx = 20f, cy = 20f, r = 5f, style = pivoted, transform = Affine.scale(2f, 2f), id = EDITED_ID)
                }
            }
        val edit = ProjectionEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 200f, 200f)))
        val projection = projectEdit(edit)
        val child = edit.nodeId(EDITED_ID)
        assertNotEquals(projection.before(child), projection.reference(child), "the edit must move the pivot")
        assertEquals(projection.reference(child), projection.after(child), "cached child vs no-memo reference")
        assertEquals(projection.reference, projection.after, "cached re-projection vs no-memo reference")
    }
}
