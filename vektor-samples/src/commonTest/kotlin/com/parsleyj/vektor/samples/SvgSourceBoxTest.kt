package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Unit tests for the live "Show source" text of a demo document. */
class SvgSourceBoxTest {
    @Test
    fun source_is_an_svg_root_element() {
        assertTrue(buildPlaygroundDocument().toSvgSource().startsWith("<svg"))
    }

    @Test
    fun source_is_one_element_per_line_indented_by_nesting() {
        val lines = buildPlaygroundDocument().toSvgSource().lines()
        assertTrue(lines.size > 1)
        assertTrue(lines.drop(1).any { it.startsWith("  <") })
    }

    @Test
    fun source_follows_a_document_edit() {
        val before = buildPlaygroundDocument().toSvgSource()
        val after = buildPlaygroundDocument().withStrokeWidth(8f).toSvgSource()
        assertNotEquals(before, after)
        assertTrue("stroke-width" in after)
    }
}
