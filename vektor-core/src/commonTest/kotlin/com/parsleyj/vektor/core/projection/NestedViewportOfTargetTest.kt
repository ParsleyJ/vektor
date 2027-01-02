package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.model.NestedSvgViewport
import com.parsleyj.vektor.core.model.SvgG
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.path.PathCommand
import com.parsleyj.vektor.core.path.PathData
import com.parsleyj.vektor.core.style.OriginComponent
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.core.style.TransformOrigin
import com.parsleyj.vektor.replace
import com.parsleyj.vektor.testsupport.nodeAs
import com.parsleyj.vektor.testsupport.svgDocOf
import com.parsleyj.vektor.viewportG
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class NestedViewportOfTargetTest {
    /** The path of the text stands in the nested `<svg>`, the text outside it. */
    @Test
    fun `an edit of the viewBox of a nested svg re-derives the pivot of a text path in it`() {
        val pivot =
            Style(
                transformOrigin =
                    TransformOrigin(
                        x = OriginComponent.Percent(fraction = 0.5f),
                        y = OriginComponent.Percent(fraction = 0.5f),
                    ),
            )
        val line =
            PathData(
                commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.LineTo(x = 50f, y = 0f)),
            )
        val path = Build.path(d = line, style = pivot, transform = Affine.scale(sx = 2f, sy = 2f), id = "p")
        val follower = SvgTextRun.TextPath(href = "p", runs = persistentListOf(SvgTextRun.Text(content = "abc")))
        val doc =
            svgDocOf(
                Build.viewportG(
                    children = persistentListOf(Build.g(children = persistentListOf(path))),
                    viewport =
                        NestedSvgViewport(
                            size = Size(width = 50f, height = 40f),
                            viewBox = Rect(x = 0f, y = 0f, width = 50f, height = 40f),
                            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                            sizeAuthored = true,
                        ),
                    id = "nested",
                ),
                Build.text(runs = persistentListOf(follower), id = "text"),
                viewBox = Rect(x = 0f, y = 0f, width = 200f, height = 200f),
            )
        val nested = doc.nodeAs<SvgG>(svgId = "nested")
        val wider =
            nested.copy(
                viewport = nested.viewport?.copy(viewBox = Rect(x = 0f, y = 0f, width = 80f, height = 60f)),
            )
        val edit = ProjectionEdit(before = doc, after = doc.replace(nodeId = nested.nodeId, new = wider))
        val projection = projectEdit(edit = edit)
        val text = edit.nodeId(svgId = "text")
        assertNotEquals(
            illegal = projection.before(nodeId = text),
            actual = projection.reference(nodeId = text),
            message = "the edit must move the path",
        )
        assertEquals(
            expected = projection.reference(nodeId = text),
            actual = projection.after(nodeId = text),
            message = "cached vs no-memo reference",
        )
    }
}
