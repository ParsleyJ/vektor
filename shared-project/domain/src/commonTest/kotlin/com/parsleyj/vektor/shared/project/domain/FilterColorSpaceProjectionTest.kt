package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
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
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 32f, height = 32f)) {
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
                circle(
                    id = EDITED_ID,
                    cx = 16f,
                    cy = 16f,
                    r = 8f,
                    style = Style(filter = FilterValue.Ref(id = "mixed")),
                )
            }
        val edit =
            ProjectionEdit(
                before = doc,
                after = doc.restyle(svgId = GROUP_ID) { it.copy(colorInterpolationLinear = srgb) },
            )
        val projected = projectEdit(edit = edit)
        val subject = edit.nodeId(svgId = EDITED_ID)
        val before = assertIs<Container>(value = projected.before(nodeId = subject)).effect.let(block = ::assertNotNull)
        val after = assertIs<Container>(value = projected.after(nodeId = subject)).effect.let(block = ::assertNotNull)

        assertEquals(expected = projected.reference, actual = projected.after)
        assertEquals(expected = listOf(linearRgb, srgb), actual = before.nodes.map { it.linearRgb ?: before.linearRgb })
        assertEquals(expected = listOf(srgb, srgb), actual = after.nodes.map { it.linearRgb ?: after.linearRgb })
    }
}
