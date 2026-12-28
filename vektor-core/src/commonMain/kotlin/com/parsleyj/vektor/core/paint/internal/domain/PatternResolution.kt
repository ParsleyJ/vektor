package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.Size
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.geometry.viewBoxFit
import com.parsleyj.vektor.core.model.NodeId
import com.parsleyj.vektor.core.model.PatternContentUnits
import com.parsleyj.vektor.core.model.PatternUnits
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.paint.ResolvedPaint
import com.parsleyj.vektor.core.projection.internal.domain.BasicShapesProjectGeometry
import com.parsleyj.vektor.core.projection.internal.domain.ProjectionCache
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import com.parsleyj.vektor.core.projection.internal.domain.ViewportLookup
import com.parsleyj.vektor.core.projection.internal.domain.ViewportMemo
import com.parsleyj.vektor.core.projection.internal.domain.viewportAround
import com.parsleyj.vektor.core.projection.internal.domain.withFoldedOrigins
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.hypot

/** Projects tile content. It holds no state: a tile's walk never consults the memo. */
private val tileProjector: BasicShapesProjectGeometry = BasicShapesProjectGeometry(ProjectionCache(maxEntries = 0))

/**
 * Resolve a `<pattern>` paint reference into a renderer-ready
 * [ResolvedPaint.Pattern] (or [ResolvedPaint.None] for a degenerate
 * pattern). [visited] already contains the resolving pattern's own id, so
 * a tile child that re-references it terminates at the cycle guard.
 *
 * A STEP of the paint pipeline, not an entry point: the paint owner
 * ([com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint])
 * is the only caller — reach patterns through it, never directly.
 *
 * Steps: href-chain merge (first-set-wins); empty/zero size guard;
 * tileRect from effective patternUnits (percentages are fractions of the box
 * in bounding-box units and measure the viewport around [target], see
 * [viewportAround], in user space units); transform = patternTransform ∘
 * OBB-bbox-map(bounds) with singular guard; empty-viewBox guard (paints
 * nothing); tile projected via [BasicShapesProjectGeometry.projectTile] with
 * the pattern's `viewBox` fitted into the tile and the tile's percentages and
 * `transform-origin` measuring the viewport around the pattern, [visited]
 * forwarded for nested-pattern cycle detection; alpha folded into
 * [ResolvedPaint.Pattern.alpha].
 */
internal fun resolvePattern(
    doc: SvgDocument,
    target: SvgPattern,
    bounds: Rect,
    alpha: Float,
    onIssue: IssueSink,
    visited: Set<String>,
    viewportMemo: ViewportLookup,
): ResolvedPaint {
    // -- 1. href-chain merge (first-set-wins) --
    val merged = mergePatternChain(doc, target, viewportMemo)

    // -- 2. Size guard: null or zero width/height → empty pattern --
    val units = merged.patternUnits ?: PatternUnits.OBJECT_BOUNDING_BOX
    val percentBase = percentBaseOf(viewportMemo, target, units, bounds)
    val horizontal = LengthContext(viewportRefLength = percentBase.width, fontSize = DEFAULT_FONT_SIZE)
    val vertical = LengthContext(viewportRefLength = percentBase.height, fontSize = DEFAULT_FONT_SIZE)
    val size = patternSize(merged, horizontal, vertical, onIssue) ?: return ResolvedPaint.None

    // -- 3. tileRect from patternUnits --
    val resolvedX = merged.x?.resolve(horizontal) ?: 0f
    val resolvedY = merged.y?.resolve(vertical) ?: 0f
    // tileRect is always in the units' own coordinate frame; the OBB mapping
    // is folded into [transform] below, not into the rect itself.
    val tileRect = Rect(resolvedX, resolvedY, size.width, size.height)

    // -- 4. transform = patternTransform ∘ OBB-bbox-map(bounds) --
    // The SVG text puts patternTransform inside the box map, as for gradients. Chrome and
    // resvg resolve the tile in user space first and transform it there, and so does this.
    val obbCtm =
        when (units) {
            PatternUnits.OBJECT_BOUNDING_BOX -> {
                Affine.translate(bounds.x, bounds.y) * Affine.scale(bounds.width, bounds.height)
            }

            PatternUnits.USER_SPACE_ON_USE -> {
                Affine.identity()
            }
        }
    val patTransform = merged.patternTransform ?: Affine.identity()
    val transform = patTransform * obbCtm

    // Singular guard on each factor: rounding in their product can hide a zero determinant.
    if (isSingular(patTransform) || isSingular(obbCtm)) {
        onIssue.report(
            SvgIssue(Severity.Warning, "pattern has a non-invertible transform; painting nothing", null),
        )
        return ResolvedPaint.None
    }

    // -- 5. Project tile children --
    val viewBox = merged.viewBox
    if (viewBox != null && viewBox.isEmpty) {
        onIssue.report(SvgIssue(Severity.Warning, "pattern has zero or negative viewBox size; painting nothing", null))
        return ResolvedPaint.None
    }
    val tile =
        tileProjector.projectTile(
            tile = merged.tile,
            contentCtm = patternContentCtm(merged, units, tileRect, bounds, patTransform),
            viewport = viewportMemo.around(merged.nodeId),
            references = ReferenceResolution(doc, visited, onIssue, viewportMemo),
        )

    // -- 6. Build Pattern --
    return ResolvedPaint.Pattern(
        tile = tile.toPersistentList(),
        tileRect = tileRect,
        transform = transform,
        alpha = alpha,
    )
}

