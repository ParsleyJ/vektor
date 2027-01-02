package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.document.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.scene.projection.Renderable

/**
 * Memoizes the viewBox-space projection of a whole [SvgDocument]: the
 * `List<Renderable>` produced by asset loading and style/geometry cascade,
 * so repeated rasterizations of the same document skip that pipeline and
 * go straight to the per-call fit and draw.
 *
 * Entries are keyed on [DocProjectionKey]. One entry serves every output
 * density and size, because the stored tree is in viewBox user-space.
 * Implementations are safe to call concurrently.
 *
 * An entry also holds the issues that loading and projecting reported, so that
 * a call that takes the tree from here can report them again.
 */
internal interface DocumentProjectionCache {
    /**
     * Return what is cached for [key], or `null` on a miss. A projection that
     * depends on fonts hits only when [fontResolver] `equals` the
     * resolver it was made with; the others ignore [fontResolver].
     */
    public fun get(
        key: DocProjectionKey,
        fontResolver: Any? = null,
    ): KeptProjection?

    /**
     * Store [projection] under [key]. [drawn] is
     * the document with its pictures loaded: the size of the drawing depends
     * on it. A drawing too large for the cache is not stored.
     */
    public fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument = key.document,
    )
}

/**
 * One projection in a [DocumentProjectionCache].
 *
 * @property tree the drawing in viewBox user-space.
 * @property issues what loading and projecting reported, in that order. The issues
 *   that each call finds for itself (dropped effects, fonts, padding) are not among them.
 * @property dependsOnFonts whether [tree] holds nested-SVG bitmaps drawn with [fontResolver].
 */
internal class KeptProjection(
    internal val tree: List<Renderable>,
    internal val issues: List<SvgIssue> = emptyList(),
    internal val dependsOnFonts: Boolean = false,
    internal val fontResolver: Any? = null,
)

/**
 * Keeps nothing, for the SVG pictures inside a document: each is drawn once
 * and its document is new each time, so keeping its tree would never help, and
 * 64 trees do not fit into the memory of an app.
 */
internal object NoProjectionCache : DocumentProjectionCache {
    override fun get(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): KeptProjection? = null

    override fun put(
        key: DocProjectionKey,
        projection: KeptProjection,
        drawn: SvgDocument,
    ) {
        // the next call projects again
    }
}

/**
 * Composite key identifying one whole-document projection in a
 * [DocumentProjectionCache]. Two keys are equal if and only if all four
 * axes match.
 *
 * @property document the [SvgDocument] being projected. Compared by
 *   REFERENCE identity — a structurally-identical but distinct instance is
 *   a different key. Pass the same instance across calls to get a hit;
 *   any mutation that produces a new instance produces a miss.
 * @property resolverToken the asset-resolver identity. Compared with
 *   `equals`, so by reference unless the resolver overrides it; a resolver
 *   that overrides `equals` must compare unequal to any resolver that can
 *   load different `<image>` bytes. Pass the same stable instance (e.g. a
 *   singleton or hoisted `val`) across calls to share cache entries.
 * @property viewport the viewport passed to the projection, or `null` for
 *   the no-culling path. Compared by VALUE — two equal [Rect] instances
 *   share one cache entry.
 * @property decoderToken the caller's image decoder, or `null` for the default
 *   one. Compared like [resolverToken].
 * @property maxCreatedElements the limit the projection ran with: a higher one
 *   can give a larger tree.
 *
 * The `FontResolver` is deliberately NOT a key axis: only trees whose load
 * rasterized a nested SVG depend on it, which is known after loading, so
 * [DocumentProjectionCache.get] checks it per entry instead.
 */
internal data class DocProjectionKey(
    val document: SvgDocument,
    val resolverToken: Any,
    val viewport: Rect?,
    val decoderToken: Any? = null,
    val maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
)
