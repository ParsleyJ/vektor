package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.build.circle
import com.parsleyj.vektor.build.document
import com.parsleyj.vektor.build.filter
import com.parsleyj.vektor.build.image
import com.parsleyj.vektor.build.rect
import com.parsleyj.vektor.build.svg
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DataUriAssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.NoopIssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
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
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.ImageLike
import com.parsleyj.vektor.shared.project.assembly.ProjectAssembly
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

/**
 * The [loadAssets] part of the `<image>` asset machinery: resolution of `<image>`,
 * pattern tiles and `feImage` primitives, projection of resolved images, and
 * cancellation while the resolver runs.
 */
class ImageAssetLoadingTest {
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
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, viewport = null, budget = CreationBudget(), issues = NoopIssueSink).single())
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
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, viewport = null, budget = CreationBudget(), issues = NoopIssueSink).single())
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
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, viewport = null, budget = CreationBudget(), issues = NoopIssueSink).single())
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
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, viewport = null, onIssue = { issues += it }).single())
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
        val root = assertIs<Container>(value = ProjectAssembly.pipeline().renderTree(document = doc, viewport = null, onIssue = { issues += it }).single())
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
}
