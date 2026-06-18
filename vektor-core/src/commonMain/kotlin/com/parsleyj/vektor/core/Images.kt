package com.parsleyj.vektor.core

import kotlin.io.encoding.Base64

/**
 * The `<image href="...">` reference, in one of its two lifecycle
 * states. The parser always produces [Unresolved]; the [loadAssets]
 * pass resolves bytes through an [AssetResolver] and decodes them via
 * an [ImageDecoder] into [Resolved]. Renderers draw [Resolved] images
 * and treat [Unresolved] as "reserve the bounds, paint nothing"
 * (lenient-runtime contract).
 */
sealed interface ImageRef {
    /**
     * An href string nothing has resolved yet.
     *
     * @property href the raw `href` attribute value as authored.
     */
    data class Unresolved(
        val href: String,
    ) : ImageRef

    /**
     * A decoded image of [width]×[height] pixels. [key] is an opaque
     * handle minted by the platform [ImageDecoder] (D18) — the
     * matching renderer knows how to get the bitmap back out of it.
     */
    data class Resolved(
        val key: Key,
        val width: Int,
        val height: Int,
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
    sealed interface Key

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
    interface CustomKey : Key
}

/**
 * Maps an `<image>` href to raw encoded bytes, or `null` when this
 * resolver does not handle the href (unknown scheme, missing file…).
 * Suspend so consumer implementations can do real IO. Compose with
 * [chain].
 */
fun interface AssetResolver {
    /** Resolve [href] to encoded bytes, or `null` if this resolver doesn't handle it. */
    suspend fun resolve(href: String): ByteArray?
}

/** First non-null resolution wins: `this`, then [other]. */
fun AssetResolver.chain(other: AssetResolver): AssetResolver = AssetResolver { href -> this.resolve(href) ?: other.resolve(href) }

/**
 * The built-in `data:` URI resolver (RFC 2397): handles
 * `data:<mediatype>;base64,<data>` and the percent-encoded plain
 * variant `data:<mediatype>,<data>`. Pure parsing, no platform IO —
 * lives in core and works on every target. Anything that is not a
 * well-formed `data:` URI resolves to `null`.
 */
class DataUriAssetResolver : AssetResolver {
    override suspend fun resolve(href: String): ByteArray? {
        if (!href.startsWith("data:")) return null
        val comma = href.indexOf(',')
        if (comma < 0) return null
        val meta = href.substring("data:".length, comma)
        val payload = href.substring(comma + 1)
        return if (meta.endsWith(";base64")) {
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
                if (i + 3 > payload.length) return null
                val hex = payload.substring(i + 1, i + 3)
                val value = hex.toIntOrNull(16) ?: return null
                out.add(value.toByte())
                i += 3
            } else {
                // Non-ASCII chars in a data URI body are author error;
                // encode them as UTF-8 leniently.
                for (b in c.toString().encodeToByteArray()) out.add(b)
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
interface ImageDecoder {
    /** Decode encoded image [bytes] into a [DecodedImage], or `null` if undecodable. */
    suspend fun decode(bytes: ByteArray): DecodedImage?
}

/**
 * One decoded image: intrinsic pixel size plus the opaque [key] the
 * decoding platform uses to hand the bitmap back to its renderer.
 *
 * @property width intrinsic width in pixels.
 * @property height intrinsic height in pixels.
 */
data class DecodedImage(
    val width: Int,
    val height: Int,
    val key: ImageRef.Key,
)

/**
 * Resolve every [ImageRef.Unresolved] `<image>` in [doc] through
 * [resolver] + [decoder], returning a document whose images carry
 * [ImageRef.Resolved] refs. Lenient: hrefs the resolver cannot supply
 * and payloads the decoder rejects stay [ImageRef.Unresolved] and
 * report a Warning through [onIssue] — the call never throws for
 * asset problems.
 *
 * Documents with nothing to resolve return reference-equal
 * (structural-sharing contract). Projection does NOT call this —
 * `rasterize(...)` and the `Vektor` composable wrap it; manual
 * pipeline users call it before `renderTree`.
 *
 * The walk handles only the [SvgImage] leaf; every other node is a
 * no-op. The [SvgContainer] / [SvgGradient] markers absorb their
 * families, but the remaining graphic leaves stay enumerated (not
 * `is SvgGraphic`, which also covers the already-handled [SvgImage]) so
 * a new graphic leaf breaks the `when` at compile time rather than being
 * silently skipped.
 */
suspend fun loadAssets(
    doc: SvgDocument,
    resolver: AssetResolver,
    decoder: ImageDecoder,
    onIssue: (SvgIssue) -> Unit = {},
): SvgDocument {
    val pending = mutableListOf<Pair<NodeId, String>>()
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

            is SvgFilter,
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
    for ((nodeId, href) in pending) {
        val bytes = resolver.resolve(href)
        if (bytes == null) {
            onIssue(SvgIssue(Severity.Warning, "image href '$href' did not resolve; leaving unresolved", null))
            continue
        }
        val decoded = decoder.decode(bytes)
        if (decoded == null) {
            onIssue(SvgIssue(Severity.Warning, "image href '$href' resolved but did not decode; leaving unresolved", null))
            continue
        }
        out = out.set(nodeId, SvgImage.Href, ImageRef.Resolved(decoded.key, decoded.width, decoded.height))
    }
    return out
}
