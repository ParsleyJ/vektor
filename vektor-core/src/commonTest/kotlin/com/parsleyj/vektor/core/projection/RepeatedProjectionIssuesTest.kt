package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.g
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDoc
import kotlin.test.Test
import kotlin.test.assertEquals

private val VIEW_BOX = Rect(x = 0f, y = 0f, width = 100f, height = 100f)
private const val CIRCLE_ID = "c"

/** The parts of a drawing that a projection takes over from an earlier one bring their issues with them. */
class RepeatedProjectionIssuesTest {
    private val document: SvgDocument =
        svgDoc(viewBox = VIEW_BOX) {
            circle(cx = 5f, cy = 5f, r = 5f, style = Style(), id = CIRCLE_ID)
            g {
                rect(
                    x = 0f,
                    y = 0f,
                    width = 9f,
                    height = 9f,
                    style = Style(fill = Paint.Ref(id = "lost", fallback = null)),
                )
                rect(
                    x = 0f,
                    y = 0f,
                    width = 9f,
                    height = 9f,
                    style = Style(stroke = Paint.Ref(id = "gone", fallback = null)),
                )
            }
        }

    @Test
    fun `each projection of a document gives all its issues in the same order`() {
        val first = messagesOf(document = document)

        assertEquals(expected = 2, actual = first.size)
        assertEquals(expected = first, actual = messagesOf(document = document))
    }

    @Test
    fun `an edit elsewhere keeps the issues of the parts it does not touch`() {
        val first = messagesOf(document = document)

        assertEquals(
            expected = first,
            actual =
                messagesOf(
                    document =
                        document.restyle(svgId = CIRCLE_ID) {
                            it.copy(opacity = 0.5f)
                        },
                ),
        )
    }
}

private fun messagesOf(document: SvgDocument): List<String> =
    buildList { VektorPipeline.renderTree(document = document, onIssue = { add(element = it.message) }) }
