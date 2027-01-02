package com.parsleyj.vektor.compose.internal.inbound

import com.parsleyj.vektor.raster.FontResolver
import com.parsleyj.vektor.raster.VektorRasterizer
import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.DecodedImage
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.shared.render.assembly.loadAssets
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.raster.imageDecoder
import com.parsleyj.vektor.infra.draw.assembly.warningImageDecoder
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine

/** What the resolver of [withPictures] answers for every reference: its decoder needs no bytes. */
private val NO_BYTES: ByteArray = ByteArray(size = 0)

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
 * next document can show the ones it shares before its own load ends. What nested SVG creates is
 * charged to [budget]. [onIssue] gets the errors of nested SVG, the
 * warnings for the images in it, and one for each picture that is too large.
 *
 * **Gotcha:** [decode] pairs a picture with the last resolved reference, because [loadAssets]
 * decodes each payload before it reads the next.
 */
internal class PictureLoad(
    private val assetResolver: AssetResolver,
    fontResolver: FontResolver?,
    budget: CreationBudget,
    onIssue: (SvgIssue) -> Unit,
    internal val imageDecoder: ImageDecoder?,
    rasterizer: VektorRasterizer = VektorRasterizer.Default,
) : AssetResolver,
    ImageDecoder {
    private val rasterIssues: MutableList<SvgIssue> = mutableListOf()
    private val builtIn: ImageDecoder? =
        warningImageDecoder(onIssue = { issue ->
            rasterIssues.add(element = issue)
            onIssue(issue)
        }, decoder = imageDecoder)
    private val rasterDecoder: ImageDecoder =
        builtIn ?: requireNotNull(value = imageDecoder) { "custom decoder is required" }
    private val svgDecoder: ImageDecoder =
        rasterizer.imageDecoder(resolver = assetResolver, budget = budget, onIssue = { issue ->
            if (!rasterIssues.remove(element = issue)) {
                onIssue(issue)
            }
        }, fontResolver = fontResolver, imageDecoder = imageDecoder)
    private val decoded: MutableMap<String, DecodedImage> = mutableMapOf()
    private var lastHref: String = ""

    /** The decoded pictures, by the reference they were loaded from. */
    internal val byHref: Map<String, DecodedImage>
        get() = decoded

    /** True once a nested SVG was rasterized, or failed to: its text is drawn with the font resolver. */
    internal var dependsOnFontResolver: Boolean = false
        private set

    override suspend fun resolve(href: String): ByteArray? {
        lastHref = href
        return assetResolver.resolve(href = href)
    }

    override suspend fun decode(bytes: ByteArray): DecodedImage? {
        rasterIssues.clear()
        val picture =
            rasterDecoder.decode(bytes = bytes) ?: if (builtIn != null) {
                decodeSvg(bytes = bytes)
            } else {
                null
            } ?: return null
        decoded[lastHref] = picture
        return picture
    }

    private suspend fun decodeSvg(bytes: ByteArray): DecodedImage? {
        val dependedBefore = dependsOnFontResolver
        // Set before the drawing, which a throwing font resolver can end.
        dependsOnFontResolver = true
        val picture = svgDecoder.decode(bytes = bytes)
        dependsOnFontResolver = dependedBefore || picture != null
        return picture
    }
}

/**
 * This document with a picture for every reference: the one in [byHref] or, while it is still
 * loading, a stand-in that paints nothing. Returned as it is when it has no references.
 */
internal fun SvgDocument.withPictures(byHref: Map<String, DecodedImage>): SvgDocument {
    val pictures = KnownPictures(byHref = byHref)
    var filled = this
    // Neither the resolver nor the decoder suspends, so the load ends inside startCoroutine.
    suspend { loadAssets(doc = this, resolver = pictures, decoder = pictures) }
        .startCoroutine(
            completion =
                Continuation(context = EmptyCoroutineContext) { result ->
                    filled =
                        result.getOrThrow()
                },
        )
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
