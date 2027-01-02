package com.parsleyj.vektor.perf

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class PaintServersTest {
    private val parsed = runBlocking { VektorParser.parse(paintServerSvg()) }
    private val paints = pathPaints(ProjectAssembly.pipeline().renderTree(parsed.doc))

    @Test
    fun `every shape is filled and stroked by a gradient or a pattern`() {
        assertEquals(emptyList(), parsed.issues)
        // 24 shapes, a fill and a stroke each, over six servers.
        assertEquals(48, paints.size)
        assertEquals(16, paints.filterIsInstance<ResolvedPaint.Linear>().size)
        assertEquals(16, paints.filterIsInstance<ResolvedPaint.Radial>().size)
        assertEquals(16, paints.filterIsInstance<ResolvedPaint.Pattern>().size)
    }

    @Test
    fun `inherited stops, spread methods and pattern content reach the resolved paints`() {
        val gradients = paints.filterIsInstance<ResolvedPaint.Gradient>()
        assertTrue(gradients.all { gradient -> gradient.stops.size == 3 })
        assertEquals(SpreadMethod.entries.toSet(), gradients.map { gradient -> gradient.spread }.toSet())
        for (pattern in paints.filterIsInstance<ResolvedPaint.Pattern>()) {
            assertEquals(2, pathPaints(pattern.tile).filterIsInstance<ResolvedPaint.Gradient>().size)
        }
    }

    @Test
    fun `each projected document resolves its own paints`() {
        val documents = RecolouredDocuments(parsed.doc)
        val first = pathPaints(ProjectAssembly.pipeline().renderTree(documents.next()))
        val second = pathPaints(ProjectAssembly.pipeline().renderTree(documents.next()))
        assertEquals(paints.size, first.size)
        for (index in first.indices) {
            assertNotEquals(first[index], second[index])
        }
    }

    @Test
    fun `gradients and patterns reach the pixels`() {
        val colors = runBlocking { distinctColors(paintServerSvg()) }
        val solid = runBlocking { distinctColors(paintServerSvg().replace(Regex("url\\(#[a-z-]+\\)"), "#3366cc")) }
        assertTrue(colors > 10 * solid, "$colors colours with paint servers, $solid with one solid colour")
    }

    private suspend fun distinctColors(svg: String): Int =
        VektorRasterizer
            .rasterize(VektorParser.parse(svg).doc, PixelSize(256, 256))
            .bitmap
            .readPixels()
            .toIntArray()
            .toSet()
            .size
}
