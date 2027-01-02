package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.AssetResolver
import com.parsleyj.vektor.document.CreationBudget
import com.parsleyj.vektor.document.ImageDecoder
import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.ProjectionCache
import com.parsleyj.vektor.scene.TextMeasureCache

private const val DEFAULT_CACHE_BYTES: Long = 128L * 1024L * 1024L
private const val DEFAULT_MAX_DOCUMENTS: Int = 6
private const val DEFAULT_MAX_SUBTREES: Int = 16_384

/**
 * The result of parsing SVG markup for display.
 *
 * @property doc the parsed document.
 * @property issues every issue raised during parsing.
 */
@InternalVektorApi
public class ParsedSvg(
    public val doc: SvgDocument,
    public val issues: List<SvgIssue>,
)

/**
 * The wiring a [Vektor] and [rememberSvgPainter] need from the feature assembly: cache factories
 * and the per-cache session that prepares documents for drawing.
 */
@InternalVektorApi
public interface DisplayRuntime {
    /** Creates consumer-owned projection storage with a shared byte budget. */
    public fun projectionCache(
        maxBytes: Long = DEFAULT_CACHE_BYTES,
        maxDocuments: Int = DEFAULT_MAX_DOCUMENTS,
        maxSubtrees: Int = DEFAULT_MAX_SUBTREES,
    ): ProjectionCache

    /** Creates consumer-owned text measurement storage. */
    public fun textMeasureCache(): TextMeasureCache

    /** One session for a pair of caller-owned cache holders. */
    public fun createSession(
        projectionCache: ProjectionCache,
        textMeasureCache: TextMeasureCache,
    ): DisplaySession
}

/** The document preparation entry points of a display session. */
@InternalVektorApi
public interface DisplaySession {
    /** Prepare [document] for drawing: load its pictures and project it. */
    public suspend fun prepareSvg(
        document: SvgDocument,
        resolver: AssetResolver,
        onIssue: (SvgIssue) -> Unit = {},
        fontResolver: FontResolver? = null,
        maxCreatedElements: Int,
        imageDecoder: ImageDecoder? = null,
    ): PreparedSvg

    /** Project [document] without loading its pictures. */
    public fun prepareSvgUnloaded(
        document: SvgDocument,
        maxCreatedElements: Int,
        onIssue: (SvgIssue) -> Unit = {},
    ): PreparedSvg

    /** Project [document] without loading its pictures, taking what the pictures leave of [budget]. */
    public fun prepareSvgUnloaded(
        document: SvgDocument,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit = {},
    ): PreparedSvg

    /** The decoder for pictures inside a display document. */
    public fun imageDecoder(
        resolver: AssetResolver,
        budget: CreationBudget,
        onIssue: (SvgIssue) -> Unit,
        fontResolver: FontResolver?,
        imageDecoder: ImageDecoder?,
    ): ImageDecoder

    /** Resolve every unresolved `<image>` reference in [doc]. */
    public suspend fun loadAssets(
        doc: SvgDocument,
        resolver: AssetResolver,
        decoder: ImageDecoder,
        onIssue: (SvgIssue) -> Unit,
    ): SvgDocument

    /** Parse SVG markup with the display defaults. */
    public suspend fun parseSvg(
        xml: String,
        strict: Boolean,
        unknown: UnknownPolicy,
    ): ParsedSvg
}
