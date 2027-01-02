package com.parsleyj.vektor.shared.project.domain

import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.projection.hitTestAll
import com.parsleyj.vektor.core.projection.spliceSlots
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.MaskType
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.internal.domain.withId
import com.parsleyj.vektor.document.model.internal.domain.withNodeId
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.SlotMarker
import com.parsleyj.vektor.scene.projection.TextLike
import com.parsleyj.vektor.scene.projection.anyNode
import com.parsleyj.vektor.scene.projection.forEachNode
import com.parsleyj.vektor.testsupport.IssueRecorder
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextClipProjectionTest {
    private val letters =
        Build.text(
            x = 12f,
            y = 44f,
            id = "letters",
            runs = persistentListOf(SvgTextRun.Text(content = "AB")),
        )
    private val clip = Build.clipPath(children = persistentListOf(letters), id = "c")
    private val subject =
        Build.rect(
            x = 0f,
            y = 0f,
            width = 100f,
            height = 80f,
            style = Style(clipPath = ClipPathValue.Ref(id = "c")),
            id = "subject",
        )

    @Test
    fun `editing a clip text redraws the same referencing element with the new letters`() {
        val doc = svgDocOf(clip, subject)
        val edited =
            doc.set(
                svgId = "letters",
                attr = SvgText.Runs,
                value = persistentListOf(SvgTextRun.Text(content = "WY")),
            )
        val observed =
            listOf(doc, edited).map { version ->
                buildList {
                    defaultPipeline.renderTree(document = version).forEachNode(descendMaskContent = true) { node ->
                        if (node is TextLike) {
                            addAll(elements = node.runs.map { it.content })
                        }
                    }
                }
            }
        assertEquals(expected = listOf(listOf(element = "AB"), listOf(element = "WY")), actual = observed)
    }

    @Test
    fun `text clip hits within the letter box and rejects the rest of the subject`() {
        val tree = defaultPipeline.renderTree(document = svgDocOf(clip, subject))
        assertEquals(expected = subject.nodeId, actual = tree.hitTest(point = Point(x = 17f, y = 40f)))
        assertNull(actual = tree.hitTest(point = Point(x = 90f, y = 40f)))
    }

    @Test
    fun `a text clip keeps the subject bounds for intrinsic size and replacement slots`() {
        val doc = svgDocOf(clip, subject)
        val box = Rect(x = 0f, y = 0f, width = 100f, height = 80f)
        val replacement = NodeId.mint()
        val above = NodeId.mint()
        val tree = defaultPipeline.renderTree(document = doc)
        assertEquals(expected = box, actual = defaultPipeline.intrinsicBounds(document = doc))
        val replaced =
            tree.spliceSlots(
                slots =
                    listOf(
                        element =
                            SlotSplice(
                                markerId = replacement,
                                anchor = SpliceAnchor.Replace(target = subject.nodeId),
                                order = 0,
                                declarationIndex = 0,
                                unclipped = false,
                            ),
                    ),
            )
        assertEquals(expected = box, actual = replaced.elementBoxes[replacement])
        assertEquals(expected = replacement, actual = replaced.tree.hitTest(point = Point(x = 17f, y = 40f)))
        assertNull(actual = replaced.tree.hitTest(point = Point(x = 90f, y = 40f)))
        val topped =
            tree.spliceSlots(
                slots =
                    listOf(
                        element =
                            SlotSplice(
                                markerId = above,
                                anchor = SpliceAnchor.TopOf(group = subject.nodeId),
                                order = 0,
                                declarationIndex = 0,
                                unclipped = false,
                            ),
                    ),
            )
        assertTrue(actual = topped.tree.anyNode { it is SlotMarker && it.nodeId == above })
        assertFalse(
            actual =
                topped.tree.anyNode {
                    it is Container && it.mask != null &&
                        it.children.anyNode { child -> child.nodeId == above }
                },
        )
    }

    @Test
    fun `copies of clip text and their mask wrappers stop at the reference budget`() {
        val issues = IssueRecorder()
        val targets = Array(size = 30) { subject.withNodeId(nodeId = NodeId.mint()).withId(id = null) }
        val tree =
            defaultPipeline.renderTree(
                document = svgDocOf(clip, *targets),
                onIssue = issues::report,
                maxCreatedElements = 10,
            )
        var clipCount = 0
        tree.forEachNode { node ->
            if (node is Container && node.mask?.maskType == MaskType.ALPHA) {
                clipCount++
            }
        }
        issues.assertCount(count = 1)
        issues.assertAny(severity = Severity.Error, messageContains = "maxCreatedElements")
        assertTrue(actual = clipCount in 1..6)
    }
}
