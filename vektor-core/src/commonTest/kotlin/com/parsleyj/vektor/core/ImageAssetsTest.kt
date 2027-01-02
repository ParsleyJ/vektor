package com.parsleyj.vektor.core

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.chain
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgG
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.NoopIssueSink

/**
 * The `<image>` asset machinery — [DataUriAssetResolver]
 * (RFC 2397), [AssetResolver.chain], and [loadAssets] (resolve +
 * decode every [ImageRef.Unresolved]; failures stay unresolved with a
 * Warning, lenient runtime).
 */
class ImageAssetsTest {
    /** An 8×8 PNG: top half red, bottom half blue (80 bytes). */
    private val pngBase64 =
        "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="
    private val pngDataUri = "data:image/png;base64,$pngBase64"

    /** How a message names [pngDataUri]. */
    private val shownDataUri = "data:image/png (${pngDataUri.length} characters)"

    // ---- DataUriAssetResolver --------------------------------------------------

    private val pg = BasicShapesProjectGeometry()

    @Test
    fun `base64 data uri round-trips to the encoded bytes`() =
        runTest {
            val bytes = DataUriAssetResolver().resolve(href = pngDataUri).let { checkNotNull(value = it) }
            assertEquals(expected = 80, actual = bytes.size)
            // PNG magic.
            assertEquals(expected = 0x89.toByte(), actual = bytes[0])
            assertEquals(expected = 'P'.code.toByte(), actual = bytes[1])
        }

