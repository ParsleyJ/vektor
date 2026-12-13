package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.internal.domain.AssetRead
import com.parsleyj.vektor.core.internal.domain.AssetSource
import com.parsleyj.vektor.core.internal.domain.ImageCodec
import com.parsleyj.vektor.core.internal.outbound.DecoderImageCodec
import com.parsleyj.vektor.core.internal.outbound.ResolverAssetSource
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
import kotlinx.coroutines.flow.first
import kotlin.io.encoding.Base64

private const val DATA_URI_SCHEME: String = "data:"
private const val BASE64_TOKEN: String = "base64"
private const val PERCENT_ESCAPE_LENGTH: Int = 3
private const val HEX_RADIX: Int = 16

/**
 * The `<image href="...">` reference, in one of its two lifecycle
 * states. The parser always produces [Unresolved]; the [loadAssets]
 * pass resolves bytes through an [AssetResolver] and decodes them via
 * an [ImageDecoder] into [Resolved]. Renderers draw [Resolved] images
 * and treat [Unresolved] as "reserve the bounds, paint nothing"
 * (lenient-runtime contract).
 */
public sealed interface ImageRef {
    /**
     * An href string nothing has resolved yet.
     *
     * @property href the raw `href` attribute value as authored.
     */
    public data class Unresolved(
        val href: String,
    ) : ImageRef

    /**
     * A decoded image of [width]×[height] pixels. [key] is an opaque
     * handle minted by the platform [ImageDecoder] (D18) — the
     * matching renderer knows how to get the bitmap back out of it.
     */
    public data class Resolved(
        val key: Key,
        val width: Int,
        val height: Int,
        /**
         * `false` for decoded content WITHOUT a true intrinsic size — an
         * SVG payload whose root has no absolute `width`/`height`.
         * [width]/[height] then only describe the backing
         * raster; `<image>` auto-sizing must NOT derive from them
         * (resvg renders nothing for that combination).
         */
        val hasIntrinsicSize: Boolean = true,
    ) : ImageRef

    /**
     * Opaque decoded-image handle, and a closed sum. Implementations live
     * next to the [ImageDecoder] that minted them; core never looks inside.
     * Its sole permitted direct member is [CustomKey] — every concrete key
     * (the built-in renderer's own and every foreign decoder's) is a
     * [CustomKey]. Sealing lets renderers branch on a `Key` with an
     * exhaustive `when` (no `else`): a handle the renderer recognises draws,
     * a [CustomKey] it does not is skipped, and nothing else can exist.
     */
    public sealed interface Key

    /**
     * The open escape hatch for foreign decoders, and [Key]'s sole
     * permitted direct member. [Key] is sealed so renderers can branch
     * exhaustively, but `CustomKey` is deliberately NOT sealed: any
     * [ImageDecoder] outside this module mints its own `CustomKey`
     * subtype, and the built-in renderer treats one it does not recognise
     * as "reserve the bounds, paint nothing" (the same lenient contract it
     * applies to [Unresolved]). A renderer that DOES understand a given
     * `CustomKey` narrows to it inside its own `is CustomKey ->` handling.
     */
    public interface CustomKey : Key
}

/**
 * Maps an `<image>` href to raw encoded bytes, or `null` when this
 * resolver does not handle the href (unknown scheme, missing file…).
 * Suspend so consumer implementations can do real IO. Compose with
 * [chain].
 */
public fun interface AssetResolver {
    /** Resolve [href] to encoded bytes, or `null` if this resolver doesn't handle it. */
    public suspend fun resolve(href: String): ByteArray?
}

/** First non-null resolution wins: `this`, then [other]. */
public fun AssetResolver.chain(other: AssetResolver): AssetResolver = AssetResolver { href -> this.resolve(href) ?: other.resolve(href) }

/** Parsed `data:` metadata: the mediatype and whether `;base64` was present. */
private data class DataUriMeta(
    val mediaType: String,
    val isBase64: Boolean,
)

/**
 * Splits [meta] (the substring between `data:` and `,`) on `;`. The
 * first segment is the mediatype (trimmed, lowercased); the rest are
 * parameter tokens. Base64 is flagged when any parameter token equals
 * `"base64"` (trimmed, lowercased) — so `;charset=utf-8;base64` and
 * `;base64;charset=utf-8` are both correctly detected, and a bare
 * charset token never defeats base64 detection.
 */
private fun parseMeta(meta: String): DataUriMeta {
    val parts = meta.split(';')
    val mediaType =
        parts
            .firstOrNull()
            ?.trim()
            ?.lowercase()
            .orEmpty()
    val isBase64 = parts.drop(1).any { it.trim().lowercase() == BASE64_TOKEN }
    return DataUriMeta(mediaType, isBase64)
}

/**
 * Resolves `data:` URIs (RFC 2397) to their raw bytes. Pure parsing,
 * no platform IO — works on every KMP target.
 *
 * **Behaviour**
 * - Accepts both the base64 variant (`data:<type>;base64,<data>`) and
 *   the percent-encoded plain-text variant (`data:<type>,<data>`).
 * - Returns `null` for any href that is not a well-formed `data:` URI
 *   (wrong scheme, missing `,`, invalid base64 payload).
 * - Does not throw for malformed input.
 *
 * **Gotchas**
 * - RFC 2397 parameters such as `charset=utf-8` or bare tokens like
 *   `utf8` are tolerated but have no effect on the returned bytes.
 * - `;base64` is recognised as a token *anywhere* in the parameter
 *   list, not only as the final segment, so
 *   `data:image/png;charset=utf-8;base64,...` and
 *   `data:image/png;base64;charset=utf-8,...` both decode correctly.
 */
