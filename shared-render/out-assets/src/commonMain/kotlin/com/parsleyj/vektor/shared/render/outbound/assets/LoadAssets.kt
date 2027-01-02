package com.parsleyj.vektor.shared.render.outbound.assets

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.FilterPrimitive
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgGraphic
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView
import com.parsleyj.vektor.document.model.internal.domain.setAttrInternal
import com.parsleyj.vektor.document.model.internal.domain.withChildren
import com.parsleyj.vektor.document.model.internal.domain.withHref
import com.parsleyj.vektor.shared.render.domain.AssetLoader
import com.parsleyj.vektor.shared.render.domain.AssetSource
import com.parsleyj.vektor.shared.render.domain.ImageCodec
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toPersistentList

/**
 * Resolves every [ImageRef.Unresolved] image reference in a document: bytes
 * come from the call's [AssetSource], decoding goes through its [ImageCodec].
 *
 * Stateless: the ports arrive as arguments of [invoke], so one instance
 * serves every caller.
 *
 * **Behaviour**
 * - Reads `<image>` hrefs in document order, then `<image>` nodes inside
 *   pattern tiles, then raster `feImage` primitives. Equal hrefs share a
 *   read and decode result for this call.
 * - A missing read or an undecodable payload leaves the reference
 *   unresolved and reports a [Severity.Warning] [SvgIssue]. So does an
 *   exception of the source or the codec; the warning then says why.
 * - A cancelled caller ends cancelled, and an [Error] passes through.
 * - A document with nothing to resolve is returned reference-equal.
 */
public class LoadAssets : AssetLoader {
    /**
     * Resolve the image references in [doc], reading bytes from [source],
     * decoding them through [codec] and reporting failures to [onIssue].
     */
    public override suspend fun load(
        doc: SvgDocument,
        source: AssetSource,
        codec: ImageCodec,
        onIssue: (SvgIssue) -> Unit,
    ): SvgDocument {
        val images = mutableListOf<PendingImage>()
        val patterns = mutableListOf<SvgPattern>()
        val filters = mutableListOf<SvgFilter>()
        doc.walk { node -> collectAssetNode(node = node, images = images, patterns = patterns, filters = filters) }
        val loads = ImageLoads(source = source, codec = codec)
        val withImages = resolveImages(doc = doc, images = images, loads = loads, onIssue = onIssue)
        val withTiles = resolvePatternTiles(doc = withImages, patterns = patterns, loads = loads, onIssue = onIssue)
        return resolveFilterImages(doc = withTiles, filters = filters, loads = loads, onIssue = onIssue)
    }
}

/** One unresolved `<image>` found by the document walk: its [nodeId] and [href]. */
internal class PendingImage(
    public val nodeId: NodeId,
    public val href: String,
)

/**
 * Collect [node] if it needs resolving: an unresolved `<image>` into
 * [images], a pattern (for tile-image resolution) into [patterns], a filter
 * with a raster `feImage` primitive into [filters].
 */