    @Test
    fun `percent-encoded data uri decodes`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(
                        href = "data:image/svg+xml,%3Csvg%3E%20ok",
                    ).let { checkNotNull(value = it) }
            assertEquals(expected = "<svg> ok", actual = bytes.decodeToString())
        }

    @Test
    fun `data uri preserves unicode runs around escapes and handles incomplete endings`() =
        runTest {
            val resolver = DataUriAssetResolver()
            val prefix = "data:image/svg+xml,"
            assertNull(actual = resolver.resolve(href = "${prefix}abc%4"))
            assertContentEquals(
                expected = "abc\uD83D".encodeToByteArray(),
                actual = resolver.resolve(href = "${prefix}abc\uD83D"),
            )
            assertContentEquals(
                expected = "<svg>😀 é</svg>".encodeToByteArray(),
                actual = resolver.resolve(href = "$prefix<svg>😀%20é</svg>"),
            )
        }

    @Test
    fun `plus and literal characters survive the percent decode`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(
                        href = "data:text/plain,a+b%2Bc",
                    ).let { checkNotNull(value = it) }
            // RFC 2397 rides on URL syntax where '+' is literal in the path.
            assertEquals(expected = "a+b+c", actual = bytes.decodeToString())
        }

    @Test
    fun `malformed and foreign hrefs resolve to null`() =
        runTest {
            val r = DataUriAssetResolver()
            assertNull(actual = r.resolve(href = "https://example.com/icon.png"), message = "not a data: URI")
            assertNull(actual = r.resolve(href = "data:image/png;base64,@@@not-base64@@@"), message = "broken base64")
            assertNull(actual = r.resolve(href = "data:no-comma"), message = "missing the comma separator")
        }

    @Test
    fun `charset parameter is ignored for text payloads`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:text/plain;charset=utf-8,Hi")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = "Hi", actual = bytes.decodeToString())
        }

    @Test
    fun `bare utf8 token parameter is ignored`() =
        runTest {
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:text/plain;utf8,Hi")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = "Hi", actual = bytes.decodeToString())
        }

    @Test
    fun `base64 detected even with an intervening parameter`() =
        runTest {
            // ;charset before ;base64 must NOT defeat base64 detection: any
            // token in the parameter list equal to "base64" triggers base64
            // decoding.
            val bytes =
                DataUriAssetResolver()
                    .resolve(href = "data:image/png;charset=x;base64,$pngBase64")
                    .let { checkNotNull(value = it) }
            assertEquals(expected = 80, actual = bytes.size)
            assertEquals(expected = 0x89.toByte(), actual = bytes[0]) // PNG magic byte survives
        }

    // ---- loadAssets -------------------------------------------------------------

    /**
     * Decoder stub: reports [width]×[height] for any byte payload. Implements
     * [ImageRef.CustomKey] — the open escape hatch foreign decoders mint. A
     * `CustomKey` IS-A [ImageRef.Key], so it flows through
     * decode → [ImageRef.Resolved.key] as a first-class key; this is the
     * canonical authoring shape for a non-built-in decoder's handle, and the
     * `loadAssets`/projection tests below pin that it round-trips intact.
     */
    private class StubKey(
        val bytes: ByteArray,
    ) : ImageRef.CustomKey

    @Test
    fun `chain returns the first non-null resolution`() =
        runTest {
            val never = AssetResolver { null }
            val bytes = "hit".encodeToByteArray()
            val always = AssetResolver { bytes }
            assertSame(expected = bytes, actual = never.chain(other = always).resolve(href = "x"))
            assertSame(expected = bytes, actual = always.chain(other = never).resolve(href = "x"))
            assertNull(actual = never.chain(other = never).resolve(href = "x"))
        }

    @Test
    fun `loadAssets resolves a data-uri image in place`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = pngDataUri, x = 1f, y = 2f, width = 10f, height = 10f)
                    }
                }
            val decoder = stubDecoder()
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = decoder) { issues += it }
            assertTrue(actual = issues.isEmpty(), message = "clean load reports nothing; got $issues")
            val img = assertIs<SvgImage>(value = out.root.children.single())
            val resolved = assertIs<ImageRef.Resolved>(value = img.href)
            assertEquals(expected = 8, actual = resolved.width)
            assertEquals(expected = 8, actual = resolved.height)
            assertEquals(expected = 80, actual = assertIs<StubKey>(value = resolved.key).bytes.size)
            assertEquals(expected = 1, actual = decoder.calls)
        }

    @Test
    fun `unresolvable hrefs stay Unresolved with a warning`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = "file:missing.png", x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = stubDecoder()) { issues += it }
            val img = assertIs<SvgImage>(value = out.root.children.single())
            assertIs<ImageRef.Unresolved>(value = img.href)
            val issue = issues.single()
            assertEquals(expected = Severity.Warning, actual = issue.severity)
            assertTrue(actual = "missing.png" in issue.message, message = "names the href; got ${issue.message}")
        }

    @Test
    fun `failed decodes stay Unresolved with a warning`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = pngDataUri, x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val failing =
                object : ImageDecoder {
                    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
                }
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = failing) { issues += it }
            assertIs<ImageRef.Unresolved>(value = assertIs<SvgImage>(value = out.root.children.single()).href)
            assertEquals(expected = Severity.Warning, actual = issues.single().severity)
        }

    @Test
    fun `failed image decodes report the media type and length without the payload`() =
        runTest {
            val href = "data:image/png;base64," + "PRIVATE0".repeat(n = 25_000)
            val failing =
                object : ImageDecoder {
                    override suspend fun decode(bytes: ByteArray): DecodedImage? = null
                }
            for (doc in listOf(
                imageDocument(href = href),
                patternDocument(href = href),
                feImageDocument(href = href),
            )) {
                val issues = mutableListOf<SvgIssue>()
                assertSame(
                    expected = doc,
                    actual =
                        loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = failing) {
                            issues +=
                                it
                        },
                )
                val message = issues.single().message
                assertTrue(actual = message.length <= 300, message = "decode warning has ${message.length} characters")
                assertTrue(actual = "PRIVATE" !in message)
                assertTrue(actual = "data:image/png (${href.length} characters)" in message)
                assertTrue(actual = "did not decode" in message)
            }
        }

    @Test
    fun `nested svg-in-image flows to the decoder instead of being rejected`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(
                            href = "data:image/svg+xml,%3Csvg%3E",
                            x = 0f,
                            y = 0f,
                            width = 4f,
                            height = 4f,
                        )
                    }
                }
            val issues = mutableListOf<SvgIssue>()
            // The mediatype gate is GONE: svg+xml payloads resolve
            // and reach the decoder, which decides (the render tier's
            // SvgAwareImageDecoder rasterizes them; this stub happily decodes).
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = stubDecoder()) { issues += it }
            assertIs<ImageRef.Resolved>(
                value = assertIs<SvgImage>(value = out.root.children.single()).href,
            )
            assertTrue(actual = issues.isEmpty(), message = "no rejection issue anymore; got $issues")
        }

    @Test
    fun `base64 nested svg-in-image also flows to the decoder`() =
        runTest {
            // data:image/svg+xml;base64,PHN2Zz4= — base64 svg+xml payloads
            // resolve and reach the decoder too.
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(
                            href = "data:image/svg+xml;base64,PHN2Zz4=",
                            x = 0f,
                            y = 0f,
                            width = 4f,
                            height = 4f,
                        )
                    }
                }
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = stubDecoder()) { issues += it }
            assertIs<ImageRef.Resolved>(
                value = assertIs<SvgImage>(value = out.root.children.single()).href,
            )
            assertTrue(actual = issues.isEmpty(), message = "no rejection issue anymore; got $issues")
        }

    @Test
    fun `documents without unresolved images come back reference-equal`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) { circle(cx = 0f, cy = 0f, r = 1f) }
                }
            assertSame(
                expected = doc,
                actual = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = stubDecoder()),
            )
        }

    // ---- projection ---------------------------------------------------------------

    @Test
    fun `a resolved image projects to an ImageLike with the declared dst`() {
        lateinit var node: SvgImage
        val doc =
            Build.document {
                svg(viewBox = null) {
                    node =
                        image(
                            href = resolvedImage(),
                            x = 5f,
                            y = 6f,
                            width = 20f,
                            height = 10f,
                            transform = Affine.translate(tx = 1f, ty = 0f),
                        )
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val img = assertIs<ImageLike>(value = root.children.single())
        assertEquals(expected = node.nodeId, actual = img.nodeId)
        assertEquals(expected = Rect(x = 5f, y = 6f, width = 20f, height = 10f), actual = img.dst)
        assertEquals(expected = Affine.translate(tx = 1f, ty = 0f), actual = img.ctm)
        assertEquals(expected = PreserveAspectRatio.DEFAULT, actual = img.fit)
    }

    @Test
    fun `auto width and height fall back to the intrinsic size`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(href = resolvedImage(width = 16, height = 4), x = 0f, y = 0f)
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        val img = assertIs<ImageLike>(value = root.children.single())
        assertEquals(expected = Rect(x = 0f, y = 0f, width = 16f, height = 4f), actual = img.dst)
    }

    @Test
    fun `a single auto dimension keeps the intrinsic aspect ratio`() {
        // SVG2 default sizing: height = width x (ih/iw), NOT the raw
        // intrinsic height (pinned by structure/image/no-height-non-square).
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(href = resolvedImage(width = 16, height = 4), x = 0f, y = 0f, width = 8f)
                    image(href = resolvedImage(width = 16, height = 4), x = 0f, y = 0f, height = 8f)
                }
            }
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null, onIssue = NoopIssueSink).single())
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 8f, height = 2f),
            actual = assertIs<ImageLike>(value = root.children[0]).dst,
        )
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 32f, height = 8f),
            actual = assertIs<ImageLike>(value = root.children[1]).dst,
        )
    }

    @Test
    fun `an unresolved image with declared dims projects and reports`() {
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(href = "data:x", x = 0f, y = 0f, width = 10f, height = 10f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null) { issues += it }.single())
        val img = assertIs<ImageLike>(value = root.children.single())
        assertIs<ImageRef.Unresolved>(value = img.source)
        assertEquals(
            expected = Rect(x = 0f, y = 0f, width = 10f, height = 10f),
            actual = img.dst,
            message = "bounds preserved per the lenient contract",
        )
        assertEquals(expected = Severity.Warning, actual = issues.single().severity)
    }

    @Test
    fun `an unsizable image projects to nothing`() {
        // Unresolved + auto dims: no intrinsic size to fall back to.
        val doc =
            Build.document {
                svg(viewBox = null) {
                    image(href = "data:x", x = 0f, y = 0f)
                    rect(x = 0f, y = 0f, width = 1f, height = 1f)
                }
            }
        val issues = mutableListOf<SvgIssue>()
        val root = assertIs<Container>(value = pg(doc = doc, viewport = null) { issues += it }.single())
        assertEquals(expected = 1, actual = root.children.size, message = "only the rect renders")
        assertTrue(actual = issues.isNotEmpty())
    }

    @Test
    fun `loadAssets resolves an image inside a pattern tile`() =
        runTest {
            // Arrange: pattern tile = [image(href=pngDataUri)]; the image sits off
            // the container tree, reachable only by descending into the tile.
            val tileImage =
                Build.image(
                    href = ImageRef.Unresolved(href = pngDataUri),
                    x = 0f,
                    y = 0f,
                    width = 10f,
                    height = 10f,
                )
            val pat =
                Build.pattern(
                    id = "pat",
                    tile = persistentListOf(tileImage),
                    width = Length(value = 10f, unit = LengthUnit.USER),
                    height = Length(value = 10f, unit = LengthUnit.USER),
                )
            val doc =
                SvgDocument.fromRoot(
                    root =
                        Build.svg(
                            viewBox = null,
                            children = persistentListOf(pat),
                        ),
                )

            val decoder = stubDecoder()
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = decoder) { issues += it }

            // Retrieve the pattern from the output document.
            val outPat =
                out.root.children
                    .filterIsInstance<SvgPattern>()
                    .single()
            val outImage = assertIs<SvgImage>(value = outPat.tile.single())

            assertIs<ImageRef.Resolved>(
                value = outImage.href,
                message = "tile <image> must be Resolved after loadAssets; was ${outImage.href::class.simpleName}",
            )
            assertTrue(actual = issues.isEmpty(), message = "clean tile-image load must not emit issues; got $issues")
            assertEquals(
                expected = 1,
                actual = decoder.calls,
                message = "decoder must be called exactly once for the tile image",
            )
        }

    @Test
    fun `loadAssets resolves an image nested in a g inside a pattern tile`() =
        runTest {
            // Arrange: pattern tile = [g { image(...) }]; the image is one level
            // deeper inside a tile container.
            val tileImage =
                Build.image(
                    href = ImageRef.Unresolved(href = pngDataUri),
                    x = 0f,
                    y = 0f,
                    width = 10f,
                    height = 10f,
                )
            val tileG =
                Build.g(
                    children = persistentListOf(tileImage),
                )
            val pat =
                Build.pattern(
                    id = "pat",
                    tile = persistentListOf(tileG),
                    width = Length(value = 10f, unit = LengthUnit.USER),
                    height = Length(value = 10f, unit = LengthUnit.USER),
                )
            val doc =
                SvgDocument.fromRoot(
                    root =
                        Build.svg(
                            viewBox = null,
                            children = persistentListOf(pat),
                        ),
                )

            val decoder = stubDecoder()
            val issues = mutableListOf<SvgIssue>()
            val out = loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = decoder) { issues += it }

            // Retrieve the pattern from the output document and descend into its tile.
            val outPat =
                out.root.children
                    .filterIsInstance<SvgPattern>()
                    .single()
            val outG = assertIs<SvgG>(value = outPat.tile.single())
            val outImage = assertIs<SvgImage>(value = outG.children.single())

            assertIs<ImageRef.Resolved>(
                value = outImage.href,
                message = "tile <image> nested in <g> must be Resolved; was ${outImage.href::class.simpleName}",
            )
            assertEquals(
                expected = 1,
                actual = decoder.calls,
                message = "decoder must be called once for the nested tile image",
            )
        }

    // ---- cancellation while the resolver runs -----------------------------

    @Test
    fun `loadAssets ends cancelled when cancelled while resolving an image`() =
        runTest {
            val decoder = stubDecoder()
            val failure =
                loadWithSelfCancellingResolver(doc = imageDocument(), decoder = decoder) { ByteArray(size = 1) }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `loadAssets ends cancelled when cancelled while resolving a pattern tile image`() =
        runTest {
            val decoder = stubDecoder()
            val failure =
                loadWithSelfCancellingResolver(doc = patternDocument(), decoder = decoder) { ByteArray(size = 1) }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `cancellation wins over a resolver exception`() =
        runTest {
            val decoder = stubDecoder()
            val failure =
                loadWithSelfCancellingResolver(
                    doc = imageDocument(),
                    decoder = decoder,
                ) { error(message = "resolver failed") }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `loadAssets ends cancelled when the resolver returns null after cancelling`() =
        runTest {
            val decoder = stubDecoder()
            val failure = loadWithSelfCancellingResolver(doc = imageDocument(), decoder = decoder) { null }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `cancellation wins over a resolver's own cancellation`() =
        runTest {
            val decoder = stubDecoder()
            val failure =
                loadWithSelfCancellingResolver(
                    doc = imageDocument(),
                    decoder = decoder,
                ) { throw CancellationException("resolver") }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `a load cancelled while the resolver waits ends cancelled whatever the resolver does then`() =
        runTest {
            val outcomes =
                listOf<(CancellationException) -> ByteArray?>(
                    { throw it },
                    { error(message = "resolver failed") },
                    { ByteArray(size = 1) },
                    { null },
                )
            for (outcome in outcomes) {
                val decoder = stubDecoder()
                var failure: Throwable? = null
                val load =
                    launch {
                        failure =
                            runCatching {
                                loadAssets(
                                    doc = imageDocument(),
                                    resolver = WaitingResolver(outcome = outcome),
                                    decoder = decoder,
                                ) {
                                    fail(message = "a cancelled load must not warn")
                                }
                            }.exceptionOrNull()
                    }
                yield() // the load now waits in its resolver
                load.cancelAndJoin()
                assertIs<CancellationException>(value = failure)
                assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
            }
        }

    @Test
    fun `a timeout around the load ends it without a warning`() =
        runTest {
            assertFailsWith<TimeoutCancellationException> {
                withTimeout(timeMillis = 10) {
                    loadAssets(
                        doc = imageDocument(),
                        resolver =
                            WaitingResolver {
                                throw it
                            },
                        decoder = stubDecoder(),
                    ) { fail(message = "a cancelled load must not warn") }
                }
            }
        }

    @Test
    fun `a resolver error surfaces unchanged even when cancelled`() =
        runTest {
            val decoder = stubDecoder()
            val thrown = AssertionError("resolver")
            val failure = loadWithSelfCancellingResolver(doc = imageDocument(), decoder = decoder) { throw thrown }
            assertSame(expected = thrown, actual = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `loadAssets ends cancelled when cancelled while resolving a raster feImage`() =
        runTest {
            val decoder = stubDecoder()
            val failure =
                loadWithSelfCancellingResolver(doc = feImageDocument(), decoder = decoder) { ByteArray(size = 1) }
            assertIs<CancellationException>(value = failure)
            assertEquals(expected = 0, actual = decoder.calls, message = "a cancelled load must not decode")
        }

    @Test
    fun `a resolver error surfaces unchanged when not cancelled`() =
        runTest {
            val thrown = AssertionError("resolver")
            val failure =
                runCatching {
                    loadAssets(
                        doc = imageDocument(),
                        resolver = AssetResolver { throw thrown },
                        decoder = stubDecoder(),
                    )
                }.exceptionOrNull()
            assertSame(expected = thrown, actual = failure)
        }

    // ---- a resolver that throws -----------------------------------------------

    @Test
    fun `a resolver exception leaves the picture unresolved with one warning that says why`() =
        runTest {
            val expected =
                listOf(
                    imageDocument() to "image href '$shownDataUri' did not resolve (offline); leaving unresolved",
                    patternDocument() to "image href '$shownDataUri' did not resolve (offline); leaving unresolved",
                    feImageDocument() to "feImage href '$shownDataUri' did not resolve (offline); primitive disabled",
                )
            for (case in expected) {
                val decoder = stubDecoder()
                val issues = mutableListOf<SvgIssue>()
                val out =
                    loadAssets(
                        doc = case.first,
                        resolver = AssetResolver { error(message = "offline") },
                        decoder = decoder,
                    ) {
                        issues +=
                            it
                    }
                assertSame(expected = case.first, actual = out, message = "nothing resolved, so nothing changes")
                assertEquals(
                    expected =
                        listOf(
                            element = SvgIssue(severity = Severity.Warning, message = case.second, source = null),
                        ),
                    actual = issues,
                )
                assertEquals(expected = 0, actual = decoder.calls)
            }
        }

    @Test
    fun `the pictures after a resolver exception still load and each failure warns`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = "a.png", x = 0f, y = 0f, width = 4f, height = 4f)
                        image(href = pngDataUri, x = 0f, y = 0f, width = 4f, height = 4f)
                        image(href = "b.png", x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val offline = AssetResolver { href -> error(message = "no route to $href") }
            val issues = mutableListOf<SvgIssue>()
            val out =
                loadAssets(
                    doc = doc,
                    resolver = DataUriAssetResolver().chain(other = offline),
                    decoder = stubDecoder(),
                ) {
                    issues +=
                        it
                }
            assertEquals(expected = listOf("a.png", "b.png"), actual = unresolvedHrefs(doc = out))
            assertEquals(
                expected =
                    listOf(
                        "image href 'a.png' did not resolve (no route to a.png); leaving unresolved",
                        "image href 'b.png' did not resolve (no route to b.png); leaving unresolved",
                    ),
                actual = issues.map { it.message },
            )
        }

    @Test
    fun `the reason in the warning is one short line and falls back to the exception type`() =
        runTest {
            val type = IllegalStateException().toString()
            assertEquals(
                expected = "(first second)",
                actual = reasonFor(thrown = IllegalStateException("first\n  second\r\n")),
            )
            assertEquals(expected = "($type)", actual = reasonFor(thrown = IllegalStateException()))
            assertEquals(expected = "($type)", actual = reasonFor(thrown = IllegalStateException(" \n")))
            assertEquals(
                expected = "(${"x".repeat(n = 200)})",
                actual = reasonFor(thrown = IllegalStateException("x".repeat(n = 201))),
            )
        }

    @Test
    fun `a timeout inside the resolver is a failed picture and the next one still loads`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = "slow.png", x = 0f, y = 0f, width = 4f, height = 4f)
                        image(href = pngDataUri, x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val slow = AssetResolver { withTimeout(timeMillis = 5_000) { awaitCancellation() } }
            val issues = mutableListOf<SvgIssue>()
            val out =
                loadAssets(doc = doc, resolver = DataUriAssetResolver().chain(other = slow), decoder = stubDecoder()) {
                    issues +=
                        it
                }
            assertEquals(expected = listOf(element = "slow.png"), actual = unresolvedHrefs(doc = out))
            assertContains(
                charSequence = issues.single().message,
                other = "image href 'slow.png' did not resolve (Timed out",
            )
        }

    @Test
    fun `a cancellation from elsewhere is a failed picture while the caller is active`() =
        runTest {
            val gone = CompletableDeferred<ByteArray>()
            gone.cancel(cause = CancellationException("download dropped"))
            val issues = mutableListOf<SvgIssue>()
            loadAssets(doc = imageDocument(), resolver = AssetResolver { gone.await() }, decoder = stubDecoder()) {
                issues +=
                    it
            }
            assertContains(charSequence = issues.single().message, other = "did not resolve (download dropped)")
        }

    // ---- a decoder that throws ------------------------------------------------

    @Test
    fun `a decoder exception leaves the picture unresolved with one warning that says why`() =
        runTest {
            val expected =
                listOf(
                    imageDocument() to
                        "image href '$shownDataUri' resolved but did not decode (bad data); leaving unresolved",
                    patternDocument() to
                        "image href '$shownDataUri' resolved but did not decode (bad data); leaving unresolved",
                    feImageDocument() to
                        "feImage href '$shownDataUri' resolved but did not decode (bad data); primitive disabled",
                )
            for (case in expected) {
                val issues = mutableListOf<SvgIssue>()
                val out =
                    loadAssets(
                        doc = case.first,
                        resolver = DataUriAssetResolver(),
                        decoder =
                            LambdaDecoder {
                                error(message = "bad data")
                            },
                    ) {
                        issues +=
                            it
                    }
                assertSame(expected = case.first, actual = out, message = "nothing decoded, so nothing changes")
                assertEquals(
                    expected =
                        listOf(
                            element = SvgIssue(severity = Severity.Warning, message = case.second, source = null),
                        ),
                    actual = issues,
                )
            }
        }

    @Test
    fun `a timeout inside the decoder is a failed picture and the next one still loads`() =
        runTest {
            val doc =
                Build.document {
                    svg(viewBox = null) {
                        image(href = "slow.png", x = 0f, y = 0f, width = 4f, height = 4f)
                        image(href = "b.png", x = 0f, y = 0f, width = 4f, height = 4f)
                    }
                }
            val decoder =
                LambdaDecoder { bytes ->
                    if (bytes.decodeToString() == "slow.png") {
                        withTimeout(timeMillis = 5_000) { awaitCancellation() }
                    }
                    DecodedImage(width = 8, height = 8, key = StubKey(bytes = bytes))
                }
            val issues = mutableListOf<SvgIssue>()
            val out =
                loadAssets(doc = doc, resolver = AssetResolver { it.encodeToByteArray() }, decoder = decoder) {
                    issues +=
                        it
                }
            assertEquals(expected = listOf(element = "slow.png"), actual = unresolvedHrefs(doc = out))
            assertContains(
                charSequence = issues.single().message,
                other = "image href 'slow.png' resolved but did not decode (Timed out",
            )
        }

    @Test
    fun `a load cancelled while the decoder runs ends cancelled whatever the decoder does then`() =
        runTest {
            val outcomes =
                listOf<(CancellationException) -> DecodedImage?>(
                    { throw it },
                    { error(message = "decoder failed") },
                    { DecodedImage(width = 8, height = 8, key = StubKey(bytes = ByteArray(size = 0))) },
                    { null },
                )
            for (outcome in outcomes) {
                for (doc in listOf(imageDocument(), patternDocument(), feImageDocument())) {
                    val decoder =
                        LambdaDecoder {
                            try {
                                awaitCancellation()
                            } catch (error: CancellationException) {
                                outcome(error)
                            }
                        }
                    var failure: Throwable? = null
                    val load =
                        launch {
                            failure =
                                runCatching {
                                    loadAssets(doc = doc, resolver = DataUriAssetResolver(), decoder = decoder) {
                                        fail(message = "a cancelled load must not warn")
                                    }
                                }.exceptionOrNull()
                        }
                    yield() // the load now waits in its decoder
                    load.cancelAndJoin()
                    assertIs<CancellationException>(value = failure)
                }
            }
        }

    @Test
    fun `a decoder error surfaces unchanged`() =
        runTest {
            val thrown = AssertionError("decoder")
            val failure =
                runCatching {
                    loadAssets(
                        doc = imageDocument(),
                        resolver = DataUriAssetResolver(),
                        decoder = LambdaDecoder { throw thrown },
                    )
                }.exceptionOrNull()
            assertSame(expected = thrown, actual = failure)
        }

    private fun unresolvedHrefs(doc: SvgDocument): List<String> =
        doc.root.children
            .map { assertIs<SvgImage>(value = it).href }
            .filterIsInstance<ImageRef.Unresolved>()
            .map { it.href }

    /** The bracketed reason in the warning for a picture whose resolver throws [thrown]. */
    private suspend fun reasonFor(thrown: Exception): String {
        val issues = mutableListOf<SvgIssue>()
        loadAssets(doc = imageDocument(), resolver = AssetResolver { throw thrown }, decoder = stubDecoder()) {
            issues +=
                it
        }
        val message = issues.single().message
        assertEquals(expected = 1, actual = message.lines().size, message = message)
        return message
            .substringAfter(
                delimiter = "did not resolve ",
            ).substringBefore(delimiter = "; leaving unresolved")
    }

    private suspend fun loadWithSelfCancellingResolver(
        doc: SvgDocument,
        decoder: ImageDecoder,
        outcome: () -> ByteArray?,
    ): Throwable? {
        var failure: Throwable? = null
        coroutineScope {
            launch {
                failure =
                    runCatching {
                        loadAssets(doc = doc, resolver = SelfCancellingResolver(outcome = outcome), decoder = decoder) {
                            fail(message = "a cancelled load must not warn")
                        }
                    }.exceptionOrNull()
            }.join()
        }
        return failure
    }

    private fun imageDocument(href: String = pngDataUri): SvgDocument =
        Build.document {
            svg(viewBox = null) {
                image(href = href, x = 0f, y = 0f, width = 4f, height = 4f)
            }
        }

    private fun patternDocument(href: String = pngDataUri): SvgDocument =
        SvgDocument.fromRoot(
            root =
                Build.svg(
                    viewBox = null,
                    children =
                        persistentListOf(
                            Build.pattern(
                                id = "pat",
                                tile =
                                    persistentListOf(
                                        Build.image(
                                            href = ImageRef.Unresolved(href = href),
                                            x = 0f,
                                            y = 0f,
                                            width = 10f,
                                            height = 10f,
                                        ),
                                    ),
                                width = Length(value = 10f, unit = LengthUnit.USER),
                                height = Length(value = 10f, unit = LengthUnit.USER),
                            ),
                        ),
                ),
        )

    private fun feImageDocument(href: String = pngDataUri): SvgDocument =
        Build.document {
            svg(viewBox = null) {
                filter(
                    id = "f",
                    primitives =
                        persistentListOf(
                            FilterPrimitive.Image(
                                href = href,
                                preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                                image = ImageRef.Unresolved(href = href),
                            ),
                        ),
                )
                rect(
                    x = 0f,
                    y = 0f,
                    width = 4f,
                    height = 4f,
                    style = Style(filter = FilterValue.Ref(id = "f")),
                )
            }
        }

    private class LambdaDecoder(
        private val block: suspend (ByteArray) -> DecodedImage?,
    ) : ImageDecoder {
        override suspend fun decode(bytes: ByteArray): DecodedImage? = block(bytes)
    }

    /** Cancels its own coroutine, then returns or throws whatever [outcome] does. */
    private class SelfCancellingResolver(
        private val outcome: () -> ByteArray?,
    ) : AssetResolver {
        override suspend fun resolve(href: String): ByteArray? {
            currentCoroutineContext().cancel()
            return outcome()
        }
    }

    /** Suspends until cancelled, then returns or throws whatever [outcome] does. */
    private class WaitingResolver(
        private val outcome: (CancellationException) -> ByteArray?,
    ) : AssetResolver {
        override suspend fun resolve(href: String): ByteArray? =
            try {
                awaitCancellation()
            } catch (error: CancellationException) {
                outcome(error)
            }
    }

    // ---- tile <image> asset loading ---------------------------------
    //
    // The tests below pin that loadAssets reaches a tile SvgImage: doc.walk()
    // recurses into SvgPattern.tile, and tile nodes are reachable by NodeId for
    // the in-place attribute update.

    private fun stubDecoder(
        width: Int = 8,
        height: Int = 8,
    ) = object : ImageDecoder {
        var calls = 0

        override suspend fun decode(bytes: ByteArray): DecodedImage? {
            calls++
            return DecodedImage(width = width, height = height, key = StubKey(bytes = bytes))
        }
    }

    private fun resolvedImage(
        width: Int = 8,
        height: Int = 8,
    ): ImageRef.Resolved = ImageRef.Resolved(key = StubKey(bytes = ByteArray(size = 0)), width = width, height = height)
}
