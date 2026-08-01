package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.get
import com.parsleyj.vektor.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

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
        assertIs<SvgRect>(doc.getElementById("r"))
        assertIs<SvgG>(doc.getElementById("grp"))
        assertIs<SvgCircle>(doc.getElementById("c"))
        assertNull(doc.getElementById("missing"))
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
        assertEquals(1f, assertIs<SvgRect>(doc.getElementById("dup")).width)
    }

    @Test
    fun `id defaults to null on minted nodes`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f) }
            }
        assertNull(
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
        val target = minted.let(::assertNotNull)
        val updated = doc.set(target.nodeId, SvgCircle.R, 9f)
        assertEquals(9f, assertIs<SvgCircle>(updated.getElementById("c")).r)
    }

    // --- string-id overloads (issue #80) ---

    @Test
    fun `set by string id updates the node and round-trips through get`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 5f, id = "c") }
            }
        val updated = doc.set("c", SvgCircle.R, 9f)
        assertEquals(9f, updated.get("c", SvgCircle.R))
        assertEquals(9f, assertIs<SvgCircle>(updated.getElementById("c")).r)
    }

    @Test
    fun `get by string id reads the current attribute value`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 7f, id = "c") }
            }
        assertEquals(7f, doc.get("c", SvgCircle.R))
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
        val originalSibling = sibling.let(::assertNotNull)
        val updated = doc.set("a", SvgCircle.R, 9f)
        val siblingAfter = assertIs<SvgRect>(updated.getElementById("b"))
        assertSame(originalSibling, siblingAfter, "untouched sibling must be the same reference")
    }

    @Test
    fun `set with a missing string id throws IllegalArgumentException`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, id = "c") }
            }
        assertFailsWith<IllegalArgumentException> { doc.set("nope", SvgCircle.R, 1f) }
    }

    @Test
    fun `get with a missing string id throws IllegalArgumentException`() {
        val doc =
            Build.document {
                svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f, id = "c") }
            }
        assertFailsWith<IllegalArgumentException> { doc.get("nope", SvgCircle.R) }
    }

    @Test
    fun `set with a wrong-typed attribute throws IllegalArgumentException, not ClassCastException`() {
        // #298: the accessor kernel must prove the receiver type via
        // Attribute.narrow — an erased cast would let the SvgRect through
        // and blow up inside the setter lambda as a ClassCastException.
        val doc =
            Build.document {
                svg(viewBox = null) { rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "r") }
            }
        assertFailsWith<IllegalArgumentException> { doc.set("r", SvgCircle.R, 1f) }
    }

    @Test
    fun `get with a wrong-typed attribute throws IllegalArgumentException, not ClassCastException`() {
        // #298: same proof on the read side.
        val doc =
            Build.document {
                svg(viewBox = null) { rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "r") }
            }
        assertFailsWith<IllegalArgumentException> { doc.get("r", SvgCircle.R) }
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
        val updated = doc.set("dup", SvgRect.Width, 99f)
        val firstWidth = assertIs<SvgRect>(updated.getElementById("dup")).width
        assertEquals(99f, firstWidth)
    }
}
