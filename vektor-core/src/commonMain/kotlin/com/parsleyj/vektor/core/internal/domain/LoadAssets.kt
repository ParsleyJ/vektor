package com.parsleyj.vektor.core.internal.domain

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.internal.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.FilterPrimitive
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
import com.parsleyj.vektor.core.model.setAttrInternal
import com.parsleyj.vektor.core.model.withChildren
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.FlowCollector

/**
 * Resolves every [ImageRef.Unresolved] image reference in a document: bytes
 * come from the call's [AssetSource], decoding goes through its [ImageCodec].
 *
 * Stateless: the ports arrive as arguments of [invoke], so one instance
 * serves every caller.
 *
 * **Behaviour**
 * - Reads `<image>` hrefs in document order, then `<image>` nodes inside
 *   pattern tiles, then raster `feImage` primitives, one read per unresolved
 *   reference, repeated hrefs included.
 * - A missing read or an undecodable payload leaves the reference
 *   unresolved and reports a [Severity.Warning] [SvgIssue].
 * - A failed read rethrows the source's exception unchanged.
 * - A document with nothing to resolve is returned reference-equal.
 */
internal class LoadAssets {
    /**
     * Resolve the image references in [doc], reading bytes from [source],
     * decoding them through [codec] and reporting failures to [onIssue].
     */
    public suspend inline operator fun invoke(
        doc: SvgDocument,
        source: AssetSource,
        codec: ImageCodec,
        noinline onIssue: (SvgIssue) -> Unit,
    ): SvgDocument {
        val pending = mutableListOf<Pair<NodeId, String>>()
        val pendingPatterns = mutableListOf<SvgPattern>()
        val pendingFilters = mutableListOf<SvgFilter>()
        doc.walk { node ->
            when (node) {
                is SvgImage -> {
                    when (val ref = node.href) {
                        is ImageRef.Unresolved -> pending += node.nodeId to ref.href
                        is ImageRef.Resolved -> Unit
                    }
                }

                is SvgContainer -> {
                    Unit
                }

                is SvgGradient -> {
                    Unit
                }

                // Collect patterns for tile-image resolution pass below.
                is SvgPattern -> {
                    pendingPatterns += node
                }

                // Collect filters with raster feImage primitives;
                // fragment (#id) hrefs resolve at projection, not here.
                is SvgFilter -> {
                    if (node.primitives.any {
                            it is FilterPrimitive.Image && it.image is ImageRef.Unresolved && it.href.isNotEmpty() &&
                                !it.href.startsWith(FRAGMENT_PREFIX)
                        }
                    ) {
                        pendingFilters += node
                    }
                }

                is SvgSolidColor,
                is SvgView,
                is SvgUse,
                is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine, is SvgPolygon,
                is SvgPolyline, is SvgPath, is SvgText, is SvgTitle, is SvgDesc,
                is SvgMetadata,
                -> {
                    Unit
                }
            }
        }
        var out = doc
        for (entry in pending) {
            val nodeId = entry.first
            val href = entry.second
            val bytes = readBytes(source, href)
            if (bytes == null) {
                onIssue(SvgIssue(Severity.Warning, "image href '$href' did not resolve; leaving unresolved", null))
                continue
            }
            val decoded = codec.decode(bytes)
            if (decoded == null) {
                onIssue(SvgIssue(Severity.Warning, "image href '$href' resolved but did not decode; leaving unresolved", null))
                continue
            }
            out =
                out.setAttrInternal(
                    nodeId,
                    SvgImage.Href,
                    ImageRef.Resolved(decoded.key, decoded.width, decoded.height, decoded.hasIntrinsicSize),
                )
        }
        // Resolve <image> nodes inside pattern tiles.
        // Tile nodes live outside the document container-tree (SvgPattern.tile,
        // not a container's children), so doc.walk above never visits them and
        // setAttrInternal/findById cannot reach them by NodeId.  Instead, the
        // resolved tile list is written back via the PATTERN's own (indexed)
        // nodeId using the SvgPattern.Tile lens — the only path that can mutate
        // tile content through the normal document rewrite API.
        for (pattern in pendingPatterns) {
            val resolvedTile = resolveTileImages(pattern.tile, source, codec, onIssue)
            if (resolvedTile !== pattern.tile) {
                out = out.setAttrInternal(pattern.nodeId, SvgPattern.Tile, resolvedTile)
            }
        }
        // Resolve raster feImage primitives. Primitives are typed
        // values inside SvgFilter (not container children), so the resolved list
        // is written back whole via the SvgFilter.Primitives lens — the same
        // pattern as pattern tiles above.
        for (filter in pendingFilters) {
            val resolved = resolveFeImagePrimitives(filter.primitives, source, codec, onIssue)
            if (resolved !== filter.primitives) {
                out = out.setAttrInternal(filter.nodeId, SvgFilter.Primitives, resolved)
            }
        }
        return out
    }
}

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

