package com.parsleyj.vektor.core.internal.domain

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgPattern
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame

/** [LoadAssets] driven through fake [AssetSource] and [ImageCodec] ports. */
class LoadAssetsTest {
    private val decodable = byteArrayOf(1)
    private val undecodable = byteArrayOf(2)

    @Test
    fun `reads images in document order, then pattern tiles, then feImage primitives`() =
        runTest {
            val doc = documentWith("a.png", "tile.png", "fe.png", "b.png")
            val source = FakeSource(found = setOf("a.png", "tile.png", "fe.png", "b.png"))
            LoadAssets()(doc, source, FakeCodec()) {}
            assertEquals(listOf("a.png", "b.png", "tile.png", "fe.png"), source.reads)
        }

    @Test
    fun `decoded reads resolve every kind of image reference`() =
        runTest {
            val doc = documentWith("a.png", "tile.png", "fe.png", "b.png")
            val source = FakeSource(found = setOf("a.png", "tile.png", "fe.png", "b.png"))
            val issues = mutableListOf<SvgIssue>()
            val out = LoadAssets()(doc, source, FakeCodec()) { issues += it }
            val children = out.root.children
            children.filterIsInstance<SvgImage>().forEach { assertIs<ImageRef.Resolved>(it.href) }
            val tile =
                assertIs<SvgImage>(
                    children
                        .filterIsInstance<SvgPattern>()
                        .single()
                        .tile
                        .single(),
                )
            assertIs<ImageRef.Resolved>(tile.href)
            val primitive =
                assertIs<FilterPrimitive.Image>(
                    children
                        .filterIsInstance<SvgFilter>()
                        .single()
                        .primitives
                        .single(),
                )
            assertIs<ImageRef.Resolved>(primitive.image)
            assertEquals(emptyList(), issues)
        }

    @Test
    fun `missing and undecodable reads stay unresolved with one warning each`() =
        runTest {
            val doc = documentWith("a.png", "tile.png", "fe.png", "b.png")
            val source = FakeSource(found = setOf("a.png", "fe.png"), undecodableHref = "fe.png")
            val issues = mutableListOf<SvgIssue>()
            val out = LoadAssets()(doc, source, FakeCodec()) { issues += it }
            assertEquals(
                listOf(
                    "image href 'b.png' did not resolve; leaving unresolved",
                    "image href 'tile.png' did not resolve; leaving unresolved",
                    "feImage href 'fe.png' resolved but did not decode; primitive disabled",
                ),
                issues.map { it.message },
            )
            assertEquals(listOf(Severity.Warning, Severity.Warning, Severity.Warning), issues.map { it.severity })
            val images = out.root.children.filterIsInstance<SvgImage>()
            assertIs<ImageRef.Resolved>(images.first().href)
            assertIs<ImageRef.Unresolved>(images.last().href)
        }

    @Test
    fun `a failed read rethrows the source's exception`() =
        runTest {
            val failure = IllegalStateException("disk gone")
            val source = AssetSource { flowOf(AssetRead.Failed(failure)) }
            val thrown =
                assertFailsWith<IllegalStateException> {
                    LoadAssets()(documentWith("a.png", "tile.png", "fe.png", "b.png"), source, FakeCodec()) {}
                }
            assertSame(failure, thrown)
        }

    @Test
    fun `the read aborts the source after its first emission`() =
        runTest {
            val afterFirst = Marker()
            val source =
                AssetSource {
                    flow {
                        emit(AssetRead.Found(decodable))
                        afterFirst.isSet = true
                        emit(AssetRead.Missing)
                    }
                }
            val out = LoadAssets()(singleImage(), source, FakeCodec()) {}
            assertFalse(afterFirst.isSet)
            assertIs<ImageRef.Resolved>(
                out.root.children
                    .filterIsInstance<SvgImage>()
                    .single()
                    .href,
            )
        }

    @Test
    fun `a first failure wins over a later throw of the source`() =
        runTest {
            val failure = IllegalStateException("disk gone")
            val source =
                AssetSource {
                    flow {
                        emit(AssetRead.Failed(failure))
                        throw IllegalArgumentException("after the first read")
                    }
                }
            val thrown =
                assertFailsWith<IllegalStateException> {
                    LoadAssets()(singleImage(), source, FakeCodec()) {}
                }
            assertSame(failure, thrown)
        }

    @Test
    fun `a cancellation of the source before any read keeps its identity`() =
        runTest {
            val cancellation = CancellationException("source cancelled")
            val source = AssetSource { flow<AssetRead> { throw cancellation } }
            val thrown =
                assertFailsWith<CancellationException> {
                    LoadAssets()(singleImage(), source, FakeCodec()) {}
                }
            assertSame(cancellation, thrown)
        }

    @Test
    fun `a source that completes without a read fails as first() does`() =
        runTest {
            val source = AssetSource { emptyFlow() }
            assertFailsWith<NoSuchElementException> {
                LoadAssets()(singleImage(), source, FakeCodec()) {}
            }
        }

    @Test
    fun `a document with nothing to resolve comes back reference-equal`() =
        runTest {
            val doc = SvgDocument.fromRoot(Build.svg(viewBox = null, children = persistentListOf()))
            assertSame(doc, LoadAssets()(doc, FakeSource(found = emptySet()), FakeCodec()) {})
        }

    private fun singleImage(): SvgDocument =
        SvgDocument.fromRoot(
            Build.svg(
                viewBox = null,
                children = persistentListOf(Build.image(href = ImageRef.Unresolved("a.png"), width = 1f, height = 1f)),
            ),
        )

    private fun documentWith(
        first: String,
        tileHref: String,
        feHref: String,
        last: String,
    ): SvgDocument =
        SvgDocument.fromRoot(
            Build.svg(
                viewBox = null,
                children =
                    persistentListOf(
                        Build.image(href = ImageRef.Unresolved(first), width = 1f, height = 1f),
                        Build.pattern(
                            id = "p",
                            tile = persistentListOf(Build.image(href = ImageRef.Unresolved(tileHref), width = 1f, height = 1f)),
                        ),
                        Build.filter(
                            id = "f",
                            primitives =
                                persistentListOf(
                                    FilterPrimitive.Image(
                                        href = feHref,
                                        preserveAspectRatio = PreserveAspectRatio.DEFAULT,
                                        image = ImageRef.Unresolved(feHref),
                                    ),
                                ),
                        ),
                        Build.image(href = ImageRef.Unresolved(last), width = 1f, height = 1f),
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
                    href == undecodableHref -> AssetRead.Found(undecodable)
                    else -> AssetRead.Found(decodable)
                }
            return flowOf(read)
        }
    }

    private inner class FakeCodec : ImageCodec {
        override suspend fun decode(bytes: ByteArray): DecodedImage? =
            if (bytes.contentEquals(decodable)) {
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
