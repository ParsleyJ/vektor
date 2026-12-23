package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.clipPath
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.path
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.model.ClipPathUnits
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.FillRule
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.internal.domain.InheritingCascadeStyle
import com.parsleyj.vektor.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.fail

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
        val clip = assertIs<SvgClipPath>(doc.root.children.single())
        assertEquals("circleClip", clip.id)
        assertEquals(ClipPathUnits.OBJECT_BOUNDING_BOX, clip.clipPathUnits)
        assertIs<SvgCircle>(clip.children.single())
    }

    // ---- DSL + index --------------------------------------------------------

    @Test
    fun `units default to user space and id to null`() {
        val doc =
            Build.document {
                svg(viewBox = null) { clipPath { } }
            }
        val clip = assertIs<SvgClipPath>(doc.root.children.single())
        assertEquals(ClipPathUnits.USER_SPACE_ON_USE, clip.clipPathUnits)
        assertNull(clip.id)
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
        val found = assertIs<SvgClipPath>(doc.getElementById("c"))
        assertSame(minted, found)
        assertNull(doc.getElementById("missing"))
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
        val id = circleId ?: fail("circle id not captured")
        val updated = doc.set(id, SvgCircle.R, 9f)
        val clip = assertIs<SvgClipPath>(updated.getElementById("c"))
        assertEquals(9f, assertIs<SvgCircle>(clip.children.single()).r)
    }

    @Test
    fun `clip-path does not inherit`() {
        // Parent g sets clip-path; the child's own style must stay
        // unclipped — group clipping happens on the group's Renderable.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    g(style = Style(clipPath = ClipPathValue.Ref("c"))) {
                        circle(cx = 0f, cy = 0f, r = 1f)
                    }
                }
            }
        val out = cascade(doc, NoopIssueSink)
        val g = assertIs<SvgG>(out.root.children.single())
        assertEquals(ClipPathValue.Ref("c"), g.style.clipPath, "own value stays")
        val child = stylable(g.children.single())
        assertNull(child.style.clipPath, "clip-path is not an inherited property")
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
        val out = cascade(doc, NoopIssueSink)
        val clip = assertIs<SvgClipPath>(out.root.children.single())
        val child = stylable(clip.children.single())
        assertEquals(FillRule.EvenOdd, child.style.clipRule, "clip-rule inherits like fill-rule")
    }

    @Test
    fun `clip-rule resolves to nonzero at the root`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        val out = cascade(doc, NoopIssueSink)
        val child = stylable(out.root.children.single())
        assertEquals(FillRule.NonZero, child.style.clipRule)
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
            -> fail("expected a stylable node, got ${node::class.simpleName}")
        }
}
