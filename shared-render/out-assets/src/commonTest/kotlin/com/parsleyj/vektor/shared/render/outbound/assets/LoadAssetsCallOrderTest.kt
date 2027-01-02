package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.model.SvgImage
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Characterization of [loadAssets] call order: which hrefs reach the resolver
 * and decoder, in what order, and which issues come out, for `<image>` nodes,
 * pattern-tile images and raster `feImage` primitives in one document.
 */
class LoadAssetsCallOrderTest {
    @Test
    fun `resolver and decoder calls follow document order then tiles then filters`() =
        runTest {
            val trace = mutableListOf<String>()
            val issues = mutableListOf<SvgIssue>()
            val doc = parseSvg(xml = MIXED_DOCUMENT)

            loadAssets(doc = doc, resolver = TracingResolver(trace = trace), decoder = TracingDecoder(trace = trace)) {
                issues +=
                    it
            }

            assertEquals(
                expected =
                    listOf(
                        "resolve first.png",
                        "decode first.png",
                        "resolve missing.png",
                        "resolve undecodable.png",
                        "decode undecodable.png",
                        "resolve tile.png",
                        "decode tile.png",
                        "resolve fe.png",
                        "decode fe.png",
                    ),
                actual = trace,
            )
            assertEquals(
                expected =
                    listOf(
                        "image href 'missing.png' did not resolve; leaving unresolved",
                        "image href 'undecodable.png' resolved but did not decode; leaving unresolved",
                    ),
                actual = issues.map { it.message },
            )
        }

    @Test
    fun `every failed image keeps its unresolved href and the rest resolve`() =
        runTest {
            val doc = parseSvg(xml = MIXED_DOCUMENT)

            val loaded =
                loadAssets(
                    doc = doc,
                    resolver = TracingResolver(trace = mutableListOf()),
                    decoder = TracingDecoder(trace = mutableListOf()),
                )

            val refs =
                loaded.root.children
                    .filterIsInstance<SvgImage>()
                    .map { describe(ref = it.href) }
            assertEquals(
                expected =
                    listOf(
                        "resolved 3x2",
                        "unresolved missing.png",
                        "resolved 3x2",
                        "unresolved undecodable.png",
                    ),
                actual = refs,
            )
        }

    @Test
    fun `a timed out href is read once per call and each reference warns`() =
        runTest {
            val doc =
                parseSvg(
                    xml = """<svg xmlns="http://www.w3.org/2000/svg">
                    <image href="slow.png"/>
                    <defs>
                        <pattern id="p"><image href="slow.png"/></pattern>
                        <filter id="f"><feImage href="slow.png"/></filter>
                    </defs>
                </svg>""",
                )
            val reads = mutableListOf<String>()
            val resolver =
                AssetResolver { href ->
                    reads += href
                    withTimeout(timeMillis = 1) { awaitCancellation() }
                }
            repeat(times = 2) {
                val issues = mutableListOf<SvgIssue>()
                assertSame(
                    expected = doc,
                    actual =
                        loadAssets(doc = doc, resolver = resolver, decoder = TracingDecoder(trace = reads)) {
                            issues +=
                                it
                        },
                )
                assertEquals(expected = 3, actual = issues.size)
                assertTrue(actual = issues.all { it.message.contains(other = "Timed out") })
            }
            assertEquals(expected = listOf("slow.png", "slow.png"), actual = reads)
        }
}

private fun parseSvg(xml: String): SvgDocument =
    SvgParseAssembly
        .parserFactory()
        .create(
            xml = xml,
            strict = false,
            unknown = UnknownPolicy.Drop,
            css = CssPolicy.Inline,
            systemLanguages = listOf(element = "en"),
        ).parse().doc

/** Opaque handle minted by [TracingDecoder]; no renderer recognises it. */
private class TraceKey : ImageRef.CustomKey

/** Resolves every href to its own UTF-8 bytes, except `missing.png`. */
private class TracingResolver(
    private val trace: MutableList<String>,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        trace += "resolve $href"
        return if (href == MISSING_HREF) {
            null
        } else {
            href.encodeToByteArray()
        }
    }
}

/** Decodes every payload to a 3×2 image, except `undecodable.png`. */
private class TracingDecoder(
    private val trace: MutableList<String>,
) : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        val href = bytes.decodeToString()
        trace += "decode $href"
        return if (href == UNDECODABLE_HREF) {
            null
        } else {
            DecodedImage(width = 3, height = 2, key = TraceKey())
        }
    }
}

private fun describe(ref: ImageRef): String =
    when (ref) {
        is ImageRef.Resolved -> "resolved ${ref.width}x${ref.height}"
        is ImageRef.Unresolved -> "unresolved ${ref.href}"
    }

private const val MISSING_HREF = "missing.png"

private const val UNDECODABLE_HREF = "undecodable.png"

/**
 * Root-level images in this order: `first.png`, `missing.png`, `first.png`
 * again, `undecodable.png`; plus a pattern tile image and a raster `feImage`
 * declared in `<defs>` before them.
 */
private val MIXED_DOCUMENT: String =
    """
    <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 10 10">
      <defs>
        <pattern id="p" width="10" height="10" patternUnits="userSpaceOnUse">
          <image xlink:href="tile.png" width="10" height="10"/>
        </pattern>
        <filter id="f"><feImage xlink:href="fe.png"/></filter>
      </defs>
      <image xlink:href="first.png" width="1" height="1"/>
      <image xlink:href="missing.png" width="1" height="1"/>
      <image xlink:href="first.png" width="1" height="1"/>
      <image xlink:href="undecodable.png" width="1" height="1"/>
      <rect width="10" height="10" fill="url(#p)" filter="url(#f)"/>
    </svg>
    """.trimIndent()
