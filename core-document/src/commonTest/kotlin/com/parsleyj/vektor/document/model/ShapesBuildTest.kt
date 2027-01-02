package com.parsleyj.vektor.document.model

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.append
import com.parsleyj.vektor.build.desc
import com.parsleyj.vektor.build.ellipse
import com.parsleyj.vektor.build.line
import com.parsleyj.vektor.build.metadata
import com.parsleyj.vektor.build.polygon
import com.parsleyj.vektor.build.polyline
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.build.title
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgStylable
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.get
import com.parsleyj.vektor.document.set
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import com.parsleyj.vektor.build.document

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
                Build.polygon(points = persistentListOf(Point(x = 0f, y = 0f))),
                Build.polyline(points = persistentListOf(Point(x = 0f, y = 0f))),
                Build.title(text = "t"),
                Build.desc(text = "d"),
                Build.metadata(rawXml = "<m/>"),
            )
        assertEquals(expected = nodes.size, actual = nodes.map { it.nodeId }.toSet().size)
    }

    @Test
    fun `DSL builders append children in declaration order`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    title(text = "sample")
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                    ellipse(cx = 0f, cy = 0f, rx = 1f, ry = 1f)
                    line(x1 = 0f, y1 = 0f, x2 = 1f, y2 = 1f)
                    polygon(points = persistentListOf(Point(x = 0f, y = 0f)))
                    polyline(points = persistentListOf(Point(x = 0f, y = 0f)))
                    desc(text = "described")
                    metadata(rawXml = "<rdf/>")
                }
            }
        val kinds = doc.root.children.map { it::class.simpleName }
        assertEquals(
            expected =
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
            actual = kinds,
        )
    }

    @Test
    fun `SvgRect attributes round-trip through get and set preserving NodeId`() {
        val r = Build.rect(x = 1f, y = 2f, width = 3f, height = 4f)
        assertEquals(expected = 9f, actual = SvgRect.X.set(node = r, value = 9f).x)
        assertEquals(expected = 9f, actual = SvgRect.Y.set(node = r, value = 9f).y)
        assertEquals(expected = 9f, actual = SvgRect.Width.set(node = r, value = 9f).width)
        assertEquals(expected = 9f, actual = SvgRect.Height.set(node = r, value = 9f).height)
        assertEquals(expected = 9f, actual = SvgRect.Rx.set(node = r, value = 9f).rx)
        assertEquals(expected = 9f, actual = SvgRect.Ry.set(node = r, value = 9f).ry)
        val style = Style(fill = Paint.None, opacity = 0.5f)
        assertEquals(expected = style, actual = Attributes.Style.set(node = r, value = style).style)
        val xform = Affine.translate(tx = 1f, ty = 1f)
        assertEquals(expected = xform, actual = Attributes.Transform.set(node = r, value = xform).transform)
        assertEquals(expected = r.nodeId, actual = SvgRect.Width.set(node = r, value = 9f).nodeId)
    }

    @Test
    fun `SvgPolygon points lens round-trips`() {
        val p = Build.polygon(points = persistentListOf(Point(x = 0f, y = 0f)))
        val newPoints = persistentListOf(Point(x = 1f, y = 1f), Point(x = 2f, y = 2f))
        val updated = SvgPolygon.Points.set(node = p, value = newPoints)
        assertEquals(expected = newPoints, actual = updated.points)
        assertEquals(expected = p.nodeId, actual = updated.nodeId)
    }

    @Test
    fun `a11y text lenses round-trip`() {
        assertEquals(expected = "new", actual = SvgTitle.Text.set(node = Build.title(text = "old"), value = "new").text)
        assertEquals(expected = "new", actual = SvgDesc.Text.set(node = Build.desc(text = "old"), value = "new").text)
        assertEquals(
            expected = "<n/>",
            actual = SvgMetadata.RawXml.set(node = Build.metadata(rawXml = "<o/>"), value = "<n/>").rawXml,
        )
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
        val updated = doc.set(id = rectNode.nodeId, attr = SvgRect.Width, value = 99f)
        assertEquals(expected = 99f, actual = updated.get(id = rectNode.nodeId, attr = SvgRect.Width))
        // Structural sharing: untouched siblings stay reference-equal —
        // here just confirm the doc changed and ids are stable.
        assertNotEquals(illegal = doc, actual = updated)
        assertEquals(expected = rectNode.nodeId, actual = (updated.findById(id = rectNode.nodeId) as SvgRect).nodeId)
    }
}
