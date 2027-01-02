package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.model.internal.domain.attribute
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.document.parentOf
import com.parsleyj.vektor.document.remove
import com.parsleyj.vektor.document.replace
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import com.parsleyj.vektor.build.document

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
        val updated = doc.set(svgId = "a", attr = SvgRect.Width, value = 9f)
        assertSame(expected = before, actual = updated.elementsById)
        assertEquals(expected = 9f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "a")).width)
    }

    @Test
    fun `set that changes the id moves the id to the node and drops the old one`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "a") }
            }
        val target = minted.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val updated = doc.set(id = target.nodeId, attr = idAttribute, value = "b")
        assertNull(actual = updated.getElementById(svgId = "a"))
        assertEquals(
            expected = target.nodeId,
            actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "b")).nodeId,
        )
    }

    @Test
    fun `replace with the same id re-points the id to the new node`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "g") }
            }
        val target = minted.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "g"))
        val replacement = idRect(id = "g", width = 9f)
        val updated = doc.replace(nodeId = target.nodeId, new = replacement)
        assertEquals(expected = replacement.nodeId, actual = updated.elementsById["g"])
        assertEquals(expected = 9f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "g")).width)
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
        val target = group.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val replacement =
            Build.g(
                children = persistentListOf(idRect(id = "a", width = 8f), idRect(id = "a", width = 9f)),
            )
        val updated = doc.replace(nodeId = target.nodeId, new = replacement)
        assertEquals(expected = 8f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "a")).width)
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
        val target = group.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val updated =
            doc.replace(
                nodeId = target.nodeId,
                new = Build.g(children = persistentListOf(idRect(id = "a", width = 5f))),
            )
        assertEquals(expected = 1f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "a")).width)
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
        val target = group.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val updated =
            doc.replace(
                nodeId = target.nodeId,
                new = Build.g(children = persistentListOf(idRect(id = "a", width = 5f))),
            )
        assertEquals(expected = 5f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "a")).width)
    }

    @Test
    fun `replace with different ids drops the old id and resolves the new one`() {
        var minted: SvgRect? = null
        val doc =
            Build.document {
                svg(viewBox = null) { minted = rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "x") }
            }
        val target = minted.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "x"))
        val updated = doc.replace(nodeId = target.nodeId, new = idRect(id = "y", width = 9f))
        assertNull(actual = updated.getElementById(svgId = "x"))
        assertEquals(expected = 9f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "y")).width)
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
        val target = minted.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "r"))
        val updated = doc.remove(nodeId = target.nodeId)
        assertNull(actual = updated.getElementById(svgId = "r"))
        assertEquals(expected = 2f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "s")).width)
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
        val target = first.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val updated = doc.remove(nodeId = target.nodeId)
        assertEquals(expected = 2f, actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "a")).width)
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
        val target = dest.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "a"))
        val appended = idRect(id = "n", width = 3f)
        val updated = doc.append(parentId = target.nodeId, child = appended)
        assertEquals(
            expected = appended.nodeId,
            actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "n")).nodeId,
        )
        assertNotNull(actual = updated.getElementById(svgId = "a"))
        assertEquals(expected = "dst", actual = assertIs<SvgG>(value = updated.getElementById(svgId = "dst")).id)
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
        val target = dest.let(block = ::assertNotNull)
        val node = moved.let(block = ::assertNotNull)
        assertNotNull(actual = doc.getElementById(svgId = "r"))
        val updated = doc.move(nodeId = node.nodeId, parentId = target.nodeId, index = 0)
        assertEquals(
            expected = node.nodeId,
            actual = assertIs<SvgRect>(value = updated.getElementById(svgId = "r")).nodeId,
        )
        assertEquals(expected = target.nodeId, actual = updated.parentOf(nodeId = node.nodeId)?.nodeId)
    }

    private fun idRect(
        id: String,
        width: Float,
    ): SvgRect = Build.rect(x = 0f, y = 0f, width = width, height = 1f, id = id)
}
