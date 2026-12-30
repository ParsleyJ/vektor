package com.parsleyj.vektor

import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgRect
import kotlinx.collections.immutable.persistentMapOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

/** ADR-0025 §2: the `data-*` lenses through the `set`/`get` edit API. */
class DataAttributeEditTest {
    @Test
    fun `data set and get work through the svg id overload`() {
        val doc = panelDocument().set("image-1", Attributes.data("panel"), "3")
        assertEquals("3", doc.get("image-1", Attributes.data("panel")))
    }

    @Test
    fun `data set and get work through the NodeId overload`() {
        val doc = panelDocument()
        val nodeId = assertNotNull(doc.getElementById("image-1")).nodeId
        val edited = doc.set(nodeId, Attributes.data("panel"), "4")
        assertEquals("4", edited.get(nodeId, Attributes.data("panel")))
    }

    @Test
    fun `setting null removes the entry`() {
        val doc = panelDocument().set("image-1", Attributes.data("panel"), "2")
        val removed = doc.set("image-1", Attributes.data("panel"), null)
        assertNull(removed.get("image-1", Attributes.data("panel")))
        assertEquals(emptyMap(), assertNotNull(removed.getElementById("image-1")).data)
    }

    @Test
    fun `removing an absent key returns the same node instance`() {
        val doc = panelDocument()
        val before = assertNotNull(doc.getElementById("image-1"))
        val after = doc.set("image-1", Attributes.data("missing"), null)
        assertSame(before, assertNotNull(after.getElementById("image-1")))
    }

    @Test
    fun `editing one key keeps the other keys the nodeId and the other fields`() {
        val base = panelDocument().set("image-1", Attributes.Data, persistentMapOf("a" to "1", "b" to "2"))
        val before = assertIs<SvgRect>(assertNotNull(base.getElementById("image-1")))
        val edited = base.set("image-1", Attributes.data("a"), "9")
        val after = assertIs<SvgRect>(assertNotNull(edited.getElementById("image-1")))
        assertEquals(mapOf("a" to "9", "b" to "2"), after.data)
        assertEquals(before.nodeId, after.nodeId)
        assertEquals(before.width, after.width)
        assertEquals(before.height, after.height)
    }

    @Test
    fun `Attributes Data replaces the whole map`() {
        val doc = panelDocument().set("image-1", Attributes.data("old"), "x")
        val replaced = doc.set("image-1", Attributes.Data, persistentMapOf("new" to "y"))
        assertEquals(persistentMapOf("new" to "y"), assertNotNull(replaced.getElementById("image-1")).data)
    }

    @Test
    fun `sibling subtrees are the same instances after a data edit`() {
        val doc = panelDocument()
        val sibling = assertNotNull(doc.getElementById("image-2"))
        val edited = doc.set("image-1", Attributes.data("panel"), "5")
        assertSame(sibling, assertNotNull(edited.getElementById("image-2")))
    }

    @Test
    fun `an empty data name is rejected`() {
        assertFailsWith<IllegalArgumentException> { Attributes.data("") }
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
