package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * The SVG-id index survives edits that cannot change which node an id resolves to, and is
 * rebuilt (or re-pointed) for edits that can. Edits that keep the index are the per-frame
 * path of animated demos, so the carry is asserted by instance identity.
 */
class SvgIdIndexCarryTest {
    @Test
    fun `set of a non-id attribute carries the id index unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 5f, id = "c")
                    rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "r")
                }
            }
        val before = doc.elementsById
        val updated = doc.set("c", SvgCircle.R, 9f)
        assertSame(before, updated.elementsById)
        assertEquals(9f, assertIs<SvgCircle>(updated.getElementById("c")).r)
    }

    @Test
    fun `replacing a node with one carrying the same id resolves the id to the new node`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g")
                }
            }
        val target = minted.let(::assertNotNull)
        val replacement = Build.rect(x = 0f, y = 0f, width = 9f, height = 9f, id = "g")
        val updated = doc.replace(target.nodeId, replacement)
        assertEquals(9f, assertIs<SvgRect>(updated.getElementById("g")).width)
    }

    @Test
    fun `removing a subtree without ids carries the id index unchanged`() {
        var group: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    circle(cx = 0f, cy = 0f, r = 5f, id = "c")
                    group = g { rect(x = 0f, y = 0f, width = 1f, height = 1f) }
                }
            }
        val before = doc.elementsById
        val target = group.let(::assertNotNull)
        val updated = doc.remove(target.nodeId)
        assertSame(before, updated.elementsById)
        assertIs<SvgCircle>(updated.getElementById("c"))
    }
}
