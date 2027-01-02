package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.shared.render.domain.AssetRead
import com.parsleyj.vektor.shared.render.domain.AssetSource
import com.parsleyj.vektor.shared.render.domain.ImageCodec
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame

/** [LoadAssets] driven through fake [AssetSource] and [ImageCodec] ports. */
class LoadAssetsTest {
    private val decodable = byteArrayOf(1)
    private val undecodable = byteArrayOf(2)

    @Test
    fun `reads images in document order then pattern tiles then feImage primitives`() =
        runTest {
            val doc = documentWith(first = "a.png", tileHref = "tile.png", feHref = "fe.png", last = "b.png")
            val source = FakeSource(found = setOf("a.png", "tile.png", "fe.png", "b.png"))
            LoadAssets().load(doc = doc, source = source, codec = FakeCodec()) {}
            assertEquals(expected = listOf("a.png", "b.png", "tile.png", "fe.png"), actual = source.reads)
        }

    @Test
    fun `decoded reads resolve every kind of image reference`() =
        runTest {
            val doc = documentWith(first = "a.png", tileHref = "tile.png", feHref = "fe.png", last = "b.png")
            val source = FakeSource(found = setOf("a.png", "tile.png", "fe.png", "b.png"))
            val issues = mutableListOf<SvgIssue>()
            val out = LoadAssets().load(doc = doc, source = source, codec = FakeCodec()) { issues += it }
            val children = out.root.children
            children.filterIsInstance<SvgImage>().forEach { assertIs<ImageRef.Resolved>(value = it.href) }
            val tile =
                assertIs<SvgImage>(
                    value =
                        children
                            .filterIsInstance<SvgPattern>()
                            .single()
                            .tile
                            .single(),
                )
            assertIs<ImageRef.Resolved>(value = tile.href)
            val primitive =
                assertIs<FilterPrimitive.Image>(
                    value =
                        children
                            .filterIsInstance<SvgFilter>()
                            .single()
                            .primitives
                            .single(),
                )
            assertIs<ImageRef.Resolved>(value = primitive.image)
            assertEquals(expected = emptyList(), actual = issues)
        }

    @Test
    fun `missing and undecodable reads stay unresolved with one warning each`() =
        runTest {
            val doc = documentWith(first = "a.png", tileHref = "tile.png", feHref = "fe.png", last = "b.png")
            val source = FakeSource(found = setOf("a.png", "fe.png"), undecodableHref = "fe.png")
            val issues = mutableListOf<SvgIssue>()
            val out = LoadAssets().load(doc = doc, source = source, codec = FakeCodec()) { issues += it }
            assertEquals(
                expected =
                    listOf(
                        "image href 'b.png' did not resolve; leaving unresolved",
                        "image href 'tile.png' did not resolve; leaving unresolved",
                        "feImage href 'fe.png' resolved but did not decode; primitive disabled",
                    ),
                actual = issues.map { it.message },
            )
            assertEquals(
                expected = listOf(Severity.Warning, Severity.Warning, Severity.Warning),
                actual =
                    issues.map {
                        it.severity
                    },
            )
            val images = out.root.children.filterIsInstance<SvgImage>()
            assertIs<ImageRef.Resolved>(value = images.first().href)
            assertIs<ImageRef.Unresolved>(value = images.last().href)
        }

    @Test
    fun `a failed read leaves its image unresolved and the warning says why`() =
        runTest {
            val source = AssetSource { flowOf(value = AssetRead.Failed(reason = IllegalStateException("disk gone"))) }
            assertEquals(
                expected =
                    listOf(
                        "image href 'a.png' did not resolve (disk gone); leaving unresolved",
                        "image href 'b.png' did not resolve (disk gone); leaving unresolved",
                        "image href 'tile.png' did not resolve (disk gone); leaving unresolved",
                        "feImage href 'fe.png' did not resolve (disk gone); primitive disabled",
                    ),
                actual =
                    warningsOf(
                        doc = documentWith(first = "a.png", tileHref = "tile.png", feHref = "fe.png", last = "b.png"),
                        source = source,
                    ),
            )
        }

    @Test
    fun `the read aborts the source after its first emission`() =
        runTest {
            val afterFirst = Marker()
            val source =
                AssetSource {
                    flow {
                        emit(value = AssetRead.Found(bytes = decodable))
                        afterFirst.isSet = true
                        emit(value = AssetRead.Missing)
                    }
                }
            val out = LoadAssets().load(doc = singleImage(), source = source, codec = FakeCodec()) {}
            assertFalse(actual = afterFirst.isSet)
            assertIs<ImageRef.Resolved>(
                value =
                    out.root.children
                        .filterIsInstance<SvgImage>()
                        .single()
                        .href,
            )
        }

