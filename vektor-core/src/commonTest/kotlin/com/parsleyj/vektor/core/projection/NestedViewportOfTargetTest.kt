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
        val pivot = Style(transformOrigin = TransformOrigin(OriginComponent.Percent(0.5f), OriginComponent.Percent(0.5f)))
        val line = PathData(persistentListOf(PathCommand.MoveTo(0f, 0f), PathCommand.LineTo(50f, 0f)))
        val path = Build.path(line, style = pivot, transform = Affine.scale(2f, 2f), id = "p")
        val follower = SvgTextRun.TextPath(href = "p", runs = persistentListOf(SvgTextRun.Text("abc")))
        val doc =
            svgDocOf(
                Build.viewportG(
                    persistentListOf(Build.g(persistentListOf(path))),
                    NestedSvgViewport(Size(50f, 40f), Rect(0f, 0f, 50f, 40f), PreserveAspectRatio.DEFAULT, sizeAuthored = true),
                    id = "nested",
                ),
                Build.text(runs = persistentListOf(follower), id = "text"),
                viewBox = Rect(0f, 0f, 200f, 200f),
            )
        val nested = doc.nodeAs<SvgG>("nested")
        val wider = nested.copy(viewport = nested.viewport?.copy(viewBox = Rect(0f, 0f, 80f, 60f)))
        val edit = ProjectionEdit(doc, doc.replace(nested.nodeId, wider))
        val projection = projectEdit(edit)
        val text = edit.nodeId("text")
        assertNotEquals(projection.before(text), projection.reference(text), "the edit must move the path")
        assertEquals(projection.reference(text), projection.after(text), "cached vs no-memo reference")
    }
}
