package com.parsleyj.vektor.render.headless

import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.PixelSize
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.infra.draw.assembly.ComposeCanvasRenderer
import com.parsleyj.vektor.parse.VektorParser
import com.parsleyj.vektor.render.internal.outbound.InMemoryDocumentProjectionCache
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A drawing taken from the cache of [VektorRasterizer.rasterize] reports the same issues as the first one. */
class CachedDrawingIssuesTest {
    @Test
    fun `every call reports the issues of the drawing and of its load`() =
        runTest {
            val cache = InMemoryDocumentProjectionCache()
            val rasterizer =
                VektorRasterizer(
                    parser = VektorParser,
                    pipeline = ProjectAssembly.pipeline(),
                    treeRenderer = ComposeCanvasRenderer(),
                    projectionCache = cache,
                )
            val doc = VektorParser.parse(xml = FAULTY_DRAWING).doc
            val live = List(size = CALLS) { mutableListOf<SvgIssue>() }

            val results =
                live.map { heard ->
                    rasterizer
                        .rasterize(
                            document = doc,
                            size =
                                PixelSize(
                                    width = 20,
                                    height = 20,
                                ),
                            assetResolver = PICTURES,
                            onIssue = {
                                heard +=
                                    it
                            },
                        ).issues
                }

            assertEquals(expected = 1, actual = cache.misses, message = "only the first call projects")
            val first = results.first()
            for (part in listOf("nothing", "broken.png", "absent")) {
                assertTrue(
                    actual = first.any { part in it.message },
                    message = "no issue about '$part': ${first.map { it.message }}",
                )
            }
            assertEquals(expected = List(size = CALLS) { first }, actual = results)
            assertEquals(expected = results, actual = live)
        }

    @Test
    fun `a drawing without issues reports none`() =
        runTest {
            val doc =
                VektorParser
                    .parse(
                        xml = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 9 9"><rect width="9" height="9"/></svg>""",
                    ).doc

            assertEquals(
                expected =
                    List(size = CALLS) {
                        emptyList()
                    },
                actual =
                    List(size = CALLS) {
                        VektorRasterizer.rasterize(document = doc, size = PixelSize(width = 9, height = 9)).issues
                    },
            )
        }
}

private const val CALLS: Int = 3

private const val FAULTY_DRAWING: String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 20 20">
        <rect width="5" height="5" fill="url(#nothing)"/>
        <image href="broken.png" width="5" height="5"/>
        <image href="absent" width="5" height="5"/>
    </svg>"""

private val PICTURES: AssetResolver =
    AssetResolver { href ->
        when (href) {
            "broken.png" -> byteArrayOf(1, 2, 3)
            else -> null
        }
    }
