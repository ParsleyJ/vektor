package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.Visibility
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Text-flattening tests for `visibility:hidden` on a `<tspan>`.
 *
 * Unlike `display:none`, a `<tspan>` with `visibility:hidden`
 * must NOT be dropped from the flattened run list. The run is retained so
 * the layout slot (pen position advance) is preserved, but the run's
 * [com.parsleyj.vektor.scene.projection.ResolvedTextStyle.visible] must be
 * `false` so the renderer suppresses paint for that run only.
 */
class VisibilityTextFlatteningTest {
    @Test
    fun `a hidden tspan run is marked not visible but is kept in the flattened runs`() {
        // Two tspans: the first has visibility=Hidden, the second has no visibility.
        // Both runs must be present in the flattened output (NOT dropped — contrast
        // with display:none which drops the tspan entirely).
        // The first run's style.visible must be false; the second's must be true.
        val runs =
            persistentListOf(
                SvgTextRun.Tspan(
                    style = Style(visibility = Visibility.Hidden),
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
            expected = 2,
            actual = out.size,
            message =
                "visibility:hidden tspan must be KEPT in the flattened run list " +
                    "(visibility retains layout — contrast display:none which drops); " +
                    "got ${out.map { it.content }}",
        )
        assertEquals(
            expected = listOf("hidden", "visible"),
            actual = out.map { it.content },
            message = "both run contents must be present in document order; got ${out.map { it.content }}",
        )
        assertFalse(
            actual = out[0].style.visible,
            message =
                "first run (visibility:hidden tspan) must have style.visible == false; " +
                    "got ${out[0].style.visible}",
        )
        assertTrue(
            actual = out[1].style.visible,
            message =
                "second run (no visibility set) must have style.visible == true (initial); " +
                    "got ${out[1].style.visible}",
        )
    }
}
