package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.testsupport.svgDocOf
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals

/** A clip path, mask or marker that is not in the document is left out with one warning for each use. */
class MissingReferenceWarningTest {
    @Test
    fun aMissingReferenceIsReported() {
        for (entry in STYLES) {
            assertEquals(
                expected = listOf(element = messageFor(property = entry.key)),
                actual = messagesOf(shape = corner(style = entry.value)),
                message = entry.key,
            )
        }
    }

    @Test
    fun aMarkerWithoutAPlaceIsNotReported() {
        val line = Build.line(x1 = 0f, y1 = 0f, x2 = 9f, y2 = 9f, style = Style(markerMid = "x"))

        assertEquals(expected = emptyList(), actual = messagesOf(shape = line))
    }

    private fun messagesOf(shape: SvgNode): List<String> {
        val issues = mutableListOf<SvgIssue>()
        // The rect has the id: the reference finds an element, but not one of the kind it needs.
        val doc =
            svgDocOf(
                Build.rect(x = 0f, y = 0f, width = 1f, height = 1f, id = "x"),
                Build.g(children = persistentListOf(shape)),
            )
        VektorPipeline.renderTree(document = doc, onIssue = { issue -> issues += issue })
        return issues.map { issue -> issue.message }
    }
}

/** Two lines that meet, so there is a place for each of the three markers. */
private fun corner(style: Style): SvgNode =
    Build.polyline(
        points = persistentListOf(Point(x = 0f, y = 0f), Point(x = 9f, y = 0f), Point(x = 9f, y = 9f)),
        style = style,
    )

private fun messageFor(property: String): String =
    "$property reference url(#x) could not be resolved; element renders without it"

private val STYLES =
    mapOf(
        "clip-path" to Style(clipPath = ClipPathValue.Ref(id = "x")),
        "mask" to Style(mask = MaskValue.Ref(id = "x")),
        "marker-start" to Style(markerStart = "x"),
        "marker-mid" to Style(markerMid = "x"),
        "marker-end" to Style(markerEnd = "x"),
    )
