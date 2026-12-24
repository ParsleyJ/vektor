package com.parsleyj.vektor.compose.internal.inbound

import com.parsleyj.vektor.FontResolver
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.AssetResolver
import com.parsleyj.vektor.core.DecodedImage
import com.parsleyj.vektor.core.ImageDecoder
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.loadAssets
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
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
import com.parsleyj.vektor.core.projection.Container
import com.parsleyj.vektor.core.projection.ImageLike
import com.parsleyj.vektor.core.projection.PathLike
import com.parsleyj.vektor.core.projection.Renderable
import com.parsleyj.vektor.core.projection.SlotMarker
import com.parsleyj.vektor.core.projection.TextLike
import com.parsleyj.vektor.render.DefaultImageDecoder
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** Reference of the picture in [NESTED_SVG_FRAME]; only [PictureLoad.decodeSvg] resolves it. */
private const val NESTED_SVG_HREF: String = "vektor-compose:nested-svg"

/** A document of one image, whose preparation decodes a nested SVG picture. */
private const val NESTED_SVG_FRAME: String =
    """<svg xmlns="http://www.w3.org/2000/svg"><image href="$NESTED_SVG_HREF" width="1" height="1"/></svg>"""

/** What the resolver of [withPictures] answers for every reference: its decoder needs no bytes. */
private val NO_BYTES: ByteArray = ByteArray(0)

/**
 * The picture of a reference that is still loading. The renderer paints nothing for a key it does
 * not know, and a size of zero gives an image with `auto` dimensions no box, so it draws what an
 * unresolved reference draws, without the projection reporting a picture that is about to arrive.
 */
private object LoadingPictureKey : ImageRef.CustomKey

private val LOADING_PICTURE: DecodedImage = DecodedImage(width = 0, height = 0, key = LoadingPictureKey)

/**
 * The resolver and decoder of one [loadAssets] call. It decodes the pictures that
 * [VektorRasterizer.prepareSvg] decodes, nested SVG included, and keeps them in [byHref], so the
 * next document can show the ones it shares before its own load ends.
 *
 * **Gotcha:** [decode] pairs a picture with the last resolved reference, because [loadAssets]
 * decodes each payload before it reads the next.
 */
internal class PictureLoad(
    private val assetResolver: AssetResolver,
    private val fontResolver: FontResolver?,
) : AssetResolver,
    ImageDecoder {
    private val decoded: MutableMap<String, DecodedImage> = mutableMapOf()
    private var lastHref: String = ""

    /** The decoded pictures, by the reference they were loaded from. */
    internal val byHref: Map<String, DecodedImage>
        get() = decoded

    /** True once a nested SVG was rasterized: its text is drawn with the font resolver. */
    internal var dependsOnFontResolver: Boolean = false
        private set

    override suspend fun resolve(href: String): ByteArray? {
        lastHref = href
        return assetResolver.resolve(href)
    }

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        val picture = DefaultImageDecoder.decode(bytes) ?: decodeSvg(bytes) ?: return null
        decoded[lastHref] = picture
        return picture
    }

    private suspend fun decodeSvg(bytes: ByteArray): DecodedImage? {
        val resolver =
            AssetResolver { href ->
                if (href == NESTED_SVG_HREF) {
                    bytes
                } else {
                    assetResolver.resolve(href)
                }
            }
        val frame = VektorRasterizer.prepareSvg(VektorParser.parse(NESTED_SVG_FRAME).doc, resolver, fontResolver = fontResolver)
        dependsOnFontResolver = dependsOnFontResolver || frame.dependsOnFontResolver
        return firstPicture(frame.tree)
    }
}

/**
 * This document with a picture for every reference: the one in [byHref] or, while it is still
 * loading, a stand-in that paints nothing. Returned as it is when it has no references.
 */
internal fun SvgDocument.withPictures(byHref: Map<String, DecodedImage>): SvgDocument {
    val pictures = KnownPictures(byHref)
    var filled = this
    // Neither the resolver nor the decoder suspends, so the load ends inside startCoroutine.
    suspend { loadAssets(this, pictures, pictures) }
        .startCoroutine(Continuation(EmptyCoroutineContext) { result -> filled = result.getOrThrow() })
    return filled
}

/** Answers a [loadAssets] call from [byHref], pairing resolve and decode calls as [PictureLoad] does. */
private class KnownPictures(
    private val byHref: Map<String, DecodedImage>,
) : AssetResolver,
    ImageDecoder {
    private var last: DecodedImage = LOADING_PICTURE

    override suspend fun resolve(href: String): ByteArray {
        last = byHref[href] ?: LOADING_PICTURE
        return NO_BYTES
    }

    override suspend fun decode(bytes: ByteArray): DecodedImage = last
}

/** The reference of an `<image>`, null for any other [node]. */
internal fun pictureOf(node: SvgNode): ImageRef? =
    when (node) {
        is SvgImage -> {
            node.href
        }

        is SvgContainer,
        is SvgGradient,
        is SvgSolidColor,
        is SvgPattern,
        is SvgFilter,
        is SvgView,
        is SvgUse,
        is SvgCircle, is SvgRect, is SvgEllipse, is SvgLine, is SvgPolygon,
        is SvgPolyline, is SvgPath, is SvgText, is SvgTitle, is SvgDesc,
        is SvgMetadata,
        -> {
            null
        }
    }

private fun firstPicture(nodes: List<Renderable>): DecodedImage? =
    nodes.firstNotNullOfOrNull { node ->
        when (node) {
            is ImageLike -> {
                decodedImage(node.source)
            }

            is Container -> {
                firstPicture(node.children)
            }

            is PathLike,
            is TextLike,
            is SlotMarker,
            -> {
                null
            }
        }
    }

private fun decodedImage(source: ImageRef): DecodedImage? =
    when (source) {
        is ImageRef.Resolved -> DecodedImage(source.width, source.height, source.key, source.hasIntrinsicSize)
        is ImageRef.Unresolved -> null
    }
