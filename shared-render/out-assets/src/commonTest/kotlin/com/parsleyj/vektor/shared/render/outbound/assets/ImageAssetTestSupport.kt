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

/** An 8×8 PNG: top half red, bottom half blue (80 bytes). */
internal val pngBase64: String =
    "iVBORw0KGgoAAAANSUhEUgAAAAgAAAAICAIAAABLbSncAAAAF0lEQVR4nGP4z8CAFWEXJU+CqoZhlwAA6TA/wcv07EsAAAAASUVORK5CYII="

internal val pngDataUri: String = "data:image/png;base64,$pngBase64"

/** How a message names [pngDataUri]. */
internal val shownDataUri: String = "data:image/png (${pngDataUri.length} characters)"

/**
 * Decoder stub: reports width×height for any byte payload. Implements
 * [ImageRef.CustomKey] — the open escape hatch foreign decoders mint.
 */
internal class StubKey(
    val bytes: ByteArray,
) : ImageRef.CustomKey

internal fun unresolvedHrefs(doc: SvgDocument): List<String> =
    doc.root.children
        .map { assertIs<SvgImage>(value = it).href }
        .filterIsInstance<ImageRef.Unresolved>()
        .map { it.href }

/** The bracketed reason in the warning for a picture whose resolver throws [thrown]. */
internal suspend fun reasonFor(thrown: Exception): String {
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

internal suspend fun loadWithSelfCancellingResolver(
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

internal fun imageDocument(href: String = pngDataUri): SvgDocument =
    Build.document {
        svg(viewBox = null) {
            image(href = href, x = 0f, y = 0f, width = 4f, height = 4f)
        }
    }

internal fun patternDocument(href: String = pngDataUri): SvgDocument =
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

internal fun feImageDocument(href: String = pngDataUri): SvgDocument =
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

internal class LambdaDecoder(
    private val block: suspend (ByteArray) -> DecodedImage?,
) : ImageDecoder {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = block(bytes)
}

/** Cancels its own coroutine, then returns or throws whatever [outcome] does. */
internal class SelfCancellingResolver(
    private val outcome: () -> ByteArray?,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        currentCoroutineContext().cancel()
        return outcome()
    }
}

/** Suspends until cancelled, then returns or throws whatever [outcome] does. */
internal class WaitingResolver(
    private val outcome: (CancellationException) -> ByteArray?,
) : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? =
        try {
            awaitCancellation()
        } catch (error: CancellationException) {
            outcome(error)
        }
}

internal class StubDecoder(
    private val width: Int = 8,
    private val height: Int = 8,
) : ImageDecoder {
    var calls = 0

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        calls++
        return DecodedImage(width = width, height = height, key = StubKey(bytes = bytes))
    }
}

internal fun stubDecoder(
    width: Int = 8,
    height: Int = 8,
): StubDecoder = StubDecoder(width = width, height = height)

internal fun resolvedImage(
    width: Int = 8,
    height: Int = 8,
): ImageRef.Resolved = ImageRef.Resolved(key = StubKey(bytes = ByteArray(size = 0)), width = width, height = height)
