package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document

/**
 * `<use>` interaction with `display:none`.
 *
 * A `<use>` with `display:none` drops the inlined clone from the render
 * tree just as any other element would be pruned. The expansion itself
 * (ExpandUses) is unaffected — the prune happens at projection.
 */
class DisplayNoneExpandUsesTest {
    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `use with display none drops the inlined shape`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        circle(cx = 5f, cy = 5f, r = 5f, id = "dot")
                    }
                    use(href = "#dot", style = Style(display = Display.None))
                }
            }
        // Expand uses first, then project.
        val expanded = InliningExpandUses().invoke(doc = doc, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = pg(doc = expanded, viewport = null, onIssue = NoopIssueSink).single())
        // The defs container and the display:none use clone must both produce nothing.
        // Expect zero rendered children (defs always project to null; use clone pruned).
        assertTrue(
            actual = root.children.isEmpty(),
            message = "display:none <use> must produce no rendered child; got ${root.children.size} children",
        )
    }

    @Test
    fun `use with display none drops a referenced shape that has its own explicit display inline`() {
        // The target carries an explicit display="inline" — SVG spec says the <use>
        // display:none removes the entire generated subtree regardless of the referenced
        // element's own display value.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs {
                        circle(
                            cx = 5f,
                            cy = 5f,
                            r = 5f,
                            id = "dot-inline",
                            style = Style(display = Display.Inline),
                        )
                    }
                    use(href = "#dot-inline", style = Style(display = Display.None))
                }
            }
        val expanded = InliningExpandUses().invoke(doc = doc, onIssue = NoopIssueSink)
        val root = assertIs<Container>(value = pg(doc = expanded, viewport = null, onIssue = NoopIssueSink).single())
        // display:none on <use> must suppress the clone even when the target
        // carries an explicit display:inline; root must have no rendered children.
        assertTrue(
            actual = root.children.isEmpty(),
            message =
                "display:none <use> referencing display:inline shape must produce no rendered child; " +
                    "got ${root.children.size} children",
        )
    }
}
