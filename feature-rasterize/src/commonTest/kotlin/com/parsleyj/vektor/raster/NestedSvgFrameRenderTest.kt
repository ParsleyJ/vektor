package com.parsleyj.vektor.raster

import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.model.Attributes
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.set
import com.parsleyj.vektor.document.style.Overflow
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.RenderEffectSpec
import com.parsleyj.vektor.scene.projection.Renderable
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.write.writeSvg
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NestedSvgFrameRenderTest {
    @Test
    fun `nested svg filter image fragment survives viewport culling`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 100 100"><defs><rect id="r" x="500" y="500" width="500" height="500" fill="red"/>
               <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="1000" height="1000">
               <feImage href="#r"/></filter></defs>
               <svg width="100" height="100" viewBox="0 0 1000 1000" filter="url(#f)">
               <rect width="1000" height="1000"/></svg></svg>""",
                    ).doc
            val tree =
                ProjectAssembly.pipeline().renderTree(
                    document = doc,
                    viewport = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                )
            assertTrue(actual = imageFragments(tree = tree).any { it.content.isNotEmpty() })
        }

    @Test
    fun `nested svg text clip follows viewBox fit`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 100 100"><defs><clipPath id="c">
                   <text x="5" y="35" font-size="30">M</text></clipPath></defs>
                   <svg width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                   <rect width="50" height="50" fill="red"/></svg></svg>""",
                    ).doc
            val tree = VektorRasterizer.prepareSvgUnloaded(document = doc).canvasTree(fit = Affine.identity())
            val size = IntSize(width = 100, height = 100)
            val bitmap = ImageBitmap(width = size.width, height = size.height)
            CanvasDrawScope().draw(
                density = Density(density = 1f),
                layoutDirection = LayoutDirection.Ltr,
                canvas = Canvas(image = bitmap),
                size = ComposeSize(width = size.width.toFloat(), height = size.height.toFloat()),
            ) {
                drawTree(scope = this, tree = tree, textMeasurer = testTextMeasurer())
            }
            val pixels = bitmap.toPixelMap()
            assertTrue(actual = (10 until 70).any { x -> (10 until 70).any { y -> pixels[x, y].alpha > 0.9f } })
            assertEquals(expected = 0f, actual = pixels[90, 90].alpha)
        }

    @Test
    fun `nested svg mask children survive viewport culling`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 100 100">
                   <mask id="m" maskContentUnits="objectBoundingBox"><rect x=".5" y=".5" width=".5" height=".5" fill="white"/></mask>
                   <svg width="100" height="100" viewBox="0 0 1000 1000" mask="url(#m)"><rect width="1000" height="1000"/></svg></svg>""",
                    ).doc
            assertTrue(
                actual =
                    ProjectAssembly
                        .pipeline()
                        .renderTree(
                            document = doc,
                            viewport = Rect(x = 0f, y = 0f, width = 100f, height = 100f),
                        ).isNotEmpty(),
            )
        }

    @Test
    fun `edited viewport changes scaling and clipping and responds to overflow`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10">
                       <rect width="30" height="10" fill="red"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(value = doc.getElementById(svgId = "frame"))
            val frame = node.viewport.let(block = ::assertNotNull).copy(size = Size(width = 300f, height = 200f))
            for (overflow in listOf(Overflow.HIDDEN, Overflow.VISIBLE, Overflow.HIDDEN)) {
                val edited =
                    doc
                        .set(id = node.nodeId, attr = SvgG.Viewport, value = frame)
                        .set(id = node.nodeId, attr = Attributes.Style, value = node.style.copy(overflow = overflow))
                val pixels =
                    VektorRasterizer
                        .rasterize(
                            document = edited,
                            size = PixelSize(width = 400, height = 300),
                        ).bitmap
                        .toRasterPixelMap()
                assertTrue(actual = pixels[250, 50].alpha > 0.9f)
                val expectedAlpha =
                    if (overflow == Overflow.VISIBLE) {
                        1f
                    } else {
                        0f
                    }
                assertEquals(expected = expectedAlpha, actual = pixels[320, 50].alpha)
            }
        }

    @Test
    fun `edited viewport survives write and read with scaling and clipping`() =
        runTest {
            awaitSkiaRuntime()
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 400 300"><svg id="frame" width="100" height="50" viewBox="0 0 20 10">
                       <rect width="30" height="10" fill="red"/></svg></svg>""",
                    ).doc
            val node = assertIs<SvgG>(value = doc.getElementById(svgId = "frame"))
            val frame = node.viewport.let(block = ::assertNotNull).copy(size = Size(width = 300f, height = 200f))
            val edited = doc.set(id = node.nodeId, attr = SvgG.Viewport, value = frame)
            val written = writeSvg(doc = edited)
            assertTrue(actual = written.issues.isEmpty(), message = written.issues.toString())
            val reparsed = VektorParser.parse(xml = written.svg).doc
            val pixels =
                VektorRasterizer
                    .rasterize(
                        document = reparsed,
                        size = PixelSize(width = 400, height = 300),
                    ).bitmap
                    .toRasterPixelMap()
            assertTrue(actual = pixels[250, 50].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[320, 50].alpha)
        }
}

private fun imageFragments(tree: List<Renderable>): List<RenderEffectSpec.ImageFragment> =
    tree.filterIsInstance<Container>().flatMap { container ->
        container.effect
            ?.nodes
            .orEmpty()
            .map { it.op }
            .filterIsInstance<RenderEffectSpec.ImageFragment>() +
            imageFragments(tree = container.children)
    }
