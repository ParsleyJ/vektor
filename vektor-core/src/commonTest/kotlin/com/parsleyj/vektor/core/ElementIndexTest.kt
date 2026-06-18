package com.parsleyj.vektor.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
                    add(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r"))
                    g(id = "grp") {
                        add(Build.circle(cx = 0f, cy = 0f, r = 1f, id = "c"))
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
                    add(Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "dup"))
                    add(Build.rect(x = 0f, y = 0f, width = 2f, height = 2f, id = "dup"))
                }
            }
        assertEquals(1f, assertIs<SvgRect>(doc.getElementById("dup")).width)
    }

    @Test
    fun `id defaults to null on minted nodes`() {
        val doc =
            Build.document {
                svg(viewBox = null) { add(Build.circle(cx = 0f, cy = 0f, r = 1f)) }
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
                svg(viewBox = null) {
                    val c = Build.circle(cx = 0f, cy = 0f, r = 1f, id = "c")
                    add(c)
                    minted = c
                }
            }
        val target = minted.let(::assertNotNull)
        val updated = doc.set(target.nodeId, SvgCircle.R, 9f)
        assertEquals(9f, assertIs<SvgCircle>(updated.getElementById("c")).r)
    }
}
