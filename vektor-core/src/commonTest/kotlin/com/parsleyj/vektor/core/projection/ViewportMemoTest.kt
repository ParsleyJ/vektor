package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.NoopIssueSink
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.projection.internal.domain.InliningExpandUses
import com.parsleyj.vektor.core.projection.internal.domain.ViewportBucket
import com.parsleyj.vektor.core.projection.internal.domain.ViewportMemo
import com.parsleyj.vektor.core.projection.internal.domain.WalkState
import com.parsleyj.vektor.core.projection.internal.domain.computeDefsEpochForDoc
import com.parsleyj.vektor.core.projection.internal.domain.viewportAround
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.move
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.viewportG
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
        val doc = svgDocOf(gradient, viewBox = Rect(0f, 0f, 80f, 60f))
        val walk = WalkState(doc, NoopIssueSink, computeDefsEpochForDoc(doc), ViewportBucket.None)

        assertNull(walk.viewportMemo)
        assertEquals(Size(80f, 60f), walk.around(gradient.nodeId))
        val memo = assertNotNull(walk.viewportMemo)
        assertEquals(Size(80f, 60f), walk.around(gradient.nodeId))
        assertSame(memo, walk.viewportMemo)
    }

    @Test
    fun `nested viewports and duplicate ids use node identity`() {
        val first = Build.linearGradient(id = "same")
        val second = Build.linearGradient(id = "same")
        val inner = viewport(Size(30f, 20f))
        val outer = viewport(Size(80f, 60f))
        val doc =
            svgDocOf(
                Build.viewportG(
                    persistentListOf(first, Build.viewportG(persistentListOf(second), inner)),
                    outer,
                ),
            )
        val memo = ViewportMemo(doc)

        assertEquals(first.nodeId, doc.elementsById["same"])
        for (entry in listOf(first to outer.size, second to inner.size)) {
            assertEquals(entry.second, doc.viewportAround(entry.first.nodeId))
            assertEquals(doc.viewportAround(entry.first.nodeId), memo.around(entry.first.nodeId))
            assertEquals(doc.viewportAround(entry.first.nodeId), memo.around(entry.first.nodeId))
        }
    }

    @Test
    fun `new pass sees a definition moved into another viewport`() {
        val gradient = Build.linearGradient(id = "gradient")
        val source = Build.viewportG(persistentListOf(gradient), viewport(Size(80f, 60f)))
        val destination = Build.viewportG(persistentListOf(), viewport(Size(30f, 20f)))
        val doc = svgDocOf(source, destination)
        val firstPass = ViewportMemo(doc)
        assertEquals(Size(80f, 60f), firstPass.around(gradient.nodeId))

        val edited = doc.move(gradient.nodeId, destination.nodeId, 0)
        val secondPass = ViewportMemo(edited)
        assertEquals(Size(30f, 20f), edited.viewportAround(gradient.nodeId))
        assertEquals(edited.viewportAround(gradient.nodeId), secondPass.around(gradient.nodeId))
        assertEquals(edited.viewportAround(gradient.nodeId), secondPass.around(gradient.nodeId))
    }

    @Test
    fun `use of a definition under a nested viewport retains the definition viewport`() {
        val gradient = Build.linearGradient(id = "gradient")
        val shape = Build.rect(0f, 0f, 10f, 10f, style = Style(fill = Paint.Ref("gradient")), id = "shape")
        val nested = Build.viewportG(persistentListOf(gradient, shape), viewport(Size(80f, 60f)))
        val doc = svgDocOf(nested, Build.use(href = "shape"), viewBox = Rect(0f, 0f, 200f, 100f))
        val expanded = InliningExpandUses()(doc) { }
        val memo = ViewportMemo(expanded)

        assertEquals(Size(80f, 60f), expanded.viewportAround(gradient.nodeId))
        assertEquals(expanded.viewportAround(gradient.nodeId), memo.around(gradient.nodeId))
        assertEquals(expanded.viewportAround(gradient.nodeId), memo.around(gradient.nodeId))
    }
}

private fun viewport(size: Size): NestedSvgViewport = NestedSvgViewport(size, null, PreserveAspectRatio.DEFAULT, sizeAuthored = true)
