package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.raster.prepareSvg
import com.parsleyj.vektor.raster.prepareSvgUnloaded

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.raster.PixelSize
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgDocument
import kotlinx.coroutines.runBlocking
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertNull

/**
 * The cache of the shared `VektorRasterizer` outlives every caller, so what it
 * keeps after a drawing with an SVG picture must not lead back to the caller's
 * `onIssue`: that callback can hold a whole screen.
 */
class IssueCallbackReleaseTest {
    private val resolver = AssetResolver { NESTED_SVG.encodeToByteArray() }

    @Test
    fun `rasterize lets go of onIssue`() {
        assertReleased { document, onIssue ->
            VektorRasterizer.rasterize(
                document = document,
                size = PixelSize(width = 8, height = 8),
                assetResolver = resolver,
                onIssue = onIssue,
            )
        }
    }

    @Test
    fun `prepareSvg lets go of onIssue`() {
        assertReleased { document, onIssue ->
            VektorRasterizer.prepareSvg(document = document, resolver = resolver, onIssue = onIssue)
        }
    }

    private fun assertReleased(load: suspend (SvgDocument, (SvgIssue) -> Unit) -> Unit) {
        val caller = loadForNewCaller(load = load)
        repeat(times = 20) {
            if (caller.get() != null) {
                System.gc()
                Thread.sleep(20)
            }
        }
        assertNull(actual = caller.get(), message = "the caller is still reachable")
    }

    /** In its own function, so that no local variable of the test keeps the caller alive. */
    private fun loadForNewCaller(load: suspend (SvgDocument, (SvgIssue) -> Unit) -> Unit): WeakReference<Caller> {
        val caller = Caller()
        runBlocking {
            load(VektorParser.parse(xml = OUTER_SVG).doc, caller::report)
        }
        return WeakReference(caller)
    }
}

private class Caller {
    private val issues = mutableListOf<SvgIssue>()

    fun report(issue: SvgIssue) {
        issues += issue
    }
}

private const val OUTER_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8"><image href="a.svg" width="8" height="8"/></svg>"""

private const val NESTED_SVG =
    """<svg xmlns="http://www.w3.org/2000/svg" width="8" height="8"><rect width="8" height="8"/></svg>"""
