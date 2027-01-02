package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.NestedSvgViewport
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ViewportBucket
import com.parsleyj.vektor.core.projection.internal.domain.ViewportMemo
import com.parsleyj.vektor.core.projection.internal.domain.WalkState
import com.parsleyj.vektor.core.projection.internal.domain.computeDefsEpochForDoc
import com.parsleyj.vektor.core.projection.internal.domain.viewportAround
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.move
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.document.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

class ViewportMemoTest {
    @Test
    fun `walk creates and reuses memo only on lookup`() {
        val gradient = Build.linearGradient(id = "gradient")
        val doc = svgDocOf(gradient, viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 60f))
        val walk =
            WalkState(
                doc = doc,
                issues = NoopIssueSink,
                defsEpoch = computeDefsEpochForDoc(doc = doc),
                viewportBucket = ViewportBucket.None,
            )

        assertNull(actual = walk.viewportMemo)
        assertEquals(expected = Size(width = 80f, height = 60f), actual = walk.around(nodeId = gradient.nodeId))
        val memo = assertNotNull(actual = walk.viewportMemo)
        assertEquals(expected = Size(width = 80f, height = 60f), actual = walk.around(nodeId = gradient.nodeId))
        assertSame(expected = memo, actual = walk.viewportMemo)
    }

    @Test
    fun `nested viewports and duplicate ids use node identity`() {
        val first = Build.linearGradient(id = "same")
        val second = Build.linearGradient(id = "same")
        val inner = viewport(size = Size(width = 30f, height = 20f))
        val outer = viewport(size = Size(width = 80f, height = 60f))
        val doc =
            svgDocOf(
                Build.viewportG(
                    children =
                        persistentListOf(
                            first,
                            Build.viewportG(children = persistentListOf(second), viewport = inner),
                        ),
                    viewport = outer,
                ),
            )
        val memo = ViewportMemo(doc = doc)

        assertEquals(expected = first.nodeId, actual = doc.elementsById["same"])
        for (entry in listOf(first to outer.size, second to inner.size)) {
            assertEquals(expected = entry.second, actual = doc.viewportAround(nodeId = entry.first.nodeId))
            assertEquals(
                expected = doc.viewportAround(nodeId = entry.first.nodeId),
                actual = memo.around(nodeId = entry.first.nodeId),
            )
            assertEquals(
                expected = doc.viewportAround(nodeId = entry.first.nodeId),
                actual = memo.around(nodeId = entry.first.nodeId),
            )
        }
    }

    @Test
    fun `new pass sees a definition moved into another viewport`() {
        val gradient = Build.linearGradient(id = "gradient")
        val source =
            Build.viewportG(
                children = persistentListOf(gradient),
                viewport = viewport(size = Size(width = 80f, height = 60f)),
            )
        val destination =
            Build.viewportG(
                children = persistentListOf(),
                viewport = viewport(size = Size(width = 30f, height = 20f)),
            )
        val doc = svgDocOf(source, destination)
        val firstPass = ViewportMemo(doc = doc)
        assertEquals(expected = Size(width = 80f, height = 60f), actual = firstPass.around(nodeId = gradient.nodeId))

        val edited = doc.move(nodeId = gradient.nodeId, parentId = destination.nodeId, index = 0)
        val secondPass = ViewportMemo(doc = edited)
        assertEquals(
            expected = Size(width = 30f, height = 20f),
            actual = edited.viewportAround(nodeId = gradient.nodeId),
        )
        assertEquals(
            expected = edited.viewportAround(nodeId = gradient.nodeId),
            actual = secondPass.around(nodeId = gradient.nodeId),
        )
        assertEquals(
            expected = edited.viewportAround(nodeId = gradient.nodeId),
            actual = secondPass.around(nodeId = gradient.nodeId),
        )
    }

    @Test
    fun `use of a definition under a nested viewport retains the definition viewport`() {
        val gradient = Build.linearGradient(id = "gradient")
        val shape =
            Build.rect(
                x = 0f,
                y = 0f,
                width = 10f,
                height = 10f,
                style = Style(fill = Paint.Ref(id = "gradient")),
                id = "shape",
            )
        val nested =
            Build.viewportG(
                children = persistentListOf(gradient, shape),
                viewport = viewport(size = Size(width = 80f, height = 60f)),
            )
        val doc =
            svgDocOf(nested, Build.use(href = "shape"), viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 100f))
        val expanded = InliningExpandUses()(doc = doc) { }
        val memo = ViewportMemo(doc = expanded)

        assertEquals(
            expected = Size(width = 80f, height = 60f),
            actual = expanded.viewportAround(nodeId = gradient.nodeId),
        )
        assertEquals(
            expected = expanded.viewportAround(nodeId = gradient.nodeId),
            actual = memo.around(nodeId = gradient.nodeId),
        )
        assertEquals(
            expected = expanded.viewportAround(nodeId = gradient.nodeId),
            actual = memo.around(nodeId = gradient.nodeId),
        )
    }
}

private fun viewport(size: Size): NestedSvgViewport =
    NestedSvgViewport(
        size = size,
        viewBox = null,
        preserveAspectRatio = PreserveAspectRatio.DEFAULT,
        sizeAuthored = true,
    )
