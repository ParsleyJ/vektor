package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.domain.DATA_URI_SCHEME
import com.parsleyj.vektor.core.internal.domain.LoadAssets
import com.parsleyj.vektor.core.internal.outbound.DecoderImageCodec
import com.parsleyj.vektor.core.internal.outbound.ResolverAssetSource
import com.parsleyj.vektor.core.model.SvgDocument
import kotlin.io.encoding.Base64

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
    /**
     * Resolve [href] to encoded bytes, or `null` if this resolver doesn't
     * handle it (a [chain]ed resolver is then asked).
     *
     * Throwing means that the image could not be loaded: it stays
     * [ImageRef.Unresolved], one warning says why, and the load goes on
     * with the next image. That includes a timeout or a cancellation inside
     * the resolver; only cancelling the caller ends the load. An [Error]
     * passes through to the caller.
     */
    public suspend fun resolve(href: String): ByteArray?
}

/** First non-null resolution wins: `this`, then [other]. */
public fun AssetResolver.chain(other: AssetResolver): AssetResolver =
    AssetResolver { href ->
        this.resolve(href = href)
            ?: other.resolve(href = href)
    }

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
    val isBase64 = parts.drop(n = 1).any { it.trim().lowercase() == BASE64_TOKEN }
    return DataUriMeta(mediaType = mediaType, isBase64 = isBase64)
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
 * - Holds no state, so all instances are equal: what is cached for one of them
 *   is found with another.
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
        if (!href.startsWith(prefix = DATA_URI_SCHEME)) {
            return null
        }
        val comma = href.indexOf(char = ',')
        if (comma < 0) {
            return null
        }
        val parsed = parseMeta(meta = href.substring(startIndex = DATA_URI_SCHEME.length, endIndex = comma))
        val payload = href.substring(startIndex = comma + 1)
        return if (parsed.isBase64) {
            try {
                // MIME variant tolerates the line wraps data URIs in
                // the wild often carry.
                Base64.Mime.decode(source = payload)
            } catch (_: IllegalArgumentException) {
                null
            }
        } else {
            percentDecode(payload = payload)
        }
    }

    override fun equals(other: Any?): Boolean = other is DataUriAssetResolver

    override fun hashCode(): Int = DATA_URI_SCHEME.hashCode()

    /**
     * RFC 3986 percent-decoding. `+` stays literal (this is the URI
     * path component, not a form payload). Malformed escapes → null.
     */
    private fun percentDecode(payload: String): ByteArray? {
        val out = ArrayList<Byte>(payload.length)
        var i = 0
        while (i < payload.length) {
            if (payload[i] == '%') {
                if (payload.length - i < PERCENT_ESCAPE_LENGTH) {
                    return null
                }
                val high = payload[i + 1].digitToIntOrNull(radix = HEX_RADIX) ?: return null
                val low = payload[i + 2].digitToIntOrNull(radix = HEX_RADIX) ?: return null
                out.add((high * HEX_RADIX + low).toByte())
                i += PERCENT_ESCAPE_LENGTH
            } else {
                // Encode literal runs together so UTF-16 surrogate pairs stay intact.
                val start = i
                while (i < payload.length && payload[i] != '%') {
                    i++
                }
                for (b in payload.encodeToByteArray(startIndex = start, endIndex = i)) {
                    out.add(b)
                }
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
    /**
     * Decode encoded image [bytes] into a [DecodedImage], or `null` if undecodable.
     *
     * Throwing means that the image could not be loaded, on the same terms as
     * in [AssetResolver.resolve].
     */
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
 * - Each distinct unresolved href is passed to [resolver] once per call, across
 *   `<image>`, pattern tiles and `feImage`. Its bytes are decoded once and the
 *   resulting image or failure is shared by every reference.
 * - On any failure (resolver or decoder returns `null` or throws), the node stays
 *   [ImageRef.Unresolved] and a [Severity.Warning] [SvgIssue] is emitted
 *   via [onIssue]; after an exception it says why.
 * - The function never throws for asset-resolution problems. A cancelled
 *   caller ends cancelled, and an [Error] passes through.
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
 *   reference that could not be fully resolved and decoded.
 *
 * **Gotchas**
 * - The supplied decoder determines whether a nested SVG can be decoded.
 *   `DefaultImageDecoder` handles raster pictures only. It makes very large
 *   ones smaller without a warning here.
 */
public suspend fun loadAssets(
    doc: SvgDocument,
    resolver: AssetResolver,
    decoder: ImageDecoder,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument =
    LoadAssets()(
        doc = doc,
        source = ResolverAssetSource(resolver = resolver),
        codec = DecoderImageCodec(decoder = decoder),
        onIssue = onIssue,
    )
