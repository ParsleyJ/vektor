package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.shared.render.domain.AssetRead
import com.parsleyj.vektor.shared.render.domain.AssetSource
import com.parsleyj.vektor.shared.render.domain.ImageCodec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlin.coroutines.cancellation.CancellationException

/**
 * [AssetSource] over the public [AssetResolver]: every collection calls
 * [AssetResolver.resolve] once and emits its result.
 *
 * **Gotcha:** the emission checks for cancellation, so a resolver that
 * returns or throws after its caller was cancelled ends the collection with
 * a [CancellationException] instead of a read.
 */
internal class ResolverAssetSource(
    private val resolver: AssetResolver,
) : AssetSource {
    override fun bytes(href: String): Flow<AssetRead> = Read(source = this, href = href)

    private suspend inline fun readOnce(href: String): AssetRead =
        try {
            resolver.resolve(href = href)?.let(block = AssetRead::Found) ?: AssetRead.Missing
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            AssetRead.Failed(reason = failure)
        }

    /**
     * One cold read of [href] through [source]. A plain [Flow] instead of the
     * `flow {}` builder: one emission needs none of the builder's
     * per-collection collector and context bookkeeping, which the image path
     * would pay on every reference.
     */
    private class Read(
        private val source: ResolverAssetSource,
        private val href: String,
    ) : Flow<AssetRead> {
        override suspend fun collect(collector: FlowCollector<AssetRead>) {
            val read = source.readOnce(href = href)
            currentCoroutineContext().ensureActive()
            collector.emit(value = read)
        }
    }
}

/** [ImageCodec] over the public [ImageDecoder]. */
internal class DecoderImageCodec(
    private val decoder: ImageDecoder,
) : ImageCodec {
    override suspend fun decode(bytes: ByteArray): DecodedImage? = decoder.decode(bytes = bytes)
}
