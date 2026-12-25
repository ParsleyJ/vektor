package com.parsleyj.vektor.core.internal.domain

import com.parsleyj.vektor.core.DecodedImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.FlowCollector

/** What [loadImage] says of an image whose bytes, or whose bitmap, it did not get. */
private const val NOT_RESOLVED: String = "did not resolve"
private const val NOT_DECODED: String = "resolved but did not decode"

/**
 * Read [href] and decode the bytes. When either call returns `null` or
 * throws, call [warn] once with what went wrong and return `null`.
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
internal suspend inline fun loadImage(
    href: String,
    source: AssetSource,
    codec: ImageCodec,
    warn: (problem: String) -> Unit,
): DecodedImage? {
    var problem = NOT_RESOLVED
    val decoded =
        try {
            val bytes = readBytes(source, href)
            if (bytes == null) {
                null
            } else {
                problem = NOT_DECODED
                codec.decode(bytes)
            }
        } catch (error: Error) {
            throw error
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            warn("$problem (${describeOnOneLine(error)})")
            return null
        }
    currentCoroutineContext().ensureActive()
    if (decoded == null) {
        warn(problem)
    }
    return decoded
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
        .take(MAX_REASON_LENGTH)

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
        source.bytes(href).collect(sink)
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
