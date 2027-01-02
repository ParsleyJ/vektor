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
 * Asset-load failures: a resolver or decoder that throws leaves its picture out
 * with a warning, and every failure reports the reason.
 */
class ImageAssetFailureTest {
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
}
