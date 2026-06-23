package com.parsleyj.vektor

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgClipPath
import com.parsleyj.vektor.core.model.SvgDefs
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgLinearGradient
import com.parsleyj.vektor.core.model.SvgRadialGradient
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSvg
import com.parsleyj.vektor.core.model.SvgSymbol
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.paint.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * RED-phase specification for the eight detached "block twin" factories on
 * [Build] — `Build.{g, defs, symbol, clipPath, text, linearGradient,
 * radialGradient, svg}` with a required trailing DSL block. Each builds a
 * DETACHED fragment: a fresh node, fully populated by its block, that is NOT
 * appended to any surrounding scope. These tests fail against the C2 `TODO`
 * stubs and pass once C3 lands the real bodies.
 */
class DetachedFragmentBuildersTest {
    private val red = Color.Resolved(1f, 0f, 0f, 1f)
    private val blue = Color.Resolved(0f, 0f, 1f, 1f)

    @Test
    fun `Build g returns a detached SvgG wrapping its block children`() {
        val group =
            Build.g {
                circle(cx = 1f, cy = 2f, r = 3f)
                rect(x = 0f, y = 0f, width = 4f, height = 5f)
            }
        assertNotNull(group.nodeId)
        assertEquals(
            listOf("SvgCircle", "SvgRect"),
            group.children.map { it::class.simpleName },
        )
        assertIs<SvgCircle>(group.children[0])
        assertIs<SvgRect>(group.children[1])
    }

    @Test
    fun `Build g builds detached fresh-id fragments not appended to any parent`() {
        val first = Build.g { circle(cx = 0f, cy = 0f, r = 1f) }
        val second = Build.g { circle(cx = 0f, cy = 0f, r = 1f) }
        // Two independent builds yield distinct identities — nothing shared,
        // nothing appended to a surrounding scope.
        assertNotEquals(first.nodeId, second.nodeId)
    }

    @Test
    fun `Build defs returns a detached SvgDefs wrapping its block children`() {
        val defs = Build.defs { circle(cx = 0f, cy = 0f, r = 1f) }
        assertEquals(listOf("SvgCircle"), defs.children.map { it::class.simpleName })
    }

    @Test
    fun `Build symbol returns a detached SvgSymbol wrapping its block children`() {
        val symbol = Build.symbol { circle(cx = 0f, cy = 0f, r = 1f) }
        assertEquals(listOf("SvgCircle"), symbol.children.map { it::class.simpleName })
    }

    @Test
    fun `Build clipPath returns a detached SvgClipPath wrapping its block children`() {
        val clip = Build.clipPath { rect(x = 0f, y = 0f, width = 4f, height = 5f) }
        assertEquals(listOf("SvgRect"), clip.children.map { it::class.simpleName })
    }

    @Test
    fun `Build svg returns a detached SvgSvg wrapping its block children`() {
        val root =
            Build.svg(viewBox = Rect(0f, 0f, 50f, 50f)) {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        assertEquals(Rect(0f, 0f, 50f, 50f), root.viewBox)
        assertEquals(listOf("SvgCircle"), root.children.map { it::class.simpleName })
    }

    @Test
    fun `Build text returns a detached SvgText with the expected runs`() {
        val text =
            Build.text {
                +"hi"
                tspan { +"x" }
            }
        assertEquals(2, text.runs.size)
        assertEquals("hi", assertIs<SvgTextRun.Text>(text.runs[0]).content)
        val span = assertIs<SvgTextRun.Tspan>(text.runs[1])
        assertEquals("x", assertIs<SvgTextRun.Text>(span.runs.single()).content)
    }

    @Test
    fun `Build linearGradient returns a detached gradient with the expected stops`() {
        val gradient =
            Build.linearGradient {
                stop(0f, red)
                stop(1f, blue)
            }
        assertEquals(2, gradient.stops.size)
        assertEquals(0f, gradient.stops[0].offset)
        assertEquals(red, gradient.stops[0].stopColor)
        assertEquals(1f, gradient.stops[1].offset)
        assertEquals(blue, gradient.stops[1].stopColor)
    }

    @Test
    fun `Build radialGradient returns a detached gradient with the expected stops`() {
        val gradient =
            Build.radialGradient {
                stop(0f, red)
                stop(1f, blue)
            }
        assertEquals(2, gradient.stops.size)
        assertEquals(0f, gradient.stops[0].offset)
        assertEquals(red, gradient.stops[0].stopColor)
        assertEquals(1f, gradient.stops[1].offset)
        assertEquals(blue, gradient.stops[1].stopColor)
    }

    @Test
    fun `Build g nests groups`() {
        val outer =
            Build.g {
                g { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        val inner = assertIs<SvgG>(outer.children.single())
        assertIs<SvgCircle>(inner.children.single())
    }

    @Test
    fun `Build g with an empty block yields empty children`() {
        val group = Build.g {}
        assertTrue(group.children.isEmpty())
    }

    @Test
    fun `Build defs with an empty block yields empty children`() {
        val defs = Build.defs {}
        assertTrue(defs.children.isEmpty())
    }

    @Test
    fun `Build symbol with an empty block yields empty children`() {
        val symbol = Build.symbol {}
        assertTrue(symbol.children.isEmpty())
    }

    @Test
    fun `Build clipPath with an empty block yields empty children`() {
        val clip = Build.clipPath {}
        assertTrue(clip.children.isEmpty())
    }

    @Test
    fun `Build svg with an empty block yields empty children`() {
        val root = Build.svg(viewBox = Rect(0f, 0f, 50f, 50f)) {}
        assertTrue(root.children.isEmpty())
    }

    @Test
    fun `doc append accepts a detached Build g fragment`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 10f, 10f)) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val targetId = doc.root.nodeId
        val updated = doc.append(targetId, Build.g { circle(cx = 0f, cy = 0f, r = 1f) })
        val newRoot = assertIs<SvgSvg>(updated.findById(targetId))
        assertEquals(
            listOf("SvgRect", "SvgG"),
            newRoot.children.map { it::class.simpleName },
        )
        val appended = assertIs<SvgG>(newRoot.children[1])
        assertIs<SvgCircle>(appended.children.single())
    }

    @Test
    fun `doc replace swaps in a detached Build svg fragment`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(0f, 0f, 10f, 10f)) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val rootId = doc.root.nodeId
        val targetId =
            doc.root.children
                .single()
                .nodeId
        val replacement =
            Build.svg(viewBox = Rect(0f, 0f, 10f, 10f)) {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        val updated = doc.replace(targetId, replacement)
        val newRoot = assertIs<SvgSvg>(updated.findById(rootId))
        val nestedSvg = assertIs<SvgSvg>(newRoot.children.single())
        assertIs<SvgCircle>(nestedSvg.children.single())
    }
}
