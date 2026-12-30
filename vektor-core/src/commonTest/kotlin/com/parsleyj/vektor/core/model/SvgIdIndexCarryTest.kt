package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.append
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.model.internal.domain.attribute
import com.parsleyj.vektor.move
import com.parsleyj.vektor.parentOf
import com.parsleyj.vektor.remove
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * The SVG-id index after each edit kernel. The index is carried over when an edit cannot change which
 * NodeId an id resolves to, and rebuilt otherwise; these tests pin both sides and the first-wins rule.
 */
class SvgIdIndexCarryTest {
    private val idAttribute: Attribute<SvgRect, String> =
        attribute(
            get = { node -> node.id ?: "" },
            set = { node, value -> node.copy(id = value) },
        )

    @Test
    fun `set of a non-id attribute carries the id index unchanged`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a")
                    rect(x = 0f, y = 0f, width = 3f, height = 3f, id = "b")
                }
            }
        val before = doc.elementsById
        val updated = doc.set("a", SvgRect.Width, 9f)
        assertSame(before, updated.elementsById)
        assertEquals(9f, assertIs<SvgRect>(updated.getElementById("a")).width)
    }

    @Test
    fun `set that changes the id moves the id to the node and drops the old one`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a") }
            }
        val target = minted.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val updated = doc.set(target.nodeId, idAttribute, "b")
        assertNull(updated.getElementById("a"))
        assertEquals(target.nodeId, assertIs<SvgRect>(updated.getElementById("b")).nodeId)
    }

    @Test
    fun `replace with the same id re-points the id to the new node`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g") }
            }
        val target = minted.let(::assertNotNull)
        assertNotNull(doc.getElementById("g"))
        val replacement = idRect("g", 9f)
        val updated = doc.replace(target.nodeId, replacement)
        assertEquals(replacement.nodeId, updated.elementsById["g"])
        assertEquals(9f, assertIs<SvgRect>(updated.getElementById("g")).width)
    }

    @Test
    fun `replace of a subtree with duplicate ids resolves the id to the new first occurrence`() {
        var group: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    group =
                        g {
                            rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a")
                            rect(x = 0f, y = 0f, width = 2f, height = 1f, id = "a")
                        }
                }
            }
        val target = group.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val replacement =
            Build.g(
                children = persistentListOf(idRect("a", 8f), idRect("a", 9f)),
            )
        val updated = doc.replace(target.nodeId, replacement)
        assertEquals(8f, assertIs<SvgRect>(updated.getElementById("a")).width)
    }

    @Test
    fun `replace keeps the first occurrence of a duplicate id when the first lies outside the subtree`() {
        var group: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a")
                    group = g { rect(x = 0f, y = 0f, width = 2f, height = 1f, id = "a") }
                }
            }
        val target = group.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val updated = doc.replace(target.nodeId, Build.g(children = persistentListOf(idRect("a", 5f))))
        assertEquals(1f, assertIs<SvgRect>(updated.getElementById("a")).width)
    }

    @Test
    fun `replace of the first occurrence inside the subtree re-points the id to the replacement`() {
        var group: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    group = g { rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a") }
                    rect(x = 0f, y = 0f, width = 2f, height = 1f, id = "a")
                }
            }
        val target = group.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val updated = doc.replace(target.nodeId, Build.g(children = persistentListOf(idRect("a", 5f))))
        assertEquals(5f, assertIs<SvgRect>(updated.getElementById("a")).width)
    }

    @Test
    fun `replace with different ids drops the old id and resolves the new one`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "x") }
            }
        val target = minted.let(::assertNotNull)
        assertNotNull(doc.getElementById("x"))
        val updated = doc.replace(target.nodeId, idRect("y", 9f))
        assertNull(updated.getElementById("x"))
        assertEquals(9f, assertIs<SvgRect>(updated.getElementById("y")).width)
    }

    @Test
    fun `removing a node with an id drops the id and keeps the other ids`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "r")
                    rect(x = 0f, y = 0f, width = 2f, height = 1f, id = "s")
                }
            }
        val target = minted.let(::assertNotNull)
        assertNotNull(doc.getElementById("r"))
        val updated = doc.remove(target.nodeId)
        assertNull(updated.getElementById("r"))
        assertEquals(2f, assertIs<SvgRect>(updated.getElementById("s")).width)
    }

    @Test
    fun `removing the first of two duplicate ids promotes the second occurrence`() {
        var first: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    first = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a")
                    rect(x = 0f, y = 0f, width = 2f, height = 1f, id = "a")
                }
            }
        val target = first.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val updated = doc.remove(target.nodeId)
        assertEquals(2f, assertIs<SvgRect>(updated.getElementById("a")).width)
    }

    @Test
    fun `appending a node with an id resolves the id and keeps existing ids`() {
        var dest: SvgG? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    dest = g(id = "dst") {}
                    rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a")
                }
            }
        val target = dest.let(::assertNotNull)
        assertNotNull(doc.getElementById("a"))
        val appended = idRect("n", 3f)
        val updated = doc.append(target.nodeId, appended)
        assertEquals(appended.nodeId, assertIs<SvgRect>(updated.getElementById("n")).nodeId)
        assertNotNull(updated.getElementById("a"))
        assertEquals("dst", assertIs<SvgG>(updated.getElementById("dst")).id)
    }

    @Test
    fun `moving a node with an id keeps its id resolvable under the new parent`() {
        var dest: SvgG? = null
        var moved: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) {
                    dest = g(id = "dst") {}
                    g(id = "src") {
                        moved = rect(x = 0f, y = 0f, width = 4f, height = 1f, id = "r")
                    }
                }
            }
        val target = dest.let(::assertNotNull)
        val node = moved.let(::assertNotNull)
        assertNotNull(doc.getElementById("r"))
        val updated = doc.move(node.nodeId, target.nodeId, 0)
        assertEquals(node.nodeId, assertIs<SvgRect>(updated.getElementById("r")).nodeId)
        assertEquals(target.nodeId, updated.parentOf(node.nodeId)?.nodeId)
    }

    private fun idRect(
        id: String,
        width: Float,
    ): SvgRect = Build.rect(x = 0f, y = 0f, width = width, height = 1f, id = id)
}
