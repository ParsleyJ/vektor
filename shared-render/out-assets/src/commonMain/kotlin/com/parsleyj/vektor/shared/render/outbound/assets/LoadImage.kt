package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.shared.render.domain.AssetRead
import com.parsleyj.vektor.shared.render.domain.AssetSource
import com.parsleyj.vektor.shared.render.domain.ImageCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.FlowCollector

/** What [loadImage] says of an image whose bytes, or whose bitmap, it did not get. */
private const val NOT_RESOLVED: String = "did not resolve"
private const val NOT_DECODED: String = "resolved but did not decode"

/** One asset load's results, shared by every kind of image reference in that document. */
internal class ImageLoads(
    private val source: AssetSource,
    private val codec: ImageCodec,
) {
    private val byHref: MutableMap<String, ImageLoad> = mutableMapOf()

    /** Return the shared decode for [href], or [warn] at this reference if it failed. */
    public suspend fun resolve(
        href: String,
        warn: (String) -> Unit,
    ): DecodedImage? {
        currentCoroutineContext().ensureActive()
        return when (
            val result =
                byHref.getOrPut(
                    key = href,
                ) { loadImage(href = href, source = source, codec = codec) }
        ) {
            is ImageLoad.Decoded -> {
                result.image
            }

            is ImageLoad.Failed -> {
                warn(result.problem)
                null
            }
        }
    }
}

private sealed interface ImageLoad {
    data class Decoded(
        val image: DecodedImage,
    ) : ImageLoad

    data class Failed(
        val problem: String,
    ) : ImageLoad
}

/**
 * Read [href] and decode the bytes. When either call returns `null` or
 * throws, return what went wrong so each referencing element can report it.
 *
 * Whether the calling coroutine is still active decides between a cancelled
 * load and a failed image, not the type of the exception. A cancelled caller
 * always ends cancelled, so a source or codec that ignores cancellation
 * cannot make its load go on. While the caller is active, a timeout or a
 * cancelled `Deferred` inside either call is a failed image like any other.
 *
 * **Gotcha:** the last catch takes [Throwable] because a browser error (a
 * rejected `fetch` on JS, a script that throws on Wasm) is neither an
 * [Exception] nor an [Error]. An [Error] is rethrown as-is. An exception that
 * the application's own `onIssue` throws while a nested SVG is drawn counts as
 * that picture failing.
 */
private suspend fun loadImage(
    href: String,
    source: AssetSource,
    codec: ImageCodec,
): ImageLoad {
    var problem = NOT_RESOLVED
    val decoded =
        try {
            val bytes = readBytes(source = source, href = href)
            if (bytes == null) {
                null
            } else {
                problem = NOT_DECODED
                codec.decode(bytes = bytes)
            }
        } catch (error: Error) {
            throw error
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            return ImageLoad.Failed(problem = "$problem (${describeOnOneLine(error = error)})")
        }
    currentCoroutineContext().ensureActive()
    return if (decoded == null) {
        ImageLoad.Failed(problem = problem)
    } else {
        ImageLoad.Decoded(image = decoded)
    }
}

/** Longest reason a warning quotes from an exception. */
private const val MAX_REASON_LENGTH: Int = 200

/** The message of [error], or its type when it has none, cut at [MAX_REASON_LENGTH]. */
private fun describeOnOneLine(error: Throwable): String =
    error.message
        .orEmpty()
        .ifBlank { error.toString().trim().trimEnd(':') }
        .trim()
        .lines()
        .joinToString(separator = " ") { it.trim() }
        .take(n = MAX_REASON_LENGTH)

/**
 * Read the bytes behind [href] with one collection of [source]: the found
 * bytes, `null` when the source does not handle [href], or the source's
 * failure rethrown unchanged.
 *
 * **Gotcha:** a read that ends after the load was cancelled surfaces as a
 * [kotlinx.coroutines.CancellationException], never as bytes or a failure.
 */
private suspend inline fun readBytes(
    source: AssetSource,
    href: String,
): ByteArray? {
    val sink = FirstRead()
    try {
        source.bytes(href = href).collect(collector = sink)
    } catch (abort: CancellationException) {
        if (abort !== sink.abort) {
            throw abort
        }
        currentCoroutineContext().ensureActive()
    }
    val read = sink.read ?: throw NoSuchElementException("Expected at least one element")
    return when (read) {
        is AssetRead.Found -> read.bytes
        AssetRead.Missing -> null
        is AssetRead.Failed -> throw read.reason
    }
}

/**
 * Takes the first [AssetRead] of one collection and aborts the upstream, as
 * `first()` does: the abort is a [CancellationException], and only the one
 * this collector threw counts as its own.
 */
internal class FirstRead : FlowCollector<AssetRead> {
    public var read: AssetRead? = null
        private set
    public var abort: CancellationException? = null
        private set

    override suspend fun emit(value: AssetRead) {
        read = value
        val signal = flowAbort()
        abort = signal
        throw signal
    }
}
