package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Text-flattening tests for `display:none` on a `<tspan>`.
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
                    runs = persistentListOf(SvgTextRun.Text(content = "hidden")),
                ),
                SvgTextRun.Tspan(
                    runs = persistentListOf(SvgTextRun.Text(content = "visible")),
                ),
            )
        val out =
            TextFlattening.flatten(
                runs = runs,
                rootStyle = Style.INITIAL,
                doc = SvgDocument.placeholder(),
                onIssue = NoopIssueSink,
            )
        assertEquals(
            expected = listOf(element = "visible"),
            actual = out.map { it.content },
            message = "display:none tspan must be dropped from flattened runs; got ${out.map { it.content }}",
        )
    }
}
