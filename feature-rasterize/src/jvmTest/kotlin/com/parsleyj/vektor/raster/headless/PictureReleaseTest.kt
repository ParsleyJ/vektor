package com.parsleyj.vektor.raster.headless

import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.raster.VektorParser
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
import com.parsleyj.vektor.shared.project.inbound.facade.VektorPipeline
import kotlinx.coroutines.runBlocking
import java.lang.ref.WeakReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * The cache of the shared `VektorPipeline` lives as long as the process, so a
 * decoded picture it kept would stay in memory after its screen is gone.
 */
class PictureReleaseTest {
    @Test
    fun `a picture is released with its drawing wherever the document holds it`() {
        val held =
            DOCUMENTS.filterValues { body ->
                isStillHeld(picture = drawAndForget(svg = document(body = body)))
            }

        assertEquals(
            expected = emptySet(),
            actual = held.keys,
            message = "the cache still holds the picture of these documents",
        )
    }

    @Test
    fun `the text of an embedded picture is released with a drawing without it`() {
        assertFalse(
            actual = isStillHeld(picture = projectUnloadedAndForget()),
            message = "the cache still holds the data URI",
        )
    }

    private fun isStillHeld(picture: WeakReference<*>): Boolean {
        repeat(times = 20) {
            if (picture.get() != null) {
                System.gc()
                Thread.sleep(20)
            }
        }
        return picture.get() != null
    }

    /** In its own function, so that no local variable of the test keeps the picture alive. */
    private fun drawAndForget(svg: String): WeakReference<ImageRef.Key> {
        val key = TestPicture()
        val resolver = AssetResolver { ByteArray(size = 1) }
        val loaded =
            runBlocking {
                loadAssets(
                    doc = VektorParser.parse(xml = svg).doc,
                    resolver = resolver,
                    decoder = TestDecoder(picture = DecodedImage(width = 8, height = 8, key = key)),
                )
            }
        val issues = mutableListOf<String>()
        ProjectAssembly.pipeline().renderTree(document = loaded, onIssue = { issues += it.message })
        assertEquals(expected = emptyList(), actual = issues, message = "the document draws without a warning")
        return WeakReference(key)
    }

    private fun projectUnloadedAndForget(): WeakReference<String> =
        runBlocking {
            // Not a constant: the class would hold that one.
            val href = "data:image/png;base64," + "A".repeat(n = 64)
            val document =
                VektorParser
                    .parse(
                        xml = document(body = """<g><image href="$href" width="8" height="8"/></g>"""),
                    ).doc
            ProjectAssembly.pipeline().renderTree(document = document)
            // The resolver is given the very string that the document holds.
            var text = WeakReference("")
            loadAssets(
                doc = document,
                resolver =
                    AssetResolver { asked ->
                        text = WeakReference(asked)
                        null
                    },
                decoder = TestDecoder(picture = null),
            )
            text
        }
}

private class TestPicture : ImageRef.CustomKey

private class TestDecoder(
    private val picture: DecodedImage?,
) : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = picture
}

private fun document(body: String): String =
    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 8 8"><rect width="2" height="2"/>$body</svg>"""

private const val PICTURE = """<image href="a.png" width="8" height="8"/>"""

private const val SQUARE = """width="8" height="8""""

private val DOCUMENTS: Map<String, String> =
    mapOf(
        "picture" to PICTURE,
        "picture in groups" to "<g><g>$PICTURE</g></g>",
        "picture in a used symbol" to """<symbol id="s">$PICTURE</symbol><use href="#s" $SQUARE/>""",
        "picture in a pattern" to
            """<pattern id="p" width="1" height="1">$PICTURE</pattern><rect $SQUARE fill="url(#p)"/>""",
        "picture in a mask" to """<mask id="m">$PICTURE</mask><rect $SQUARE mask="url(#m)"/>""",
        "picture in a filter" to
            """<filter id="f"><feImage href="a.png"/></filter><rect $SQUARE filter="url(#f)"/>""",
        "picture in the target of a filter" to
            """<g id="t">$PICTURE</g><filter id="f"><feImage href="#t"/></filter><rect $SQUARE filter="url(#f)"/>""",
    )
