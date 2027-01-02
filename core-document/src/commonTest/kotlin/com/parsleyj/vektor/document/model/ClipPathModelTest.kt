package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.model.ClipPathUnits
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FillRule
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.document.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.fail
import com.parsleyj.vektor.build.document

/**
 * Model + cascade contracts for `<clipPath>`: the DSL, the
 * document's string-id index, the NON-inheritance of `clip-path`
 * (group clipping happens at the renderable, not via style), the
 * inheritance of `clip-rule`, and mutation reachability.
 */
class ClipPathModelTest {
    private val cascade = InheritingCascadeStyle()

    @Test
    fun `dsl builds a clipPath with id units and children`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "circleClip", units = ClipPathUnits.OBJECT_BOUNDING_BOX) {
                        circle(cx = 0.5f, cy = 0.5f, r = 0.5f)
                    }
                }
            }
        val clip = assertIs<SvgClipPath>(value = doc.root.children.single())
        assertEquals(expected = "circleClip", actual = clip.id)
        assertEquals(expected = ClipPathUnits.OBJECT_BOUNDING_BOX, actual = clip.clipPathUnits)
        assertIs<SvgCircle>(value = clip.children.single())
    }

    // ---- DSL + index --------------------------------------------------------

    @Test
    fun `units default to user space and id to null`() {
        val doc =
            Build.document {
                svg(viewBox = null) { clipPath { } }
            }
        val clip = assertIs<SvgClipPath>(value = doc.root.children.single())
        assertEquals(expected = ClipPathUnits.USER_SPACE_ON_USE, actual = clip.clipPathUnits)
        assertNull(actual = clip.id)
    }

    @Test
    fun `document indexes clipPaths by string id`() {
        var minted: SvgClipPath? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    minted = clipPath(id = "c") { circle(cx = 0f, cy = 0f, r = 1f) }
                }
            }
        val found = assertIs<SvgClipPath>(value = doc.getElementById(svgId = "c"))
        assertSame(expected = minted, actual = found)
        assertNull(actual = doc.getElementById(svgId = "missing"))
    }

    @Test
    fun `index survives mutation rebuilds`() {
        var circleId: NodeId? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    clipPath(id = "c") {
                        circleId = circle(cx = 0f, cy = 0f, r = 1f).nodeId
                    }
                }
            }
        val id = circleId ?: fail(message = "circle id not captured")
        val updated = doc.set(id = id, attr = SvgCircle.R, value = 9f)
        val clip = assertIs<SvgClipPath>(value = updated.getElementById(svgId = "c"))
        assertEquals(expected = 9f, actual = assertIs<SvgCircle>(value = clip.children.single()).r)
    }

    @Test
    fun `clip-path does not inherit`() {
        // Parent g sets clip-path; the child's own style must stay
        // unclipped — group clipping happens on the group's Renderable.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(clipPath = ClipPathValue.Ref(id = "c"))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val g = assertIs<SvgG>(value = out.root.children.single())
        assertEquals(expected = ClipPathValue.Ref(id = "c"), actual = g.style.clipPath, message = "own value stays")
        val child = stylable(node = g.children.single())
        assertNull(actual = child.style.clipPath, message = "clip-path is not an inherited property")
    }

    // ---- cascade -------------------------------------------------------------

    @Test
    fun `clip-rule inherits by replacement`() {
        val doc =
            Build.document {
                svg(viewBox = null, style = Style(clipRule = FillRule.EvenOdd)) {
                    clipPath(id = "c") {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val clip = assertIs<SvgClipPath>(value = out.root.children.single())
        val child = stylable(node = clip.children.single())
        assertEquals(
            expected = FillRule.EvenOdd,
            actual = child.style.clipRule,
            message = "clip-rule inherits like fill-rule",
        )
    }

    @Test
    fun `clip-rule resolves to nonzero at the root`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        val out = cascade(doc = doc, onIssue = NoopIssueSink)
        val child = stylable(node = out.root.children.single())
        assertEquals(expected = FillRule.NonZero, actual = child.style.clipRule)
    }

    private fun stylable(node: SvgNode): SvgStylable =
        when (node) {
            is SvgStylable -> node

            is SvgFilter,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            is SvgLinearGradient,
            is SvgRadialGradient,
            is SvgPattern,
            is SvgSolidColor,
            is SvgView,
            -> fail(message = "expected a stylable node, got ${node::class.simpleName}")
        }
}
