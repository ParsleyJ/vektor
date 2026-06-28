package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Text-flattening tests for `display:none` on a `<tspan>` (PAI-1).
 *
 * A `<tspan>` with `display:none` must be dropped from the flattened
 * run list. [TextFlattening.flatten] already handles the empty-string
 * drop; this test pins that it ALSO drops a tspan whose own
 * [Style.display] == [Display.None], even if the tspan has non-empty
 * content.
 */
class DisplayNoneTextFlatteningTest {
    @Test
    fun `a tspan with display none is dropped from the flattened runs`() {
        // Two tspans: the first is hidden (display:none), the second is visible.
        // The flattened result must contain only the content of the second tspan.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(display = Display.None),
                    runs = persistentListOf(SvgTextRun.Text("hidden")),
                ),
                SvgTextRun.Tspan(
                    runs = persistentListOf(SvgTextRun.Text("visible")),
                ),
            )
        val out = TextFlattening.flatten(runs, Style.INITIAL, SvgDocument.placeholder(), NoopIssueSink)
        assertEquals(
            listOf("visible"),
            out.map { it.content },
            "display:none tspan must be dropped from flattened runs; got ${out.map { it.content }}",
        )
    }
}
