package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.MaskType
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.ClipPathValue
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.set
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextClipProjectionTest {
    private val letters = Build.text(x = 12f, y = 44f, id = "letters", runs = persistentListOf(SvgTextRun.Text("AB")))
    private val clip = Build.clipPath(persistentListOf(letters), id = "c")
    private val subject = Build.rect(0f, 0f, 100f, 80f, style = Style(clipPath = ClipPathValue.Ref("c")), id = "subject")

    @Test
    fun `editing a clip text redraws the same referencing element with the new letters`() {
        val doc = svgDocOf(clip, subject)
        val edited = doc.set("letters", SvgText.Runs, persistentListOf(SvgTextRun.Text("WY")))
        val observed =
            listOf(doc, edited).map { version ->
                buildList {
                    VektorPipeline.renderTree(version).forEachNode(descendMaskContent = true) { node ->
                        if (node is TextLike) {
                            addAll(node.runs.map { it.content })
                        }
                    }
                }
            }
        assertEquals(listOf(listOf("AB"), listOf("WY")), observed)
    }

    @Test
    fun `text clip hits within the letter box and rejects the rest of the subject`() {
        val tree = VektorPipeline.renderTree(svgDocOf(clip, subject))
        assertEquals(subject.nodeId, tree.hitTest(Point(17f, 40f)))
        assertNull(tree.hitTest(Point(90f, 40f)))
    }

    @Test
    fun `a text clip keeps the subject bounds for intrinsic size and replacement slots`() {
        val doc = svgDocOf(clip, subject)
        val box = Rect(0f, 0f, 100f, 80f)
        val replacement = NodeId.mint()
        val above = NodeId.mint()
        val tree = VektorPipeline.renderTree(doc)
        assertEquals(box, VektorPipeline.intrinsicBounds(doc))
        val replaced = tree.spliceSlots(listOf(SlotSplice(replacement, SpliceAnchor.Replace(subject.nodeId), 0, 0, unclipped = false)))
        assertEquals(box, replaced.elementBoxes[replacement])
        assertEquals(replacement, replaced.tree.hitTest(Point(17f, 40f)))
        assertNull(replaced.tree.hitTest(Point(90f, 40f)))
        val topped = tree.spliceSlots(listOf(SlotSplice(above, SpliceAnchor.TopOf(subject.nodeId), 0, 0, unclipped = false)))
        assertTrue(topped.tree.anyNode { it is SlotMarker && it.nodeId == above })
        assertFalse(
            topped.tree.anyNode { it is Container && it.mask != null && it.children.anyNode { child -> child.nodeId == above } },
        )
    }

    @Test
    fun `copies of clip text and their mask wrappers stop at the reference budget`() {
        val issues = IssueRecorder()
        val targets = Array(30) { subject.copy(nodeId = NodeId.mint(), id = null) }
        val tree = VektorPipeline.renderTree(svgDocOf(clip, *targets), onIssue = issues::report, maxCreatedElements = 10)
        var clipCount = 0
        tree.forEachNode { node ->
            if (node is Container && node.mask?.maskType == MaskType.ALPHA) {
                clipCount++
            }
        }
        issues.assertCount(1)
        issues.assertAny(severity = Severity.Error, messageContains = "maxCreatedElements")
        assertTrue(clipCount in 1..6)
    }
}
