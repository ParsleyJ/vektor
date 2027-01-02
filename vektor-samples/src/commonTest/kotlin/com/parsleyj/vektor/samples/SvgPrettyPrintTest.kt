package com.parsleyj.vektor.samples

import kotlin.test.Test
import kotlin.test.assertEquals

/** Unit tests for [prettyPrintSvg], the readable re-indentation of the writer's one-line output. */
class SvgPrettyPrintTest {
    @Test
    fun nested_groups_are_indented_one_element_per_line() {
        val svg = """<svg><g><g><rect x="1"/></g><circle r="2"/></g></svg>"""
        val expected =
            """
            <svg>
              <g>
                <g>
                  <rect x="1"/>
                </g>
                <circle r="2"/>
              </g>
            </svg>
            """.trimIndent()
        assertEquals(expected = expected, actual = prettyPrintSvg(svg = svg))
    }

    @Test
    fun text_content_and_its_subtree_stay_on_one_line_untouched() {
        val svg = """<svg><g><text x="1">Hi <tspan> there</tspan></text></g></svg>"""
        val expected =
            """
            <svg>
              <g>
                <text x="1">Hi <tspan> there</tspan></text>
              </g>
            </svg>
            """.trimIndent()
        assertEquals(expected = expected, actual = prettyPrintSvg(svg = svg))
    }

    @Test
    fun escaped_angle_brackets_in_text_do_not_open_tags() {
        val svg = """<svg><text>a &lt;b&gt; c</text></svg>"""
        assertEquals(expected = "<svg>\n  <text>a &lt;b&gt; c</text>\n</svg>", actual = prettyPrintSvg(svg = svg))
    }

    @Test
    fun quoted_attribute_values_with_a_gt_character_stay_in_their_tag() {
        val svg = """<svg><path d="M0 0 L1 1"/><g data-x="a>b"/></svg>"""
        assertEquals(
            expected = "<svg>\n  <path d=\"M0 0 L1 1\"/>\n  <g data-x=\"a>b\"/>\n</svg>",
            actual = prettyPrintSvg(svg = svg),
        )
    }

    @Test
    fun pretty_printing_is_idempotent() {
        val once = prettyPrintSvg(svg = """<svg><g><rect/><g><text>x</text></g></g></svg>""")
        assertEquals(expected = once, actual = prettyPrintSvg(svg = once))
    }

    @Test
    fun pretty_printing_a_built_document_is_idempotent() {
        val once = buildPlaygroundDocument().toSvgSource()
        assertEquals(expected = once, actual = prettyPrintSvg(svg = once))
    }

    @Test
    fun `adjacent tspans inside text stay on one line unchanged`() {
        val svg = "<svg><text><tspan>a</tspan><tspan>b</tspan></text></svg>"
        assertEquals(
            expected = "<svg>\n  <text><tspan>a</tspan><tspan>b</tspan></text>\n</svg>",
            actual = prettyPrintSvg(svg = svg),
        )
    }

    @Test
    fun `whitespace-only tspan and whitespace runs inside text are kept`() {
        val svg = "<svg><text><tspan>a</tspan><tspan> </tspan> b</text></svg>"
        assertEquals(
            expected = "<svg>\n  <text><tspan>a</tspan><tspan> </tspan> b</text>\n</svg>",
            actual = prettyPrintSvg(svg = svg),
        )
    }

    @Test
    fun `textPath subtree stays on one line unchanged`() {
        val svg = "<svg><text><textPath href=\"#p\"><tspan>x</tspan></textPath></text></svg>"
        assertEquals(
            expected = "<svg>\n  <text><textPath href=\"#p\"><tspan>x</tspan></textPath></text>\n</svg>",
            actual = prettyPrintSvg(svg = svg),
        )
    }

    @Test
    fun `title and desc are emitted verbatim`() {
        val svg = "<svg><title>T <b/> x</title><desc> d </desc></svg>"
        assertEquals(
            expected = "<svg>\n  <title>T <b/> x</title>\n  <desc> d </desc>\n</svg>",
            actual = prettyPrintSvg(svg = svg),
        )
    }

    @Test
    fun `character data elements are idempotent`() {
        val once =
            prettyPrintSvg(svg = "<svg><g><text><tspan> </tspan><tspan>b</tspan></text></g><desc> d </desc></svg>")
        assertEquals(expected = once, actual = prettyPrintSvg(svg = once))
    }
}
