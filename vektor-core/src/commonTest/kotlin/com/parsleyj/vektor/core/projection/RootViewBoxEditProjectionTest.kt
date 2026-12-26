package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskUnits
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.MaskValue
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.TestColors
import com.parsleyj.vektor.testsupport.node
import com.parsleyj.vektor.testsupport.svgDoc
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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

    @Test
    fun `a root viewBox edit re-derives a mask region in percentages`() {
        val full = Length(100f, LengthUnit.PERCENT)
        val doc =
            svgDocOf(
                Build.mask(
                    children = persistentListOf(Build.rect(0f, 0f, 500f, 500f, style = Style(fill = Paint.Solid(TestColors.WHITE)))),
                    id = "m",
                    maskUnits = MaskUnits.USER_SPACE_ON_USE,
                    x = Length(0f, LengthUnit.USER),
                    y = Length(0f, LengthUnit.USER),
                    width = full,
                    height = full,
                ),
                Build.circle(cx = 60f, cy = 60f, r = 5f, style = Style(mask = MaskValue.Ref("m")), id = EDITED_ID),
                viewBox = Rect(0f, 0f, 100f, 100f),
            )
        val projection = projectEdit(ProjectionEdit(doc, doc.set(doc.root.nodeId, SvgSvg.ViewBox, Rect(0f, 0f, 200f, 300f))))
        val masked = assertIs<Container>(projection.after(doc.node(EDITED_ID).nodeId))
        assertEquals(Rect(0f, 0f, 200f, 300f), masked.mask?.region)
        assertEquals(projection.reference, projection.after, "cached re-projection vs no-memo reference")
    }
}
