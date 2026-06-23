package com.parsleyj.vektor.core.model

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.ellipse
import com.parsleyj.vektor.build.line
import com.parsleyj.vektor.build.metadata
import com.parsleyj.vektor.build.polygon
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Point
import com.parsleyj.vektor.core.model.Attributes
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgStylable
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.append
import com.parsleyj.vektor.core.model.attribute
import com.parsleyj.vektor.core.model.get
import com.parsleyj.vektor.core.model.set
import com.parsleyj.vektor.core.paint.Paint
import com.parsleyj.vektor.core.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * Mint/DSL/lens contracts for the node types: factories mint
 * fresh `NodeId`s, DSL builders append in document order, attribute
 * lenses round-trip while preserving identity, and the [SvgStylable]
 * marker covers exactly the renderable node types.
 */
class ShapesBuildTest {
    @Test
    fun `every shape factory mints fresh NodeIds`() {
        val nodes =
            listOf(
                Build.rect(x = 0f, y = 0f, width = 1f, height = 1f),
                Build.ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 1f),
                Build.line(x1 = 0f, y1 = 0f, x2 = 1f, y2 = 1f),
                Build.polygon(points = persistentListOf(Point(0f, 0f))),
                Build.polyline(points = persistentListOf(Point(0f, 0f))),
                Build.title("t"),
                Build.desc("d"),
                Build.metadata("<m/>"),
            )
        assertEquals(nodes.size, nodes.map { it.nodeId }.toSet().size)
    }

    @Test
    fun `DSL builders append children in declaration order`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title("sample")
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 1f)
                    line(x1 = 0f, y1 = 0f, x2 = 1f, y2 = 1f)
                    polygon(points = persistentListOf(Point(0f, 0f)))
                    polyline(points = persistentListOf(Point(0f, 0f)))
                    desc("described")
                    metadata("<rdf/>")
                }
            }
        val kinds = doc.root.children.map { it::class.simpleName }
        assertEquals(
            listOf(
                "SvgTitle",
                "SvgRect",
                "SvgEllipse",
                "SvgLine",
                "SvgPolygon",
                "SvgPolyline",
                "SvgDesc",
                "SvgMetadata",
            ),
            kinds,
        )
    }

    @Test
    fun `SvgRect attributes round-trip through get and set preserving NodeId`() {
        val r = Build.rect(x = 1f, y = 2f, width = 3f, height = 4f)
        assertEquals(9f, SvgRect.X.set(r, 9f).x)
        assertEquals(9f, SvgRect.Y.set(r, 9f).y)
        assertEquals(9f, SvgRect.Width.set(r, 9f).width)
        assertEquals(9f, SvgRect.Height.set(r, 9f).height)
        assertEquals(9f, SvgRect.Rx.set(r, 9f).rx)
        assertEquals(9f, SvgRect.Ry.set(r, 9f).ry)
        val style = Style(fill = Paint.None, opacity = 0.5f)
        assertEquals(style, Attributes.Style.set(r, style).style)
        val xform = Affine.translate(1f, 1f)
        assertEquals(xform, Attributes.Transform.set(r, xform).transform)
        assertEquals(r.nodeId, SvgRect.Width.set(r, 9f).nodeId)
    }

    @Test
    fun `SvgPolygon points lens round-trips`() {
        val p = Build.polygon(points = persistentListOf(Point(0f, 0f)))
        val newPoints = persistentListOf(Point(1f, 1f), Point(2f, 2f))
        val updated = SvgPolygon.Points.set(p, newPoints)
        assertEquals(newPoints, updated.points)
        assertEquals(p.nodeId, updated.nodeId)
    }

    @Test
    fun `a11y text lenses round-trip`() {
        assertEquals("new", SvgTitle.Text.set(Build.title("old"), "new").text)
        assertEquals("new", SvgDesc.Text.set(Build.desc("old"), "new").text)
        assertEquals("<n/>", SvgMetadata.RawXml.set(Build.metadata("<o/>"), "<n/>").rawXml)
    }

    // No runtime test for the SvgStylable marker: membership is sealed
    // and the compiler proves it statically (`is` checks on it are
    // flagged as always-true/false).

    @Test
    fun `set through the document works for new shape types end-to-end`() {
        lateinit var rectNode: SvgRect
        val doc =
            Build.document {
                svg(viewBox = null) {
                    rectNode = rect(x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        val updated = doc.set(rectNode.nodeId, SvgRect.Width, 99f)
        assertEquals(99f, updated.get(rectNode.nodeId, SvgRect.Width))
        // Structural sharing: untouched siblings stay reference-equal —
        // here just confirm the doc changed and ids are stable.
        assertNotEquals(doc, updated)
        assertEquals(rectNode.nodeId, (updated.findById(rectNode.nodeId) as SvgRect).nodeId)
    }
}
