package com.parsleyj.vektor.render

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asComposeCanvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.DataUriAssetResolver
import com.parsleyj.vektor.core.geometry.Affine
import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.impl.Stats
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.Rect as SkiaRect

/** The bitmaps a draw makes for itself are native memory, which the garbage collector doesn't see. */
class TemporaryBitmapsTest {
    @Test
    fun `a draw gives back the bitmaps it made`() =
        runTest {
            DRAWINGS.forEach { drawing ->
                val name = drawing.key
                val prepared = prepare(drawing.value)
                assertEquals(emptyMap(), leftBehind { pixelsOf(prepared) }, name)
            }
        }

    @Test
    fun `a recorded draw still has its bitmaps when it is played`() =
        runTest {
            DRAWINGS.forEach { drawing ->
                val name = drawing.key
                val prepared = prepare(drawing.value)
                val direct = pixelsOf(prepared)
                assertTrue(direct.any { it != 0.toByte() }, "$name draws something")
                assertContentEquals(direct, recordedPixelsOf(prepared), name)
            }
        }
}

private const val SIZE = 60

private const val SQUARE = """<rect id="r" width="20" height="20" fill="#d21"/>"""

private const val RECTANGLE = """<rect width="60" height="60""""

/** Filters with a fragment as the picture: alone, cut to a subregion, and inside a graph with shared and disabled nodes. */
private val DRAWINGS: Map<String, String> =
    mapOf(
        "pattern" to """<pattern id="p" width="7" height="7" patternUnits="userSpaceOnUse">$SQUARE</pattern>$RECTANGLE fill="url(#p)"/>""",
        "nested pattern" to
            """<pattern id="q" width="3" height="3" patternUnits="userSpaceOnUse"><circle r="2" fill="#07c"/></pattern>""" +
            """<pattern id="p" width="9.5" height="9.5" patternUnits="userSpaceOnUse"><rect width="8" height="8" fill="url(#q)"/>""" +
            """</pattern>$RECTANGLE stroke="url(#p)" stroke-width="30" fill="none"/>""",
        "fragment" to """<defs>$SQUARE</defs><filter id="f"><feImage href="#r"/></filter>$RECTANGLE filter="url(#f)"/>""",
        "cut fragment" to
            """<defs>$SQUARE</defs><filter id="f"><feImage href="#r" width="15" height="12"/></filter>$RECTANGLE filter="url(#f)"/>""",
        "fragment in a graph" to
            """<defs>$SQUARE</defs><filter id="f"><feImage href="#r" result="i"/><feGaussianBlur stdDeviation="0" result="same"/>""" +
            """<feOffset in="same" dx="9" result="o"/><feBlend in="o" in2="i" mode="screen"/><feGaussianBlur stdDeviation="0"/>""" +
            """</filter>$RECTANGLE filter="url(#f)" opacity=".5"/>""",
    )

private suspend fun prepare(body: String): PreparedSvg {
    val text = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 $SIZE $SIZE">$body</svg>"""
    return VektorRasterizer.prepareSvg(VektorParser.parse(text).doc.let(::assertNotNull), DataUriAssetResolver())
}

private fun PreparedSvg.drawInto(canvas: Canvas) {
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(SIZE.toFloat(), SIZE.toFloat())) {
        draw(this, Affine.identity(), textMeasurer = null)
    }
}

private fun pixelsOf(prepared: PreparedSvg): ByteArray = pixels { prepared.drawInto(it.asComposeCanvas()) }

private fun recordedPixelsOf(prepared: PreparedSvg): ByteArray {
    val recorder = PictureRecorder()
    prepared.drawInto(recorder.beginRecording(SkiaRect.makeWH(SIZE.toFloat(), SIZE.toFloat())).asComposeCanvas())
    val picture = recorder.finishRecordingAsPicture()
    return pixels { it.drawPicture(picture) }
}

private fun pixels(draw: (SkiaCanvas) -> Unit): ByteArray =
    Bitmap().use { bitmap ->
        bitmap.allocN32Pixels(SIZE, SIZE)
        SkiaCanvas(bitmap).use(draw)
        bitmap.readPixels().let(::assertNotNull)
    }

/** The native objects that hold pixels and are left open after [block], by class. */
private fun leftBehind(block: () -> Unit): Map<String, Int> {
    // The first run fills what stays for good.
    block()
    Stats.enabled = true
    return try {
        val before = Stats.allocated.toMap()
        block()
        PIXEL_HOLDERS
            .associateWith { (Stats.allocated[it] ?: 0) - (before[it] ?: 0) }
            .filterValues { it > 0 }
    } finally {
        Stats.enabled = false
    }
}

private val PIXEL_HOLDERS = listOf("Bitmap", "Image", "Canvas", "Shader", "ImageFilter")