private fun patternSize(
    pattern: SvgPattern,
    horizontal: LengthContext,
    vertical: LengthContext,
    onIssue: IssueSink,
): Size? {
    val width = pattern.width
    val height = pattern.height
    if (width == null || height == null) {
        onIssue.report(SvgIssue(Severity.Warning, "pattern has unresolved width or height; painting nothing", null))
        return null
    }
    val size = Size(width.resolve(horizontal), height.resolve(vertical))
    if (size.width <= 0f || size.height <= 0f) {
        onIssue.report(SvgIssue(Severity.Warning, "pattern has zero or negative tile size; painting nothing", null))
        return null
    }
    return size
}

private fun patternContentCtm(
    pattern: SvgPattern,
    units: PatternUnits,
    tileRect: Rect,
    bounds: Rect,
    transform: Affine,
): Affine {
    val viewBox = pattern.viewBox
    if (viewBox == null) {
        return tileContentCtm(pattern.patternContentUnits ?: PatternContentUnits.USER_SPACE_ON_USE, bounds, transform)
    }
    val box =
        when (units) {
            PatternUnits.OBJECT_BOUNDING_BOX -> Size(bounds.width, bounds.height)
            PatternUnits.USER_SPACE_ON_USE -> Size(1f, 1f)
        }
    val viewport = Size(tileRect.width * box.width, tileRect.height * box.height)
    return tileContentCtm(PatternContentUnits.USER_SPACE_ON_USE, bounds, transform) *
        viewBoxFit(viewBox, viewport, pattern.preserveAspectRatio ?: PreserveAspectRatio.DEFAULT)
}

/** What 100% of the tile lengths of [pattern] is in [units], for an element with the box [bounds]. */
private fun percentBaseOf(
    viewportMemo: ViewportLookup,
    pattern: SvgPattern,
    units: PatternUnits,
    bounds: Rect,
): Size =
    when (units) {
        PatternUnits.OBJECT_BOUNDING_BOX -> Size(1f, 1f)
        PatternUnits.USER_SPACE_ON_USE -> viewportMemo.around(pattern.nodeId) ?: Size(bounds.width, bounds.height)
    }

/**
 * The scale that lays tile content out along the two transformed edges of the
 * tile. The shader supplies the origin, rotation, shear and reflection.
 *
 * Only fractional content grows with the box. User-space content takes the scale
 * of [patternTransform] alone, whatever the units of the tile itself.
 */
private fun tileContentCtm(
    contentUnits: PatternContentUnits,
    bounds: Rect,
    patternTransform: Affine,
): Affine {
    val sx = hypot(patternTransform.a, patternTransform.b)
    val sy = hypot(patternTransform.c, patternTransform.d)
    return when (contentUnits) {
        PatternContentUnits.USER_SPACE_ON_USE -> Affine.scale(sx, sy)
        PatternContentUnits.OBJECT_BOUNDING_BOX -> Affine.scale(sx * bounds.width, sy * bounds.height)
    }
}

private fun isSingular(map: Affine): Boolean = map.a * map.d - map.c * map.b == 0f

/**
 * First-set-wins merge of [start]'s attribute chain down its [SvgPattern.href]
 * links. Mirrors the gradient [mergeChain] idiom. The result has the node id of the
 * pattern that its tile comes from, whose place says what the tile measures.
 */
internal fun mergePatternChain(
    doc: SvgDocument,
    start: SvgPattern,
    viewportMemo: ViewportLookup = ViewportMemo(doc),
): SvgPattern {
    val acc = PatternChainAccumulator()
    val seen = mutableSetOf<String>()
    var node: SvgPattern? = start
    while (node != null) {
        acc.merge(node, viewportMemo)
        val nextHref = node.href
        if (nextHref == null || !seen.add(nextHref)) {
            break
        }
        node = doc.patternById(nextHref)
    }
    return acc.toMerged()
}

/** First-set-wins accumulator for the [SvgPattern] href chain. */
private class PatternChainAccumulator {
    private var tile: ImmutableList<SvgNode>? = null
    private var tileOwner: NodeId? = null
    private var x: Length? = null
    private var y: Length? = null
    private var width: Length? = null
    private var height: Length? = null
    private var patternUnits: PatternUnits? = null
    private var patternContentUnits: PatternContentUnits? = null
    private var patternTransform: Affine? = null
    private var viewBox: Rect? = null
    private var preserveAspectRatio: PreserveAspectRatio? = null

    fun merge(
        node: SvgPattern,
        viewportMemo: ViewportLookup,
    ) {
        if (tile == null && node.tile.isNotEmpty()) {
            val viewport = viewportMemo.around(node.nodeId)
            tile = node.tile.map { it.withFoldedOrigins(viewport) }.toPersistentList()
            tileOwner = node.nodeId
        }
        x = x ?: node.x
        y = y ?: node.y
        width = width ?: node.width
        height = height ?: node.height
        patternUnits = patternUnits ?: node.patternUnits
        patternContentUnits = patternContentUnits ?: node.patternContentUnits
        patternTransform = patternTransform ?: node.patternTransform
        viewBox = viewBox ?: node.viewBox
        preserveAspectRatio = preserveAspectRatio ?: node.preserveAspectRatio
    }

    fun toMerged(): SvgPattern =
        SvgPattern(
            nodeId = tileOwner ?: NodeId.mint(),
            id = null,
            tile = tile ?: persistentListOf(),
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
            viewBox = viewBox,
            preserveAspectRatio = preserveAspectRatio,
        )
}