private fun collectAssetNode(
    node: SvgNode,
    images: MutableList<PendingImage>,
    patterns: MutableList<SvgPattern>,
    filters: MutableList<SvgFilter>,
) {
    when (node) {
        is SvgImage -> {
            when (val ref = node.href) {
                is ImageRef.Unresolved -> images += PendingImage(nodeId = node.nodeId, href = ref.href)
                is ImageRef.Resolved -> Unit
            }
        }

        is SvgPattern -> {
            patterns += node
        }

        // Fragment (#id) feImage hrefs resolve at projection, not here.
        is SvgFilter -> {
            if (node.primitives.any(predicate = ::isRasterFeImage)) {
                filters += node
            }
        }

        is SvgContainer,
        is SvgGradient,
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

/** Whether [primitive] is an unresolved `feImage` with a raster (non-`#fragment`) href. */
private fun isRasterFeImage(primitive: FilterPrimitive): Boolean =
    primitive is FilterPrimitive.Image &&
        primitive.image is ImageRef.Unresolved &&
        primitive.href.isNotEmpty() &&
        !primitive.href.startsWith(prefix = FRAGMENT_PREFIX)

/**
 * Resolve the document's own `<image>` nodes in [images] order, writing
 * each decoded reference into [doc] by node id.
 */
private suspend fun resolveImages(
    doc: SvgDocument,
    images: List<PendingImage>,
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): SvgDocument {
    var out = doc
    for (entry in images) {
        val href = entry.href
        val decoded =
            loads.resolve(href = href) { problem ->
                onIssue(
                    SvgIssue(
                        severity = Severity.Warning,
                        message = "image href '${href.issueValue()}' $problem; leaving unresolved",
                        source = null,
                    ),
                )
            } ?: continue
        out =
            out.setAttrInternal(
                id = entry.nodeId,
                attr = SvgImage.Href,
                value =
                    ImageRef.Resolved(
                        key = decoded.key,
                        width = decoded.width,
                        height = decoded.height,
                        hasIntrinsicSize = decoded.hasIntrinsicSize,
                    ),
            )
    }
    return out
}

/**
 * Resolve `<image>` nodes inside the tiles of [patterns].
 *
 * **Gotcha:** tile nodes live outside the document container-tree
 * (SvgPattern.tile, not a container's children), so `doc.walk` never visits
 * them and setAttrInternal/findById cannot reach them by NodeId. The
 * resolved tile list is written back via the PATTERN's own (indexed) nodeId
 * using the [SvgPattern.Tile] lens, the only path that can mutate tile
 * content through the normal document rewrite API.
 */
private suspend fun resolvePatternTiles(
    doc: SvgDocument,
    patterns: List<SvgPattern>,
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): SvgDocument {
    var out = doc
    for (pattern in patterns) {
        val resolvedTile = resolveTileImages(nodes = pattern.tile, loads = loads, onIssue = onIssue)
        if (resolvedTile !== pattern.tile) {
            out = out.setAttrInternal(id = pattern.nodeId, attr = SvgPattern.Tile, value = resolvedTile)
        }
    }
    return out
}

/**
 * Resolve raster `feImage` primitives of [filters]. Primitives are typed
 * values inside SvgFilter (not container children), so the resolved list is
 * written back whole via the [SvgFilter.Primitives] lens, as pattern tiles are.
 */
private suspend fun resolveFilterImages(
    doc: SvgDocument,
    filters: List<SvgFilter>,
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): SvgDocument {
    var out = doc
    for (filter in filters) {
        val resolved = resolveFeImagePrimitives(primitives = filter.primitives, loads = loads, onIssue = onIssue)
        if (resolved !== filter.primitives) {
            out = out.setAttrInternal(id = filter.nodeId, attr = SvgFilter.Primitives, value = resolved)
        }
    }
    return out
}

/**
 * Resolve every raster (non-`#fragment`) [FilterPrimitive.Image] in
 * [primitives] through [loads]. Failures warn
 * via [onIssue] and leave the primitive [ImageRef.Unresolved] (the
 * projection disables it). Returns the input list reference-equal when
 * nothing resolved.
 */
private suspend fun resolveFeImagePrimitives(
    primitives: ImmutableList<FilterPrimitive>,
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): ImmutableList<FilterPrimitive> {
    var changed = false
    val out =
        primitives.map { primitive ->
            if (primitive !is FilterPrimitive.Image ||
                primitive.image !is ImageRef.Unresolved ||
                primitive.href.isEmpty() ||
                primitive.href.startsWith(prefix = FRAGMENT_PREFIX)
            ) {
                return@map primitive
            }
            val href = primitive.href
            val decoded =
                loads.resolve(href = href) { problem ->
                    onIssue(
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "feImage href '${href.issueValue()}' $problem; primitive disabled",
                            source = null,
                        ),
                    )
                } ?: return@map primitive
            changed = true
            primitive.copy(image = ImageRef.Resolved(key = decoded.key, width = decoded.width, height = decoded.height))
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
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): ImmutableList<SvgNode> {
    var changed = false
    val result =
        nodes.map { node ->
            val resolved = resolveTileNode(node = node, loads = loads, onIssue = onIssue)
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
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): SvgNode =
    when (node) {
        is SvgImage -> {
            resolveTileImage(node = node, loads = loads, onIssue = onIssue)
        }

        is SvgContainer -> {
            val resolvedChildren = resolveTileImages(nodes = node.children, loads = loads, onIssue = onIssue)
            if (resolvedChildren !== node.children) {
                node.withChildren(newChildren = resolvedChildren)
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
    loads: ImageLoads,
    onIssue: (SvgIssue) -> Unit,
): SvgImage {
    val href =
        when (val ref = node.href) {
            is ImageRef.Resolved -> return node
            is ImageRef.Unresolved -> ref.href
        }
    val decoded =
        loads.resolve(href = href) { problem ->
            onIssue(
                SvgIssue(
                    severity = Severity.Warning,
                    message = "image href '${href.issueValue()}' $problem; leaving unresolved",
                    source = null,
                ),
            )
        } ?: return node
    return node.withHref(
        href =
            ImageRef.Resolved(
                key = decoded.key,
                width = decoded.width,
                height = decoded.height,
                hasIntrinsicSize = decoded.hasIntrinsicSize,
            ),
    )
}
