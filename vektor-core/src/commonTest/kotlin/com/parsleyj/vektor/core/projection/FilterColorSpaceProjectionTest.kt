package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.style.FilterValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class FilterColorSpaceProjectionTest {
    @Test
    fun `editing the definition parent updates cached projection and preserves primitive overrides`() {
        val linearRgb = true
        val srgb = false
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 32f, 32f)) {
                g(id = GROUP_ID, style = Style(colorInterpolationLinear = linearRgb)) {
                    filter(
                        id = "mixed",
                        primitives =
                            persistentListOf(
                                FilterPrimitive.GaussianBlur(stdDeviation = 1f),
                                FilterPrimitive.GaussianBlur(stdDeviation = 2f, colorInterpolationLinear = srgb),
                            ),
                    )
                }
                circle(id = EDITED_ID, cx = 16f, cy = 16f, r = 8f, style = Style(filter = FilterValue.Ref("mixed")))
            }
        val edit = ProjectionEdit(doc, doc.restyle(GROUP_ID) { it.copy(colorInterpolationLinear = srgb) })
        val projected = projectEdit(edit)
        val subject = edit.nodeId(EDITED_ID)
        val before = assertIs<Container>(projected.before(subject)).effect.let(::assertNotNull)
        val after = assertIs<Container>(projected.after(subject)).effect.let(::assertNotNull)

        assertEquals(projected.reference, projected.after)
        assertEquals(listOf(linearRgb, srgb), before.nodes.map { it.linearRgb ?: before.linearRgb })
        assertEquals(listOf(srgb, srgb), after.nodes.map { it.linearRgb ?: after.linearRgb })
    }
}
