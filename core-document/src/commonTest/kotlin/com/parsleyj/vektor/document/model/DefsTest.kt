package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.defs
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.PathLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import com.parsleyj.vektor.build.document

/**
 * `<defs>` (batch foundation): a definitional container — children
 * live in the tree (walkable, id-indexable, style-cascaded) but never
 * project to renderables. Referenced content (use targets, gradients)
 * resolves through [SvgDocument.getElementById].
 */
class DefsTest {
    private val pg = BasicShapesProjectGeometry()

    /** @covers SVG11.5.3.02 */
    @Test
    fun `dsl builds defs with children reachable by id`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { circle(cx = 0f, cy = 0f, r = 5f, id = "dot") }
                }
            }
        val defs = assertIs<SvgDefs>(value = doc.root.children.single())
        assertIs<SvgCircle>(value = defs.children.single())
        assertIs<SvgCircle>(value = doc.getElementById(svgId = "dot"))
    }

    /** @covers SVG11.5.3.01 */
    @Test
    fun `defs content never projects`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    defs { circle(cx = 0f, cy = 0f, r = 5f) }
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(expected = 1, actual = root.children.size, message = "only the rect renders; defs is definitional")
        assertIs<PathLike>(value = root.children.single())
    }

    @Test
    fun `styles cascade through defs into its children`() {
        // Referenced content (clip children today, gradients and use
        // targets in later phases) must see cascaded styles even
        // inside <defs>.
        val cascade = InheritingCascadeStyle()
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(fillRule = FillRule.EvenOdd)) {
                    defs { circle(cx = 0f, cy = 0f, r = 1f) }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val defs = assertIs<SvgDefs>(value = out.root.children.single())
        val child = assertIs<SvgCircle>(value = defs.children.single())
        assertEquals(expected = FillRule.EvenOdd, actual = child.style.fillRule)
    }
}
