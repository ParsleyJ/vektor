package com.parsleyj.vektor

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.stop
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.tspan
import com.parsleyj.vektor.build.unaryPlus
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgClipPath
import com.parsleyj.vektor.document.model.SvgDefs
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSvg
import com.parsleyj.vektor.document.model.SvgSymbol
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.replace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.document.Build

/**
 * Specification for the eight detached "block twin" factories on
 * [Build] — `Build.{g, defs, symbol, clipPath, text, linearGradient,
 * radialGradient, svg}` with a required trailing DSL block. Each builds a
 * DETACHED fragment: a fresh node, fully populated by its block, that is NOT
 * appended to any surrounding scope.
 */
class DetachedFragmentBuildersTest {
    private val red = Color.Resolved(r = 1f, g = 0f, b = 0f, a = 1f)
    private val blue = Color.Resolved(r = 0f, g = 0f, b = 1f, a = 1f)

    @Test
    fun `Build g returns a detached SvgG wrapping its block children`() {
        val group =
            Build.g {
                circle(cx = 1f, cy = 2f, r = 3f)
                rect(x = 0f, y = 0f, width = 4f, height = 5f)
            }
        assertNotNull(actual = group.nodeId)
        assertEquals(
            expected = listOf("SvgCircle", "SvgRect"),
            actual = group.children.map { it::class.simpleName },
        )
        assertIs<SvgCircle>(value = group.children[0])
        assertIs<SvgRect>(value = group.children[1])
    }

    @Test
    fun `Build g builds detached fresh-id fragments not appended to any parent`() {
        val first = Build.g { circle(cx = 0f, cy = 0f, r = 1f) }
        val second = Build.g { circle(cx = 0f, cy = 0f, r = 1f) }
        // Two independent builds yield distinct identities — nothing shared,
        // nothing appended to a surrounding scope.
        assertNotEquals(illegal = first.nodeId, actual = second.nodeId)
    }

    @Test
    fun `Build defs returns a detached SvgDefs wrapping its block children`() {
        val defs = Build.defs { circle(cx = 0f, cy = 0f, r = 1f) }
        assertEquals(expected = listOf(element = "SvgCircle"), actual = defs.children.map { it::class.simpleName })
    }

    @Test
    fun `Build symbol returns a detached SvgSymbol wrapping its block children`() {
        val symbol = Build.symbol { circle(cx = 0f, cy = 0f, r = 1f) }
        assertEquals(expected = listOf(element = "SvgCircle"), actual = symbol.children.map { it::class.simpleName })
    }

    @Test
    fun `Build clipPath returns a detached SvgClipPath wrapping its block children`() {
        val clip = Build.clipPath { rect(x = 0f, y = 0f, width = 4f, height = 5f) }
        assertEquals(expected = listOf(element = "SvgRect"), actual = clip.children.map { it::class.simpleName })
    }

    @Test
    fun `Build svg returns a detached SvgSvg wrapping its block children`() {
        val root =
            Build.svg(viewBox = Rect(x = 0f, y = 0f, width = 50f, height = 50f)) {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 50f, height = 50f), actual = root.viewBox)
        assertEquals(expected = listOf(element = "SvgCircle"), actual = root.children.map { it::class.simpleName })
    }

    @Test
    fun `Build text returns a detached SvgText with the expected runs`() {
        val text =
            Build.text {
                +"hi"
                tspan { +"x" }
            }
        assertEquals(expected = 2, actual = text.runs.size)
        assertEquals(expected = "hi", actual = assertIs<SvgTextRun.Text>(value = text.runs[0]).content)
        val span = assertIs<SvgTextRun.Tspan>(value = text.runs[1])
        assertEquals(expected = "x", actual = assertIs<SvgTextRun.Text>(value = span.runs.single()).content)
    }

    @Test
    fun `Build linearGradient returns a detached gradient with the expected stops`() {
        val gradient =
            Build.linearGradient {
                stop(offset = 0f, color = red)
                stop(offset = 1f, color = blue)
            }
        assertEquals(expected = 2, actual = gradient.stops.size)
        assertEquals(expected = 0f, actual = gradient.stops[0].offset)
        assertEquals(expected = red, actual = gradient.stops[0].stopColor)
        assertEquals(expected = 1f, actual = gradient.stops[1].offset)
        assertEquals(expected = blue, actual = gradient.stops[1].stopColor)
    }

    @Test
    fun `Build radialGradient returns a detached gradient with the expected stops`() {
        val gradient =
            Build.radialGradient {
                stop(offset = 0f, color = red)
                stop(offset = 1f, color = blue)
            }
        assertEquals(expected = 2, actual = gradient.stops.size)
        assertEquals(expected = 0f, actual = gradient.stops[0].offset)
        assertEquals(expected = red, actual = gradient.stops[0].stopColor)
        assertEquals(expected = 1f, actual = gradient.stops[1].offset)
        assertEquals(expected = blue, actual = gradient.stops[1].stopColor)
    }

    @Test
    fun `Build g nests groups`() {
        val outer =
            Build.g {
                g { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        val inner = assertIs<SvgG>(value = outer.children.single())
        assertIs<SvgCircle>(value = inner.children.single())
    }

    @Test
    fun `Build g with an empty block yields empty children`() {
        val group = Build.g {}
        assertTrue(actual = group.children.isEmpty())
    }

    @Test
    fun `Build defs with an empty block yields empty children`() {
        val defs = Build.defs {}
        assertTrue(actual = defs.children.isEmpty())
    }

    @Test
    fun `Build symbol with an empty block yields empty children`() {
        val symbol = Build.symbol {}
        assertTrue(actual = symbol.children.isEmpty())
    }

    @Test
    fun `Build clipPath with an empty block yields empty children`() {
        val clip = Build.clipPath {}
        assertTrue(actual = clip.children.isEmpty())
    }

    @Test
    fun `Build svg with an empty block yields empty children`() {
        val root = Build.svg(viewBox = Rect(x = 0f, y = 0f, width = 50f, height = 50f)) {}
        assertTrue(actual = root.children.isEmpty())
    }

    @Test
    fun `doc append accepts a detached Build g fragment`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val targetId = doc.root.nodeId
        val updated = doc.append(parentId = targetId, child = Build.g { circle(cx = 0f, cy = 0f, r = 1f) })
        val newRoot = assertIs<SvgSvg>(value = updated.findById(id = targetId))
        assertEquals(
            expected = listOf("SvgRect", "SvgG"),
            actual = newRoot.children.map { it::class.simpleName },
        )
        val appended = assertIs<SvgG>(value = newRoot.children[1])
        assertIs<SvgCircle>(value = appended.children.single())
    }

    @Test
    fun `doc replace swaps in a detached Build svg fragment`() {
        val doc =
            Build.document {
                svg(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val rootId = doc.root.nodeId
        val targetId =
            doc.root.children
                .single()
                .nodeId
        val replacement =
            Build.svg(viewBox = Rect(x = 0f, y = 0f, width = 10f, height = 10f)) {
                circle(cx = 0f, cy = 0f, r = 1f)
            }
        val updated = doc.replace(nodeId = targetId, new = replacement)
        val newRoot = assertIs<SvgSvg>(value = updated.findById(id = rootId))
        val nestedSvg = assertIs<SvgSvg>(value = newRoot.children.single())
        assertIs<SvgCircle>(value = nestedSvg.children.single())
    }
}
