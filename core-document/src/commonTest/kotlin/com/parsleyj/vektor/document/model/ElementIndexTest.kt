package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import com.parsleyj.vektor.build.document

/**
 * The document-wide SVG string-id surface (batch foundation): every
 * node kind carries an optional `id=`, [SvgDocument.getElementById]
 * resolves through a lazy first-occurrence-wins index, and mutations
 * (which mint new documents) see fresh index state.
 */
class ElementIndexTest {
    @Test
    fun `nodes of any kind can carry an SVG id and be found by it`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r")
                    g(id = "grp") {
                        circle(cx = 0f, cy = 0f, r = 1f, id = "c")
                    }
                }
            }
        assertIs<SvgRect>(value = doc.getElementById(svgId = "r"))
        assertIs<SvgG>(value = doc.getElementById(svgId = "grp"))
        assertIs<SvgCircle>(value = doc.getElementById(svgId = "c"))
        assertNull(actual = doc.getElementById(svgId = "missing"))
    }

    @Test
    fun `duplicate ids resolve to the first occurrence in document order`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "dup")
                    rect(x = 0f, y = 0f, width = 2f, height = 2f, id = "dup")
                }
            }
        assertEquals(expected = 1f, actual = assertIs<SvgRect>(value = doc.getElementById(svgId = "dup")).width)
    }

    @Test
    fun `id defaults to null on minted nodes`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        assertNull(
            actual =
                doc.root.children
                    .single()
                    .id,
        )
    }

    @Test
    fun `index reflects mutation rebuilds`() {
        var minted: SvgCircle? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = circle(cx = 0f, cy = 0f, r = 1f, id = "c") }
            }
        val target = minted.let(block = ::assertNotNull)
        val updated = doc.set(id = target.nodeId, attr = SvgCircle.R, value = 9f)
        assertEquals(expected = 9f, actual = assertIs<SvgCircle>(value = updated.getElementById(svgId = "c")).r)
    }

    // --- string-id overloads ---

    @Test
    fun `set by string id updates the node and round-trips through get`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 5f, id = "c") }
            }
        val updated = doc.set(svgId = "c", attr = SvgCircle.R, value = 9f)
        assertEquals(expected = 9f, actual = updated.get(svgId = "c", attr = SvgCircle.R))
        assertEquals(expected = 9f, actual = assertIs<SvgCircle>(value = updated.getElementById(svgId = "c")).r)
    }

    @Test
    fun `get by string id reads the current attribute value`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 7f, id = "c") }
            }
        assertEquals(expected = 7f, actual = doc.get(svgId = "c", attr = SvgCircle.R))
    }

    @Test
    fun `set by string id preserves structural sharing of untouched siblings`() {
        var sibling: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 5f, id = "a")
                    sibling = rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "b")
                }
            }
        val originalSibling = sibling.let(block = ::assertNotNull)
        val updated = doc.set(svgId = "a", attr = SvgCircle.R, value = 9f)
        val siblingAfter = assertIs<SvgRect>(value = updated.getElementById(svgId = "b"))
        assertSame(
            expected = originalSibling,
            actual = siblingAfter,
            message = "untouched sibling must be the same reference",
        )
    }

    @Test
    fun `set with a missing string id throws IllegalArgumentException`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, id = "c") }
            }
        assertFailsWith<IllegalArgumentException> { doc.set(svgId = "nope", attr = SvgCircle.R, value = 1f) }
    }

    @Test
    fun `get with a missing string id throws IllegalArgumentException`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, id = "c") }
            }
        assertFailsWith<IllegalArgumentException> { doc.get(svgId = "nope", attr = SvgCircle.R) }
    }

    @Test
    fun `set with a wrong-typed attribute throws IllegalArgumentException not ClassCastException`() {
        // The accessor kernel must prove the receiver type via
        // Attribute.narrow — an erased cast would let the SvgRect through
        // and blow up inside the setter lambda as a ClassCastException.
        val doc =
            Build.document {
                svg(viewBox = null) { rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "r") }
            }
        assertFailsWith<IllegalArgumentException> { doc.set(svgId = "r", attr = SvgCircle.R, value = 1f) }
    }

    @Test
    fun `get with a wrong-typed attribute throws IllegalArgumentException not ClassCastException`() {
        // Same proof on the read side.
        val doc =
            Build.document {
                svg(viewBox = null) { rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "r") }
            }
        assertFailsWith<IllegalArgumentException> { doc.get(svgId = "r", attr = SvgCircle.R) }
    }

    @Test
    fun `set on a duplicated string id updates the first occurrence`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "dup")
                    rect(x = 0f, y = 0f, width = 2f, height = 2f, id = "dup")
                }
            }
        val updated = doc.set(svgId = "dup", attr = SvgRect.Width, value = 99f)
        val firstWidth = assertIs<SvgRect>(value = updated.getElementById(svgId = "dup")).width
        assertEquals(expected = 99f, actual = firstWidth)
    }
}
