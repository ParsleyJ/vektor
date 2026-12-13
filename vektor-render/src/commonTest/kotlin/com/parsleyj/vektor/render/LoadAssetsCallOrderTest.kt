package com.parsleyj.vektor.render

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgImage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Characterization of [loadAssets] call order: which hrefs reach the resolver
 * and decoder, in what order, and which issues come out, for `<image>` nodes,
 * pattern-tile images and raster `feImage` primitives in one document.
 *
 * These pin current behaviour so a restructuring of the asset step can be
 * checked against it; they do not state goals.
 */
class LoadAssetsCallOrderTest {
    @Test
    fun `resolver and decoder calls follow document order then tiles then filters`() =
        runTest {
            val trace = mutableListOf<String>()
            val issues = mutableListOf<SvgIssue>()
            val doc = VektorParser.parse(MIXED_DOCUMENT).doc

            loadAssets(doc, TracingResolver(trace), TracingDecoder(trace)) { issues += it }

            // Baseline behaviour, not a goal: a repeated href is fetched and
            // decoded again for every reference (no per-call memo).
            assertEquals(
                listOf(
                    "resolve first.png",
                    "decode first.png",
                    "resolve missing.png",
                    "resolve first.png",
                    "decode first.png",
                    "resolve undecodable.png",
                    "decode undecodable.png",
                    "resolve tile.png",
                    "decode tile.png",
                    "resolve fe.png",
                    "decode fe.png",
                ),
                trace,
            )
            assertEquals(
                listOf(
                    "image href 'missing.png' did not resolve; leaving unresolved",
                    "image href 'undecodable.png' resolved but did not decode; leaving unresolved",
                ),
                issues.map { it.message },
            )
        }

    @Test
    fun `every failed image keeps its unresolved href and the rest resolve`() =
        runTest {
            val doc = VektorParser.parse(MIXED_DOCUMENT).doc

            val loaded = loadAssets(doc, TracingResolver(mutableListOf()), TracingDecoder(mutableListOf()))

            val refs =
                loaded.root.children
                    .filterIsInstance<SvgImage>()
                    .map { describe(it.href) }
            assertEquals(
                listOf("resolved 3x2", "unresolved missing.png", "resolved 3x2", "unresolved undecodable.png"),
                refs,
            )
        }
}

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
