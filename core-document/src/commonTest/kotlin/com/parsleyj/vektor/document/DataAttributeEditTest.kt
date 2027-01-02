package com.parsleyj.vektor.document

import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgRect
import kotlinx.collections.immutable.persistentMapOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import com.parsleyj.vektor.build.document

/** ADR-0025 §2: the `data-*` lenses through the `set`/`get` edit API. */
class DataAttributeEditTest {
    @Test
    fun `data set and get work through the svg id overload`() {
        val doc = panelDocument().set(svgId = "image-1", attr = Attributes.data(name = "panel"), value = "3")
        assertEquals(expected = "3", actual = doc.get(svgId = "image-1", attr = Attributes.data(name = "panel")))
    }

    @Test
    fun `data set and get work through the NodeId overload`() {
        val doc = panelDocument()
        val nodeId = assertNotNull(actual = doc.getElementById(svgId = "image-1")).nodeId
        val edited = doc.set(id = nodeId, attr = Attributes.data(name = "panel"), value = "4")
        assertEquals(expected = "4", actual = edited.get(id = nodeId, attr = Attributes.data(name = "panel")))
    }

    @Test
    fun `setting null removes the entry`() {
        val doc = panelDocument().set(svgId = "image-1", attr = Attributes.data(name = "panel"), value = "2")
        val removed = doc.set(svgId = "image-1", attr = Attributes.data(name = "panel"), value = null)
        assertNull(actual = removed.get(svgId = "image-1", attr = Attributes.data(name = "panel")))
        assertEquals(
            expected = emptyMap(),
            actual = assertNotNull(actual = removed.getElementById(svgId = "image-1")).data,
        )
    }

    @Test
    fun `removing an absent key returns the same node instance`() {
        val doc = panelDocument()
        val before = assertNotNull(actual = doc.getElementById(svgId = "image-1"))
        val after = doc.set(svgId = "image-1", attr = Attributes.data(name = "missing"), value = null)
        assertSame(expected = before, actual = assertNotNull(actual = after.getElementById(svgId = "image-1")))
    }

    @Test
    fun `editing one key keeps the other keys the nodeId and the other fields`() {
        val base =
            panelDocument().set(
                svgId = "image-1",
                attr = Attributes.Data,
                value =
                    persistentMapOf(
                        "a" to "1",
                        "b" to "2",
                    ),
            )
        val before = assertIs<SvgRect>(value = assertNotNull(actual = base.getElementById(svgId = "image-1")))
        val edited = base.set(svgId = "image-1", attr = Attributes.data(name = "a"), value = "9")
        val after = assertIs<SvgRect>(value = assertNotNull(actual = edited.getElementById(svgId = "image-1")))
        assertEquals(expected = mapOf("a" to "9", "b" to "2"), actual = after.data)
        assertEquals(expected = before.nodeId, actual = after.nodeId)
        assertEquals(expected = before.width, actual = after.width)
        assertEquals(expected = before.height, actual = after.height)
    }

    @Test
    fun `Attributes Data replaces the whole map`() {
        val doc = panelDocument().set(svgId = "image-1", attr = Attributes.data(name = "old"), value = "x")
        val replaced = doc.set(svgId = "image-1", attr = Attributes.Data, value = persistentMapOf("new" to "y"))
        assertEquals(
            expected = persistentMapOf("new" to "y"),
            actual = assertNotNull(actual = replaced.getElementById(svgId = "image-1")).data,
        )
    }

    @Test
    fun `sibling subtrees are the same instances after a data edit`() {
        val doc = panelDocument()
        val sibling = assertNotNull(actual = doc.getElementById(svgId = "image-2"))
        val edited = doc.set(svgId = "image-1", attr = Attributes.data(name = "panel"), value = "5")
        assertSame(expected = sibling, actual = assertNotNull(actual = edited.getElementById(svgId = "image-2")))
    }

    @Test
    fun `an empty data name is rejected`() {
        assertFailsWith<IllegalArgumentException> { Attributes.data(name = "") }
    }
}

/** Two rects with SVG ids `image-1` and `image-2`, and no data attributes yet. */
private fun panelDocument(): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "image-1")
            rect(x = 2f, y = 0f, width = 1f, height = 1f, id = "image-2")
        }
    }