    @Test
    fun `a first failure wins over a later throw of the source`() =
        runTest {
            val source =
                AssetSource {
                    flow {
                        emit(value = AssetRead.Failed(reason = IllegalStateException("disk gone")))
                        throw IllegalArgumentException("after the first read")
                    }
                }
            assertEquals(
                expected = listOf(element = "image href 'a.png' did not resolve (disk gone); leaving unresolved"),
                actual = warningsOf(doc = singleImage(), source = source),
            )
        }

    @Test
    fun `a cancellation of the source is a failed read while the load is active`() =
        runTest {
            val source = AssetSource { flow<AssetRead> { throw CancellationException("source cancelled") } }
            assertEquals(
                expected =
                    listOf(
                        element = "image href 'a.png' did not resolve (source cancelled); leaving unresolved",
                    ),
                actual = warningsOf(doc = singleImage(), source = source),
            )
        }

    @Test
    fun `a source that completes without a read is a failed read`() =
        runTest {
            assertEquals(
                expected =
                    listOf(
                        element = "image href 'a.png' did not resolve (Expected at least one element); leaving unresolved",
                    ),
                actual = warningsOf(doc = singleImage(), source = AssetSource { emptyFlow() }),
            )
        }

    @Test
    fun `a document with nothing to resolve comes back reference-equal`() =
        runTest {
            val doc = SvgDocument.fromRoot(root = Build.svg(viewBox = null, children = persistentListOf()))
            assertSame(
                expected = doc,
                actual =
                    LoadAssets().load(
                        doc = doc,
                        source = FakeSource(found = emptySet()),
                        codec = FakeCodec(),
                    ) {
                    },
            )
        }

    private suspend fun warningsOf(
        doc: SvgDocument,
        source: AssetSource,
    ): List<String> {
        val issues = mutableListOf<SvgIssue>()
        LoadAssets().load(doc = doc, source = source, codec = FakeCodec()) { issues += it }
        return issues.map { it.message }
    }

    private fun singleImage(): SvgDocument =
        SvgDocument.fromRoot(
            root =
                Build.svg(
                    viewBox = null,
                    children =
                        persistentListOf(
                            Build.image(href = ImageRef.Unresolved(href = "a.png"), width = 1f, height = 1f),
                        ),
                ),
        )

    private fun documentWith(
        first: String,
        tileHref: String,
        feHref: String,
        last: String,
    ): SvgDocument =
        SvgDocument.fromRoot(
            root =
                Build.svg(
                    viewBox = null,
                    children =
                        persistentListOf(
                            Build.image(href = ImageRef.Unresolved(href = first), width = 1f, height = 1f),
                            Build.pattern(
                                id = "p",
                                tile =
                                    persistentListOf(
                                        Build.image(
                                            href = ImageRef.Unresolved(href = tileHref),
                                            width = 1f,
                                            height = 1f,
                                        ),
                                    ),
                            ),
                            Build.filter(
                                id = "f",
                                primitives =
                                    persistentListOf(
                                        FilterPrimitive.Image(
                                            href = feHref,
                                            preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                                            image = ImageRef.Unresolved(href = feHref),
                                        ),
                                    ),
                            ),
                            Build.image(href = ImageRef.Unresolved(href = last), width = 1f, height = 1f),
                        ),
                ),
        )

    private inner class FakeSource(
        private val found: Set<String>,
        private val undecodableHref: String? = null,
    ) : AssetSource {
        val reads: MutableList<String> = mutableListOf()

        override fun bytes(href: String): Flow<AssetRead> {
            reads += href
            val read =
                when {
                    href !in found -> AssetRead.Missing
                    href == undecodableHref -> AssetRead.Found(bytes = undecodable)
                    else -> AssetRead.Found(bytes = decodable)
                }
            return flowOf(value = read)
        }
    }

    private inner class FakeCodec : ImageCodec {
        override suspend fun decode(bytes: ByteArray): DecodedImage? =
            if (bytes.contentEquals(other = decodable)) {
                DecodedImage(width = 1, height = 1, key = FakeKey)
            } else {
                null
            }
    }

    private object FakeKey : ImageRef.CustomKey

    private class Marker {
        var isSet: Boolean = false
    }
}
