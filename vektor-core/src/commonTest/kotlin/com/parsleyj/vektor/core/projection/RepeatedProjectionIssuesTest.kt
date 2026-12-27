package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals

private val VIEW_BOX = Rect(0f, 0f, 100f, 100f)
private const val CIRCLE_ID = "c"

/** The parts of a drawing that a projection takes over from an earlier one bring their issues with them. */
class RepeatedProjectionIssuesTest {
    private val document: SvgDocument =
        svgDoc(viewBox = VIEW_BOX) {
            circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = CIRCLE_ID)
            g {
                rect(x = 0f, y = 0f, width = 9f, height = 9f, style = Style(fill = Paint.Ref("lost", fallback = null)))
                rect(x = 0f, y = 0f, width = 9f, height = 9f, style = Style(stroke = Paint.Ref("gone", fallback = null)))
            }
        }

    @Test
    fun `each projection of a document gives all its issues in the same order`() {
        val first = messagesOf(document)

        assertEquals(2, first.size)
        assertEquals(first, messagesOf(document))
    }

    @Test
    fun `an edit elsewhere keeps the issues of the parts it does not touch`() {
        val first = messagesOf(document)

        assertEquals(first, messagesOf(document.restyle(CIRCLE_ID) { it.copy(opacity = 0.5f) }))
    }
}

private fun messagesOf(document: SvgDocument): List<String> =
    buildList { VektorPipeline.renderTree(document, onIssue = { add(it.message) }) }