public class DataUriAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith(DATA_URI_SCHEME)) {
            return null
        }
        val comma = href.indexOf(',')
        if (comma < 0) {
            return null
        }
        val parsed = parseMeta(href.substring(DATA_URI_SCHEME.length, comma))
        val payload = href.substring(comma + 1)
        return if (parsed.isBase64) {
            try {
                // MIME variant tolerates the line wraps data URIs in
                // the wild often carry.
                Base64.Mime.decode(payload)
            } catch (_: IllegalArgumentException) {
                null
            }
        } else {
            percentDecode(payload)
        }
    }

    /**
     * RFC 3986 percent-decoding. `+` stays literal (this is the URI
     * path component, not a form payload). Malformed escapes → null.
     */
    private fun percentDecode(payload: String): ByteArray? {
        val out = ArrayList<Byte>(payload.length)
        var i = 0
        while (i < payload.length) {
            val c = payload[i]
            if (c == '%') {
                if (i + PERCENT_ESCAPE_LENGTH > payload.length) {
                    return null
                }
                val hex = payload.substring(i + 1, i + PERCENT_ESCAPE_LENGTH)
                val value = hex.toIntOrNull(HEX_RADIX) ?: return null
                out.add(value.toByte())
                i += PERCENT_ESCAPE_LENGTH
            } else {
                // Non-ASCII chars in a data URI body are author error;
                // encode them as UTF-8 leniently.
                for (b in c.toString().encodeToByteArray()) {
                    out.add(b)
                }
                i++
            }
        }
        return out.toByteArray()
    }
}

/**
 * Decodes encoded image bytes (PNG, JPEG, …) into a [DecodedImage],
 * or `null` when the payload is not a decodable image. Platform
 * implementations live in `:vektor-render` (`DefaultImageDecoder`).
 */
public interface ImageDecoder {
    /** Decode encoded image [bytes] into a [DecodedImage], or `null` if undecodable. */
    public suspend fun decode(bytes: ByteArray): DecodedImage?
}

/**
 * One decoded image: intrinsic pixel size plus the opaque [key] the
 * decoding platform uses to hand the bitmap back to its renderer.
 *
 * @property width intrinsic width in pixels.
 * @property height intrinsic height in pixels.
 */
public data class DecodedImage(
    val width: Int,
    val height: Int,
    val key: ImageRef.Key,
    /** See [ImageRef.Resolved.hasIntrinsicSize]; raster codecs always `true`. */
    val hasIntrinsicSize: Boolean = true,
)

/**
 * Resolves every [ImageRef.Unresolved] `<image>` in [doc] through
 * [resolver] and [decoder], returning a document in which successfully
 * decoded images carry [ImageRef.Resolved] refs.
 *
 * **Behaviour**
 * - Each unresolved href is passed to [resolver]; the resulting bytes
 *   are passed to [decoder].
 * - On any failure (resolver returns `null`, decoder returns `null`, or
 *   the href is a nested-SVG data URI — see Gotchas), the node stays
 *   [ImageRef.Unresolved] and a [Severity.Warning] [SvgIssue] is
 *   emitted via [onIssue].
 * - The function never throws for asset-resolution problems.
 * - A document with nothing to resolve is returned reference-equal
 *   (structural-sharing contract).
 *
 * **Usage**
 * Projection does not call this. `VektorRasterizer.rasterize(...)` and the `Vektor`
 * composable wrap it automatically; call it explicitly only when
 * driving the pipeline manually (before `renderTree`).
 *
 * @param doc the document to process.
 * @param resolver supplies encoded bytes for an href, or `null` when
 *   the href is not handled by this resolver.
 * @param decoder decodes encoded bytes into a [DecodedImage], or `null`
 *   when the payload is not a supported image format.
 * @param onIssue receives a [Severity.Warning] [SvgIssue] for every
 *   href that could not be fully resolved and decoded.
 *
 * **Gotchas**
 * - `data:image/svg+xml,...` hrefs are intentionally **not** resolved.
 *   Nested SVG-in-`<image>` is unsupported; the node is left
 *   [ImageRef.Unresolved] and a Warning [SvgIssue] is emitted. Use
 *   `<use>` or inline the SVG markup instead.
 */
public suspend fun loadAssets(
    doc: SvgDocument,
    resolver: AssetResolver,
    decoder: ImageDecoder,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument = loadAssetsThrough(doc, ResolverAssetSource(resolver), DecoderImageCodec(decoder), onIssue)

/**
 * The [loadAssets] pass over the outbound contracts: bytes come from
 * [source], decoding goes through [codec]. A failed read rethrows the
 * resolver's exception, as calling the resolver directly would.
 */
private suspend fun loadAssetsThrough(
    doc: SvgDocument,
    source: AssetSource,
    codec: ImageCodec,
    onIssue: (SvgIssue) -> Unit,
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

/**
 * Read the bytes behind [href] with one collection of [source]: the found
 * bytes, `null` when the source does not handle [href], or the source's
 * failure rethrown unchanged.
 *
 * **Gotcha:** a read that ends after the load was cancelled surfaces as a
 * [kotlinx.coroutines.CancellationException], never as bytes or a failure.
 */
private suspend fun readBytes(
    source: AssetSource,
    href: String,
): ByteArray? =
    when (val read = source.bytes(href).first()) {
        is AssetRead.Found -> read.bytes
        AssetRead.Missing -> null
        is AssetRead.Failed -> throw read.reason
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
 * Mirrors the per-node resolution logic of the main `loadAssets` pass:
 * nested-SVG data URIs and resolution/decode failures emit a
 * [Severity.Warning] via [onIssue] and return the original (unresolved)
 * node. Returns the same instance when already [ImageRef.Resolved].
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
