package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Unit tests for the live "Show source" text of a demo document. */
class SvgSourceBoxTest {
    @Test
    fun source_is_an_svg_root_element() {
        assertTrue(actual = buildPlaygroundDocument().toSvgSource().startsWith(prefix = "<svg"))
    }

    @Test
    fun source_is_one_element_per_line_indented_by_nesting() {
        val expected =
            listOf(
                "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" viewBox=\"0 0 200 200\">",
                "  <rect id=\"playgroundRect\" x=\"25\" y=\"45\" width=\"150\" height=\"110\" fill=\"#e4572e\" stroke=\"#1d1d1f\" stroke-width=\"4\"/>",
                "  <circle id=\"playgroundSibling\" cx=\"160\" cy=\"160\" r=\"22\" fill=\"#9aa5b1\"/>",
                "</svg>",
            ).joinToString(separator = "\n")
        assertEquals(expected = expected, actual = buildPlaygroundDocument().toSvgSource())
    }

    @Test
    fun source_follows_a_document_edit() {
        val before = buildPlaygroundDocument().toSvgSource()
        val after = buildPlaygroundDocument().withStrokeWidth(width = 8f).toSvgSource()
        assertNotEquals(illegal = before, actual = after)
        assertTrue(actual = "stroke-width" in after)
    }
}