/**
 * Resolve every raster (non-`#fragment`) [FilterPrimitive.Image] in
 * [primitives] through [source]/[codec]. Failures warn
 * via [onIssue] and leave the primitive [ImageRef.Unresolved] (the
 * projection disables it). Returns the input list reference-equal when
 * nothing resolved.
 */
private suspend fun resolveFeImagePrimitives(
    primitives: ImmutableList<FilterPrimitive>,
    source: AssetSource,
    codec: ImageCodec,
    onIssue: (SvgIssue) -> Unit,
): ImmutableList<FilterPrimitive> {
    var changed = false
    val out =
        primitives.map { primitive ->
            if (primitive !is FilterPrimitive.Image ||
                primitive.image !is ImageRef.Unresolved ||
                primitive.href.isEmpty() ||
                primitive.href.startsWith(FRAGMENT_PREFIX)
            ) {
                return@map primitive
            }
            val href = primitive.href
            val bytes = readBytes(source, href)
            if (bytes == null) {
                onIssue(SvgIssue(Severity.Warning, "feImage href '$href' did not resolve; primitive disabled", null))
                return@map primitive
            }
            val decoded = codec.decode(bytes)
            if (decoded == null) {
                onIssue(SvgIssue(Severity.Warning, "feImage href '$href' resolved but did not decode; primitive disabled", null))
                return@map primitive
            }
            changed = true
            primitive.copy(image = ImageRef.Resolved(decoded.key, decoded.width, decoded.height))
        }
    return if (changed) {
        out.toPersistentList()
    } else {
        primitives
    }
}

/**
 * Recursively resolve [ImageRef.Unresolved] `<image>` nodes within a
 * pattern tile child list.
 *
 * Descends into tile containers (`<g>`, `<svg>`); all other node kinds
 * pass through unchanged. Returns the same list reference when no node
 * changed (structural-sharing contract).
 *
 * **Gotcha:** tile nodes are NOT in the document container-tree index,
 * so `doc.walk` and `setAttrInternal`/`findById` cannot reach them.
 * This helper walks the tile list directly; the caller writes the
 * result back via `setAttrInternal` on the PATTERN's own (indexed) id
 * using [SvgPattern.Tile].
 */
private suspend fun resolveTileImages(
    nodes: ImmutableList<SvgNode>,
    source: AssetSource,
    codec: ImageCodec,
    onIssue: (SvgIssue) -> Unit,
): ImmutableList<SvgNode> {
    var changed = false
    val result =
        nodes.map { node ->
            val resolved = resolveTileNode(node, source, codec, onIssue)
            if (resolved !== node) {
                changed = true
            }
            resolved
        }
    return if (changed) {
        result.toPersistentList()
    } else {
        nodes
    }
}

/**
 * Dispatch resolution for a single tile node.
 *
 * [SvgImage] nodes are forwarded to [resolveTileImage]; containers are
 * recursed into via [resolveTileImages]; everything else is returned
 * unchanged.
 *
 * **Gotcha:** [SvgImage] is checked before [SvgGraphic] in the `when`
 * because `SvgImage` satisfies both; the image arm must fire first or
 * the image would pass through as an opaque graphic leaf.
 */
private suspend fun resolveTileNode(
    node: SvgNode,
    source: AssetSource,
    codec: ImageCodec,
    onIssue: (SvgIssue) -> Unit,
): SvgNode =
    when (node) {
        is SvgImage -> {
            resolveTileImage(node, source, codec, onIssue)
        }

        is SvgContainer -> {
            val resolvedChildren = resolveTileImages(node.children, source, codec, onIssue)
            if (resolvedChildren !== node.children) {
                node.withChildren(resolvedChildren)
            } else {
                node
            }
        }

        is SvgGraphic,
        is SvgGradient,
        is SvgPattern,
        is SvgFilter,
        is SvgSolidColor,
        is SvgView,
        is SvgUse,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> {
            node
        }
    }

/**
 * Resolve and decode one [SvgImage] tile node.
 *
 * Mirrors the per-node resolution logic of the main pass: resolution and
 * decode failures emit a [Severity.Warning] via [onIssue] and return the
 * original (unresolved) node. Returns the same instance when already
 * [ImageRef.Resolved].
 */
private suspend fun resolveTileImage(
    node: SvgImage,
    source: AssetSource,
    codec: ImageCodec,
    onIssue: (SvgIssue) -> Unit,
): SvgImage {
    val href =
        when (val ref = node.href) {
            is ImageRef.Resolved -> return node
            is ImageRef.Unresolved -> ref.href
        }
    val bytes = readBytes(source, href)
    if (bytes == null) {
        onIssue(SvgIssue(Severity.Warning, "image href '$href' did not resolve; leaving unresolved", null))
        return node
    }
    val decoded = codec.decode(bytes)
    if (decoded == null) {
        onIssue(SvgIssue(Severity.Warning, "image href '$href' resolved but did not decode; leaving unresolved", null))
        return node
    }
    return node.copy(href = ImageRef.Resolved(decoded.key, decoded.width, decoded.height, decoded.hasIntrinsicSize))
}
