package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.use
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.document.set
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
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target")
                useNode = use(href = "target", id = "u")
            }
        val edited = setSlots(doc = doc, useId = useNode.nodeId, useSlot = "a", targetId = "target", targetSlot = "b")

        val out = expandedRoot(doc = edited)

        val expanded = assertIs<SvgRect>(value = out.root.children[1])
        assertEquals(expected = useNode.nodeId, actual = expanded.nodeId)
        assertEquals(expected = mapOf(pair = "slot" to "a"), actual = expanded.data)
    }

    @Test
    fun `an expanded group use carries the use nodeId and its own data`() {
        lateinit var useNode: SvgUse
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                g(id = "grp") { circle(cx = 5f, cy = 5f, r = 2f) }
                useNode = use(href = "grp", id = "u")
            }
        val edited = setSlots(doc = doc, useId = useNode.nodeId, useSlot = "a", targetId = "grp", targetSlot = "b")

        val out = expandedRoot(doc = edited)

        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        assertEquals(expected = useNode.nodeId, actual = wrapper.nodeId)
        assertEquals(expected = mapOf(pair = "slot" to "a"), actual = wrapper.data)
    }

    @Test
    fun `a cloned group child keeps its own data`() {
        lateinit var useNode: SvgUse
        lateinit var kid: SvgCircle
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                g(id = "grp") { kid = circle(cx = 5f, cy = 5f, r = 2f) }
                useNode = use(href = "grp", id = "u")
            }
        val edited =
            setSlots(
                doc = doc,
                useId = useNode.nodeId,
                useSlot = "a",
                targetId = "grp",
                targetSlot = "b",
            ).set(id = kid.nodeId, attr = Attributes.data(name = "own"), value = "c")

        val out = expandedRoot(doc = edited)

        val wrapper = assertIs<SvgG>(value = out.root.children[1])
        val clonedGroup = assertIs<SvgG>(value = wrapper.children.single())
        val clonedKid = assertIs<SvgCircle>(value = clonedGroup.children.single())
        assertEquals(expected = mapOf(pair = "own" to "c"), actual = clonedKid.data)
    }

    @Test
    fun `the referent keeps its own data after expansion`() {
        lateinit var useNode: SvgUse
        val doc =
            svgDoc(viewBox = Rect(x = 0f, y = 0f, width = 100f, height = 100f)) {
                rect(x = 0f, y = 0f, width = 10f, height = 10f, id = "target")
                useNode = use(href = "target", id = "u")
            }
        val edited = setSlots(doc = doc, useId = useNode.nodeId, useSlot = "a", targetId = "target", targetSlot = "b")

        val out = expandedRoot(doc = edited)

        assertEquals(
            expected = mapOf(pair = "slot" to "b"),
            actual = assertNotNull(actual = out.getElementById(svgId = "target")).data,
        )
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
        .set(id = useId, attr = Attributes.data(name = "slot"), value = useSlot)
        .set(svgId = targetId, attr = Attributes.data(name = "slot"), value = targetSlot)

/** Run the real `<use>` expansion over [doc] and return the resulting document. */
private fun expandedRoot(doc: SvgDocument): SvgDocument = InliningExpandUses()(doc = doc) { }
