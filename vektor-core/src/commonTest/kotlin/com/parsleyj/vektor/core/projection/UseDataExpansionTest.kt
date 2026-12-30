package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull

/**
 * ADR-0025 §3: a `<use>` clone takes the use's identity triple (nodeId, id and
 * data). Descendants keep their own data, and the referent keeps its own.
 */
class UseDataExpansionTest {
    @Test
    fun `an expanded shape use carries the use nodeId and its own data`() {
        lateinit var useNode: SvgUse
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target")
                useNode = use(href = "target", id = "u")
            }
        val edited = setSlots(doc, useNode.nodeId, "a", "target", "b")

        val out = expandedRoot(edited)

        val expanded = assertIs<SvgRect>(out.root.children[1])
        assertEquals(useNode.nodeId, expanded.nodeId)
        assertEquals(mapOf("slot" to "a"), expanded.data)
    }

    @Test
    fun `an expanded group use carries the use nodeId and its own data`() {
        lateinit var useNode: SvgUse
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                g(id = "grp") { circle(cx = 5f, cy = 5f, r = 2f) }
                useNode = use(href = "grp", id = "u")
            }
        val edited = setSlots(doc, useNode.nodeId, "a", "grp", "b")

        val out = expandedRoot(edited)

        val wrapper = assertIs<SvgG>(out.root.children[1])
        assertEquals(useNode.nodeId, wrapper.nodeId)
        assertEquals(mapOf("slot" to "a"), wrapper.data)
    }

    @Test
    fun `a cloned group child keeps its own data`() {
        lateinit var useNode: SvgUse
        lateinit var kid: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                g(id = "grp") { kid = circle(cx = 5f, cy = 5f, r = 2f) }
                useNode = use(href = "grp", id = "u")
            }
        val edited = setSlots(doc, useNode.nodeId, "a", "grp", "b").set(kid.nodeId, Attributes.data("own"), "c")

        val out = expandedRoot(edited)

        val wrapper = assertIs<SvgG>(out.root.children[1])
        val clonedGroup = assertIs<SvgG>(wrapper.children.single())
        val clonedKid = assertIs<SvgCircle>(clonedGroup.children.single())
        assertEquals(mapOf("own" to "c"), clonedKid.data)
    }

    @Test
    fun `the referent keeps its own data after expansion`() {
        lateinit var useNode: SvgUse
        val doc =
            svgDoc(viewBox = Rect(0f, 0f, 100f, 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target")
                useNode = use(href = "target", id = "u")
            }
        val edited = setSlots(doc, useNode.nodeId, "a", "target", "b")

        val out = expandedRoot(edited)

        assertEquals(mapOf("slot" to "b"), assertNotNull(out.getElementById("target")).data)
    }
}

/** Give the `<use>` and its referent the `slot` data entries used by the assertions. */
private fun setSlots(
    doc: SvgDocument,
    useId: NodeId,
    useSlot: String,
    targetId: String,
    targetSlot: String,
): SvgDocument =
    doc
        .set(useId, Attributes.data("slot"), useSlot)
        .set(targetId, Attributes.data("slot"), targetSlot)

/** Run the real `<use>` expansion over [doc] and return the resulting document. */
private fun expandedRoot(doc: SvgDocument): SvgDocument = InliningExpandUses()(doc) { }
