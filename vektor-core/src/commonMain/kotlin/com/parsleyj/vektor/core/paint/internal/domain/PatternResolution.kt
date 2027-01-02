package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.geometry.viewBoxFit
import com.parsleyj.vektor.document.model.NodeId
import com.parsleyj.vektor.document.model.PatternContentUnits
import com.parsleyj.vektor.document.model.PatternUnits
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.internal.domain.svgPattern
import com.parsleyj.vektor.scene.paint.ResolvedPaint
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
private val tileProjector: BasicShapesProjectGeometry =
    BasicShapesProjectGeometry(cache = ProjectionCache(maxEntries = 0))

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
    val merged = mergePatternChain(doc = doc, start = target, viewportMemo = viewportMemo)

    // -- 2. Size guard: null or zero width/height → empty pattern --
    val units = merged.patternUnits ?: PatternUnits.OBJECT_BOUNDING_BOX
    val percentBase = percentBaseOf(viewportMemo = viewportMemo, pattern = target, units = units, bounds = bounds)
    val horizontal = LengthContext(viewportRefLength = percentBase.width, fontSize = DEFAULT_FONT_SIZE)
    val vertical = LengthContext(viewportRefLength = percentBase.height, fontSize = DEFAULT_FONT_SIZE)
    val size =
        patternSize(pattern = merged, horizontal = horizontal, vertical = vertical, onIssue = onIssue)
            ?: return ResolvedPaint.None

    // -- 3. tileRect from patternUnits --
    val resolvedX = merged.x?.resolve(ctx = horizontal) ?: 0f
    val resolvedY = merged.y?.resolve(ctx = vertical) ?: 0f
    // tileRect is always in the units' own coordinate frame; the OBB mapping
    // is folded into [transform] below, not into the rect itself.
    val tileRect = Rect(x = resolvedX, y = resolvedY, width = size.width, height = size.height)

    // -- 4. transform = patternTransform ∘ OBB-bbox-map(bounds) --
    // The SVG text puts patternTransform inside the box map, as for gradients. Chrome and
    // resvg resolve the tile in user space first and transform it there, and so does this.
    val obbCtm =
        when (units) {
            PatternUnits.OBJECT_BOUNDING_BOX -> {
                Affine.translate(tx = bounds.x, ty = bounds.y) * Affine.scale(sx = bounds.width, sy = bounds.height)
            }

            PatternUnits.USER_SPACE_ON_USE -> {
                Affine.identity()
            }
        }
    val patTransform = merged.patternTransform ?: Affine.identity()
    val transform = patTransform * obbCtm

    // Singular guard on each factor: rounding in their product can hide a zero determinant.
    if (isSingular(map = patTransform) || isSingular(map = obbCtm)) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "pattern has a non-invertible transform; painting nothing",
                    source = null,
                ),
        )
        return ResolvedPaint.None
    }

    // -- 5. Project tile children --
    val viewBox = merged.viewBox
    if (viewBox != null && viewBox.isEmpty) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "pattern has zero or negative viewBox size; painting nothing",
                    source = null,
                ),
        )
        return ResolvedPaint.None
    }
    val tile =
        tileProjector.projectTile(
            tile = merged.tile,
            contentCtm =
                patternContentCtm(
                    pattern = merged,
                    units = units,
                    tileRect = tileRect,
                    bounds = bounds,
                    transform = patTransform,
                ),
            viewport = viewportMemo.around(nodeId = merged.nodeId),
            references =
                ReferenceResolution(
                    doc = doc,
                    visited = visited,
                    onIssue = onIssue,
                    viewportMemo = viewportMemo,
                ),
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
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "pattern has unresolved width or height; painting nothing",
                    source = null,
                ),
        )
        return null
    }
    val size = Size(width = width.resolve(ctx = horizontal), height = height.resolve(ctx = vertical))
    if (size.width <= 0f || size.height <= 0f) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "pattern has zero or negative tile size; painting nothing",
                    source = null,
                ),
        )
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
        return tileContentCtm(
            contentUnits = pattern.patternContentUnits ?: PatternContentUnits.USER_SPACE_ON_USE,
            bounds = bounds,
            patternTransform = transform,
        )
    }
    val box =
        when (units) {
            PatternUnits.OBJECT_BOUNDING_BOX -> Size(width = bounds.width, height = bounds.height)
            PatternUnits.USER_SPACE_ON_USE -> Size(width = 1f, height = 1f)
        }
    val viewport = Size(width = tileRect.width * box.width, height = tileRect.height * box.height)
    return tileContentCtm(
        contentUnits = PatternContentUnits.USER_SPACE_ON_USE,
        bounds = bounds,
        patternTransform = transform,
    ) *
        viewBoxFit(
            viewBox = viewBox,
            canvas = viewport,
            par =
                pattern.preserveAspectRatio ?: PreserveAspectRatio.DEFAULT,
        )
}

/** What 100% of the tile lengths of [pattern] is in [units], for an element with the box [bounds]. */
private fun percentBaseOf(
    viewportMemo: ViewportLookup,
    pattern: SvgPattern,
    units: PatternUnits,
    bounds: Rect,
): Size =
    when (units) {
        PatternUnits.OBJECT_BOUNDING_BOX -> Size(width = 1f, height = 1f)

        PatternUnits.USER_SPACE_ON_USE ->
            viewportMemo.around(nodeId = pattern.nodeId)
                ?: Size(width = bounds.width, height = bounds.height)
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
    val sx = hypot(x = patternTransform.a, y = patternTransform.b)
    val sy = hypot(x = patternTransform.c, y = patternTransform.d)
    return when (contentUnits) {
        PatternContentUnits.USER_SPACE_ON_USE -> Affine.scale(sx = sx, sy = sy)
        PatternContentUnits.OBJECT_BOUNDING_BOX -> Affine.scale(sx = sx * bounds.width, sy = sy * bounds.height)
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
    viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
): SvgPattern {
    val acc = PatternChainAccumulator()
    val seen = mutableSetOf<String>()
    var node: SvgPattern? = start
    while (node != null) {
        acc.merge(node = node, viewportMemo = viewportMemo)
        val nextHref = node.href
        if (nextHref == null || !seen.add(element = nextHref)) {
            break
        }
        node = doc.patternById(svgId = nextHref)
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
            val viewport = viewportMemo.around(nodeId = node.nodeId)
            tile = node.tile.map { it.withFoldedOrigins(viewport = viewport) }.toPersistentList()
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
        svgPattern(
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
