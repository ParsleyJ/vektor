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
import com.parsleyj.vektor.core.projection.SlotSplice
import com.parsleyj.vektor.core.projection.SpliceAnchor
import com.parsleyj.vektor.core.projection.hitTest
import com.parsleyj.vektor.core.projection.spliceSlots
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
    fun `nested svg view box clip reference uses its own viewBox`() =
        runTest {
            awaitSkiaRuntime()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = """<svg viewBox="0 0 200 100"><svg width="100" height="100" viewBox="0 0 50 50"
                       clip-path="inset(0 50% 0 0) view-box"><rect width="50" height="50" fill="red"/></svg></svg>""",
                        size = PixelSize(width = 200, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertTrue(actual = pixels[25, 50].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[75, 50].alpha)
        }

    @Test
    fun `nested svg effect survives use expansion`() =
        runTest {
            awaitSkiaRuntime()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = """<svg viewBox="0 0 100 100"><defs><clipPath id="c"><rect x="10" width="10" height="50"/></clipPath>
                   <svg id="s" width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                   <rect width="50" height="50" fill="red"/></svg></defs><use href="#s"/></svg>""",
                        size = PixelSize(width = 100, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[10, 10].alpha)
            assertTrue(actual = pixels[30, 10].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[50, 10].alpha)
        }

    @Test
    fun `nested svg effect inside pattern uses viewBox`() =
        runTest {
            awaitSkiaRuntime()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = """<svg viewBox="0 0 100 100"><defs><clipPath id="c"><rect x="10" width="10" height="50"/></clipPath>
                   <pattern id="p" patternUnits="userSpaceOnUse" width="100" height="100">
                   <svg width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                   <rect width="50" height="50" fill="red"/></svg></pattern></defs>
                   <rect width="100" height="100" fill="url(#p)"/></svg>""",
                        size = PixelSize(width = 100, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[10, 10].alpha)
            assertTrue(actual = pixels[30, 10].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[50, 10].alpha)
        }

    @Test
    fun `nested svg effect follows nonuniform fit`() =
        runTest {
            awaitSkiaRuntime()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = """<svg viewBox="0 0 100 100"><defs><clipPath id="c"><rect x="10" y="10" width="10" height="10"/></clipPath></defs>
                   <svg width="100" height="50" viewBox="0 0 50 50" preserveAspectRatio="none" clip-path="url(#c)">
                   <rect width="50" height="50" fill="red"/></svg></svg>""",
                        size = PixelSize(width = 100, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertTrue(actual = pixels[30, 15].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[30, 25].alpha)
            assertEquals(expected = 0f, actual = pixels[50, 15].alpha)
        }

    @Test
    fun `nested svg filter and clip compose in viewBox`() =
        runTest {
            awaitSkiaRuntime()
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = """<svg viewBox="0 0 100 100"><defs>
                   <clipPath id="c"><rect x="10" width="10" height="50"/></clipPath>
                   <filter id="f" filterUnits="userSpaceOnUse" x="0" y="0" width="50" height="50">
                   <feOffset dx="10"/></filter></defs>
                   <svg width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)" filter="url(#f)">
                   <rect width="10" height="10" fill="red"/></svg></svg>""",
                        size = PixelSize(width = 100, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[10, 10].alpha)
            assertTrue(actual = pixels[30, 10].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[50, 10].alpha)
        }

    @Test
    fun `nested svg mask non scaling stroke respects viewBox fit`() =
        runTest {
            awaitSkiaRuntime()
            val svg =
                """<svg viewBox="0 0 200 100"><mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="50" height="50">
                   <path d="M0 25H50" stroke="white" stroke-width="8" vector-effect="non-scaling-stroke"/></mask>
                   <svg width="100" height="100" viewBox="0 0 50 50" mask="url(#m)"><rect width="50" height="50"/></svg></svg>"""
            val pixels =
                VektorRasterizer
                    .rasterizeSvg(
                        xml = svg,
                        size = PixelSize(width = 200, height = 100),
                    ).bitmap
                    .toRasterPixelMap()
            assertTrue(actual = pixels[50, 50].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[50, 43].alpha)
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
    fun `nested svg without viewBox retains effect coordinates`() =
        runTest {
            awaitSkiaRuntime()
            for (attribute in listOf("""clip-path="url(#c)"""", """mask="url(#m)"""")) {
                val svg =
                    """<svg viewBox="0 0 200 100"><defs>
                       <clipPath id="c"><rect x="10" width="10" height="50"/></clipPath>
                       <mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="50" height="50">
                         <rect x="10" width="10" height="50" fill="white"/></mask></defs>
                       <svg x="100" y="20" width="50" height="50" $attribute>
                         <rect width="100" height="50" fill="red"/></svg></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterizeSvg(
                            xml = svg,
                            size = PixelSize(width = 200, height = 100),
                        ).bitmap
                        .toRasterPixelMap()
                assertEquals(expected = 0f, actual = pixels[105, 25].alpha, message = attribute)
                assertTrue(actual = pixels[115, 25].alpha > 0.9f, message = attribute)
                assertEquals(expected = 0f, actual = pixels[125, 25].alpha, message = attribute)
            }
        }

    @Test
    fun `slice clips overflowing content at viewport despite broad effects`() =
        runTest {
            awaitSkiaRuntime()
            for (attribute in listOf("""clip-path="url(#c)"""", """mask="url(#m)"""")) {
                val svg =
                    """<svg viewBox="0 0 200 120"><defs>
                       <clipPath id="c"><rect x="-100" y="-100" width="300" height="300"/></clipPath>
                       <mask id="m" maskUnits="userSpaceOnUse" x="-100" y="-100" width="300" height="300">
                         <rect x="-100" y="-100" width="300" height="300" fill="white"/></mask></defs>
                       <svg x="50" y="30" width="100" height="50" viewBox="0 0 50 50"
                         preserveAspectRatio="xMidYMid slice" $attribute>
                         <rect x="-50" y="-50" width="150" height="150" fill="red"/></svg></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterizeSvg(
                            xml = svg,
                            size = PixelSize(width = 200, height = 120),
                        ).bitmap
                        .toRasterPixelMap()
                assertTrue(actual = pixels[75, 50].alpha > 0.9f, message = attribute)
                assertEquals(expected = 0f, actual = pixels[75, 20].alpha, message = attribute)
                assertEquals(expected = 0f, actual = pixels[75, 85].alpha, message = attribute)
                assertEquals(expected = 0f, actual = pixels[155, 50].alpha, message = attribute)
            }
        }

    @Test
    fun `nested svg effects follow different meet and slice fits`() =
        runTest {
            awaitSkiaRuntime()
            for (aspect in listOf("xMidYMid meet", "xMidYMid slice")) {
                for (attribute in listOf("""clip-path="url(#c)"""", """mask="url(#m)"""")) {
                    val svg =
                        """<svg viewBox="0 0 200 120"><defs>
                       <clipPath id="c"><rect x="10" y="0" width="10" height="50"/></clipPath>
                       <mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="50" height="50">
                         <rect x="10" width="10" height="50" fill="white"/></mask></defs>
                       <svg x="50" y="30" width="100" height="50" viewBox="0 0 50 50"
                         preserveAspectRatio="$aspect" $attribute>
                         <rect width="50" height="50" fill="red"/></svg></svg>"""
                    val pixels =
                        VektorRasterizer
                            .rasterizeSvg(
                                xml = svg,
                                size = PixelSize(width = 200, height = 120),
                            ).bitmap
                            .toRasterPixelMap()
                    if (aspect.endsWith(suffix = "meet")) {
                        assertEquals(expected = 0f, actual = pixels[75, 50].alpha)
                        assertTrue(actual = pixels[92, 50].alpha > 0.9f)
                    } else {
                        assertTrue(actual = pixels[75, 50].alpha > 0.9f)
                        assertEquals(expected = 0f, actual = pixels[92, 50].alpha)
                    }
                    assertEquals(expected = 0f, actual = pixels[75, 20].alpha)
                }
            }
        }

    @Test
    fun `nested svg clip gates hits and replacement slots in viewBox coordinates`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg viewBox="0 0 300 140"><defs>
                   <clipPath id="c"><rect x="10" width="10" height="20"/></clipPath></defs>
                   <svg id="frame" x="100" y="20" width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                   <rect id="target" width="50" height="50" fill="red"/></svg></svg>""",
                    ).doc
            val target = doc.getElementById(svgId = "target").let(block = ::assertNotNull).nodeId
            val tree = ProjectAssembly.pipeline().renderTree(document = doc)
            assertNull(actual = tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = target, actual = tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = tree.hitTest(point = Point(x = 145f, y = 25f)))
            val marker = NodeId.mint()
            val spliced =
                tree.spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = marker,
                                    anchor = SpliceAnchor.Replace(target = target),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                )
            assertTrue(actual = spliced.missingAnchors.isEmpty())
            assertNull(actual = spliced.tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = marker, actual = spliced.tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = spliced.tree.hitTest(point = Point(x = 145f, y = 25f)))
            val frame = doc.getElementById(svgId = "frame").let(block = ::assertNotNull).nodeId
            val groupMarker = NodeId.mint()
            val groupSlot =
                tree.spliceSlots(
                    slots =
                        listOf(
                            element =
                                SlotSplice(
                                    markerId = groupMarker,
                                    anchor = SpliceAnchor.Replace(target = frame),
                                    order = 0,
                                    declarationIndex = 0,
                                    unclipped = false,
                                ),
                        ),
                )
            assertTrue(actual = groupSlot.missingAnchors.isEmpty())
            assertNull(actual = groupSlot.tree.hitTest(point = Point(x = 115f, y = 25f)))
            assertEquals(expected = groupMarker, actual = groupSlot.tree.hitTest(point = Point(x = 125f, y = 25f)))
            assertNull(actual = groupSlot.tree.hitTest(point = Point(x = 145f, y = 25f)))
        }

    /**
     * @covers SVG11.14.3.11
     * @covers SVG11.14.3.12
     * @covers SVG11.14.4.04
     * @covers SVG11.14.4.05
     * @covers SVG11.14.4.07
     */
    @Test
    fun `nested svg effects follow scaled translated viewBox and viewport clipping`() =
        runTest {
            awaitSkiaRuntime()
            val effects =
                listOf(
                    """<clipPath id="e" clipPathUnits="userSpaceOnUse"><rect x="30" y="20" width="60" height="100"/></clipPath>""" to
                        """clip-path="url(#e)"""",
                    """<clipPath id="e" clipPathUnits="objectBoundingBox"><rect x=".3" width=".6" height="1"/></clipPath>""" to
                        """clip-path="url(#e)"""",
                    """<mask id="e" maskUnits="userSpaceOnUse" maskContentUnits="userSpaceOnUse" x="30" y="20" width="60" height="100">
                        <rect x="30" y="20" width="60" height="100" fill="white"/></mask>""" to
                        """mask="url(#e)"""",
                    """<mask id="e" maskUnits="objectBoundingBox" maskContentUnits="objectBoundingBox" x=".3" y="0" width=".6" height="1">
                        <rect x=".3" width=".6" height="1" fill="white"/></mask>""" to
                        """mask="url(#e)"""",
                    """<mask id="e" maskUnits="userSpaceOnUse" maskContentUnits="objectBoundingBox" x="30" y="20" width="60" height="100">
                        <rect x=".3" width=".6" height="1" fill="white"/></mask>""" to
                        """mask="url(#e)"""",
                    """<mask id="e" maskUnits="objectBoundingBox" maskContentUnits="userSpaceOnUse" x=".3" y="0" width=".6" height="1">
                        <rect x="30" y="20" width="60" height="100" fill="white"/></mask>""" to
                        """mask="url(#e)"""",
                )
            for (effect in effects) {
                val definition = effect.first
                val attribute = effect.second
                val svg =
                    """<svg viewBox="0 0 200 160"><defs>$definition</defs>
                           <svg x="50" y="30" width="50" height="50" viewBox="0 20 100 100"
                             $attribute>
                             <rect x="0" y="20" width="100" height="100" fill="red"/>
                           </svg></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterizeSvg(
                            xml = svg,
                            size = PixelSize(width = 200, height = 160),
                        ).bitmap
                        .toRasterPixelMap()
                assertEquals(expected = 0f, actual = pixels[60, 40].alpha, message = attribute)
                assertTrue(actual = pixels[70, 40].alpha > 0.9f, message = attribute)
                assertEquals(expected = 0f, actual = pixels[97, 40].alpha, message = attribute)
                assertEquals(expected = 0f, actual = pixels[105, 40].alpha, message = attribute)
            }
        }

    /** @covers SVG11.14.4.05 */
    @Test
    fun `nested svg object bounding box mask region clips full width content`() =
        runTest {
            awaitSkiaRuntime()
            for (aspect in listOf("xMidYMid meet", "xMidYMid slice")) {
                val svg =
                    """<svg viewBox="0 0 200 160"><defs>
                       <mask id="m" maskUnits="objectBoundingBox" maskContentUnits="objectBoundingBox"
                         x="0" y="0" width=".5" height="1">
                         <rect width="1" height="1" fill="white"/></mask></defs>
                       <svg x="50" y="30" width="100" height="50" viewBox="0 20 100 100"
                         preserveAspectRatio="$aspect" mask="url(#m)">
                         <rect x="0" y="20" width="100" height="100" fill="red"/>
                       </svg></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterizeSvg(
                            xml = svg,
                            size = PixelSize(width = 200, height = 160),
                        ).bitmap
                        .toRasterPixelMap()
                assertTrue(actual = pixels[90, 50].alpha > 0.9f, message = aspect)
                assertEquals(expected = 0f, actual = pixels[110, 50].alpha, message = aspect)
                if (aspect.endsWith(suffix = "meet")) {
                    assertEquals(expected = 0f, actual = pixels[60, 50].alpha, message = aspect)
                } else {
                    assertTrue(actual = pixels[60, 50].alpha > 0.9f, message = aspect)
                }
            }
        }

    @Test
    fun `symbol use applies clip and mask in symbol coordinates`() =
        runTest {
            awaitSkiaRuntime()
            for (attribute in listOf("""clip-path="url(#c)"""", """mask="url(#m)"""")) {
                val svg =
                    """<svg viewBox="0 0 120 100"><defs>
                       <clipPath id="c"><rect x="10" width="10" height="50"/></clipPath>
                       <mask id="m" maskUnits="userSpaceOnUse" x="0" y="0" width="50" height="50">
                         <rect x="10" width="10" height="50" fill="white"/></mask>
                       <symbol id="s" viewBox="0 0 50 50" $attribute><rect width="50" height="50" fill="red"/></symbol>
                       </defs><use href="#s" x="10" width="100" height="100"/></svg>"""
                val pixels =
                    VektorRasterizer
                        .rasterizeSvg(
                            xml = svg,
                            size = PixelSize(width = 120, height = 100),
                        ).bitmap
                        .toRasterPixelMap()
                assertEquals(expected = 0f, actual = pixels[25, 10].alpha, message = attribute)
                assertTrue(actual = pixels[35, 10].alpha > 0.9f, message = attribute)
                assertEquals(expected = 0f, actual = pixels[55, 10].alpha, message = attribute)
            }
        }

    @Test
    fun `nested svg clip path uses viewBox coordinate space`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 300 140"><defs>
                        <clipPath id="c" clipPathUnits="userSpaceOnUse"><rect x="10" width="10" height="20"/></clipPath>
                        </defs><svg x="100" y="20" width="100" height="100" viewBox="0 0 50 50" clip-path="url(#c)">
                        <rect width="50" height="50" fill="red"/></svg></svg>""",
                    size = PixelSize(width = 300, height = 140),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[115, 25].alpha)
            assertTrue(actual = pixels[125, 25].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[145, 25].alpha)
        }

    @Test
    fun `nested svg mask uses viewBox coordinate space`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 300 140"><defs>
                        <mask id="m" maskUnits="userSpaceOnUse" maskContentUnits="userSpaceOnUse"
                          x="0" y="0" width="50" height="50"><rect x="10" width="10" height="20" fill="white"/></mask>
                        </defs><svg x="100" y="20" width="100" height="100" viewBox="0 0 50 50" mask="url(#m)">
                        <rect width="50" height="50" fill="red"/></svg></svg>""",
                    size = PixelSize(width = 300, height = 140),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[115, 25].alpha)
            assertTrue(actual = pixels[125, 25].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[145, 25].alpha)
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

    @Test
    fun `nested svg in pattern clips without synthetic id warning`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 100 100"><defs><pattern id="p" patternUnits="userSpaceOnUse" width="100" height="100">
                        <svg width="20" height="20"><rect width="80" height="80" fill="red"/></svg>
                        </pattern></defs><rect width="100" height="100" fill="url(#p)"/></svg>""",
                    size = PixelSize(width = 100, height = 100),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertTrue(actual = pixels[10, 10].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[30, 10].alpha)
            assertTrue(
                actual = result.issues.none { "__vektor-nested-svg" in it.message },
                message = result.issues.toString(),
            )
        }

    /** @covers SVG11.5.6.03 */
    @Test
    fun `use width and height replace nested svg viewport`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 100 100"><defs><svg id="s" width="50" height="50" viewBox="0 0 10 10">
                        <rect width="10" height="10" fill="red"/></svg></defs><use href="#s" width="80" height="80"/></svg>""",
                    size = PixelSize(width = 100, height = 100),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertTrue(actual = pixels[70, 40].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[85, 40].alpha)
        }

    /** @covers SVG11.5.6.03 */
    @Test
    fun `use width and height do not resize a non viewport target`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 100 100"><defs><rect id="s" width="50" height="50" fill="red"/></defs>
                       <use href="#s" width="80" height="80"/></svg>""",
                    size = PixelSize(width = 100, height = 100),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertTrue(actual = pixels[40, 40].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[70, 40].alpha)
        }

    /** Chrome paints the offset rectangle at x=120..139 for a nested viewport at x=100 with a 2x fit. */
    @Test
    fun `nested svg filter uses viewBox coordinate space`() =
        runTest {
            awaitSkiaRuntime()
            val result =
                VektorRasterizer.rasterizeSvg(
                    xml = """<svg viewBox="0 0 300 140"><defs>
                        <filter id="f" filterUnits="userSpaceOnUse" primitiveUnits="userSpaceOnUse" x="-100" y="-100" width="250" height="250">
                        <feOffset dx="10" dy="0"/></filter></defs>
                        <svg x="100" y="20" width="100" height="100" viewBox="0 0 50 50" filter="url(#f)">
                        <rect width="10" height="10" fill="red"/></svg></svg>""",
                    size = PixelSize(width = 300, height = 140),
                )
            val pixels = result.bitmap.toRasterPixelMap()
            assertEquals(expected = 0f, actual = pixels[115, 25].alpha)
            assertTrue(actual = pixels[125, 25].alpha > 0.9f)
            assertEquals(expected = 0f, actual = pixels[145, 25].alpha)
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
