package com.parsleyj.vektor.render.internal.domain

import com.parsleyj.vektor.core.DEFAULT_MAX_CREATED_ELEMENTS
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.projection.Renderable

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
 * On a hit, any [com.parsleyj.vektor.core.SvgIssue]s the first projection
 * emitted are NOT re-emitted; callers that need per-call issue reporting
 * must disable the cache or use a fresh document instance.
 */
internal interface DocumentProjectionCache {
    /**
     * Return the cached tree for [key], or `null` on a miss. An entry stored
     * with `dependsOnFonts = true` hits only when [fontResolver] `equals` the
     * resolver it was stored with; other entries ignore [fontResolver].
     */
    public fun get(
        key: DocProjectionKey,
        fontResolver: Any? = null,
    ): List<Renderable>?

    /**
     * Store [tree] under [key]. [dependsOnFonts] marks a tree holding
     * nested-SVG bitmaps drawn with [fontResolver] (see [get]). [drawn] is
     * the document with its pictures loaded: the size of the drawing depends
     * on it. A drawing too large for the cache is not stored.
     */
    public fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean = false,
        fontResolver: Any? = null,
        drawn: SvgDocument = key.document,
    )
}

/**
 * Keeps nothing, for the SVG pictures inside a document: each is drawn once
 * and its document is new each time, so keeping its tree would never help, and
 * 64 trees do not fit into the memory of an app.
 */
internal object NoProjectionCache : DocumentProjectionCache {
    override fun get(
        key: DocProjectionKey,
        fontResolver: Any?,
    ): List<Renderable>? = null

    override fun put(
        key: DocProjectionKey,
        tree: List<Renderable>,
        dependsOnFonts: Boolean,
        fontResolver: Any?,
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
 * @property maxCreatedElements the limit the projection ran with: a higher one
 *   can give a larger tree.
 * @property decoderToken the caller's image decoder, or `null` for the default
 *   one. Compared like [resolverToken].
 *
 * The `FontResolver` is deliberately NOT a key axis: only trees whose load
 * rasterized a nested SVG depend on it, which is known after loading, so
 * [DocumentProjectionCache.get] checks it per entry instead.
 */
internal data class DocProjectionKey(
    val document: SvgDocument,
    val resolverToken: Any,
    val viewport: Rect?,
    val maxCreatedElements: Int = DEFAULT_MAX_CREATED_ELEMENTS,
    val decoderToken: Any? = null,
)
