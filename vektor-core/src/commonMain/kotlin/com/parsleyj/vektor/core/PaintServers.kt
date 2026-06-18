package com.parsleyj.vektor.core

import com.parsleyj.vektor.core.internal.projectTileChildren
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.sqrt

/**
 * Resolve a `url(#refId)` paint reference into a renderer-ready
 * [ResolvedPaint].
 *
 * Resolution walks the [SvgGradient.href] template chain
 * (own-set attributes win; stops come from the nearest gradient in
 * the chain that HAS stops; cycles terminate at the repeating edge),
 * then lowers coordinates per the effective gradientUnits:
 *
 * - OBJECT_BOUNDING_BOX (default): coordinates resolve to unit-box
 *   FRACTIONS (`50%` ≡ `0.5`) and the bbox mapping
 *   `translate(bounds.x, bounds.y) * scale(bounds.w, bounds.h)`
 *   prepends the gradientTransform in the emitted
 *   [ResolvedPaint.Gradient.transform].
 * - USER_SPACE_ON_USE: percentages resolve against the root viewport
 *   ([SvgDocument.root]'s viewBox): width for x-coordinates, height
 *   for y, and the normalized diagonal `√((w²+h²)/2)` for radii.
 *
 * Spec degeneracies (all reported through [onIssue] only when they
 * are author errors):
 * - zero stops → [ResolvedPaint.None];
 * - one stop → [ResolvedPaint.Solid] of that stop;
 * - zero-length linear vector, zero radius, or a focal circle equal
 *   to the end circle → Solid of the LAST stop;
 * - negative radius → None + Warning (author error);
 * - non-invertible gradient transform → None + Warning (no shader
 *   backend can consume a singular local matrix);
 * - missing id / non-gradient target → None + Warning (transparent
 *   fallback).
 *
 * [alpha] (the composed fill/stroke opacity) folds into the Solid
 * color or rides on [ResolvedPaint.Gradient.alpha]. [currentColor]
 * resolves [Color.CurrentColor] stop colors.
 *
 * Target dispatch branches on the [SvgGradient] / [SvgContainer]
 * markers; the graphic leaves stay enumerated (not `is SvgGraphic`) so a
 * new graphic leaf breaks the `when` at compile time rather than being
 * silently treated as an unsupported paint target.
 */
internal fun resolvePaintServer(
    doc: SvgDocument,
    refId: String,
    bounds: Rect,
    alpha: Float,
    currentColor: Color.Resolved,
    onIssue: IssueSink,
    visited: Set<String>,
): ResolvedPaint {
    // Cycle guard: a paint reference that re-enters an id already on the
    // current resolution chain (a self-reference, or an #a↔#b loop) paints
    // nothing. The [visited] set is the recursion bound (finite #ids).
    if (refId in visited) {
        onIssue.report(
            SvgIssue(Severity.Warning, "cyclic paint reference url(#$refId); painting nothing", null),
        )
        return ResolvedPaint.None
    }
    val template =
        when (val target = doc.elementsById[refId]) {
            // Branch on the SvgGradient marker: both gradient leaves
            // (linear, radial) take the same merge-chain path.
            is SvgGradient -> {
                mergeChain(doc, target)
            }

            // A <pattern> resolves through the pattern path (Step 3), with [refId]
            // added to the cycle guard before the tile is projected.
            is SvgPattern -> {
                return resolvePattern(doc, target, bounds, alpha, onIssue, visited + refId)
            }

            null -> {
                onIssue.report(
                    SvgIssue(Severity.Warning, "unresolved paint reference url(#$refId); painting nothing", null),
                )
                return ResolvedPaint.None
            }

            // The SvgContainer marker absorbs the container family in one
            // arm. The graphic leaves below stay enumerated rather than
            // collapsing to `is SvgGraphic` on purpose: SvgImage is also an
            // SvgGraphic, and an `is SvgGraphic` arm would silently swallow a
            // newly-added graphic leaf as "unsupported" with no compile error.
            // Listing them keeps the `when` breaking at compile time when the
            // sealed set grows, forcing a deliberate triage of the new leaf.
            is SvgContainer -> {
                return unsupportedPaintTarget(refId, onIssue)
            }

            is SvgFilter,
            is SvgUse,
            is SvgCircle,
            is SvgRect,
            is SvgEllipse,
            is SvgLine,
            is SvgPolygon,
            is SvgPolyline,
            is SvgPath,
            is SvgImage,
            is SvgText,
            is SvgTitle,
            is SvgDesc,
            is SvgMetadata,
            -> {
                return unsupportedPaintTarget(refId, onIssue)
            }
        }
    val stops = template.stops
    if (stops.isEmpty()) return ResolvedPaint.None
    val resolvedStops =
        stops.map { stop ->
            val base =
                when (val c = stop.stopColor) {
                    is Color.Resolved -> c
                    Color.CurrentColor -> currentColor
                }
            ResolvedStop(stop.offset, base.copy(a = base.a * stop.stopOpacity))
        }
    if (resolvedStops.size == 1) return gradientSolid(resolvedStops.single(), alpha)

    val units = template.units ?: GradientUnits.OBJECT_BOUNDING_BOX
    val viewport = doc.root.viewBox
    val unitsCtm =
        when (units) {
            GradientUnits.OBJECT_BOUNDING_BOX -> {
                Affine.translate(bounds.x, bounds.y) * Affine.scale(bounds.width, bounds.height)
            }

            GradientUnits.USER_SPACE_ON_USE -> {
                Affine.identity()
            }
        }
    val transform = unitsCtm * (template.gradientTransform ?: Affine.identity())
    if (transform.a * transform.d - transform.c * transform.b == 0f) {
        onIssue.report(
            SvgIssue(
                Severity.Warning,
                "url(#$refId) has a non-invertible gradient transform; painting nothing",
                null,
            ),
        )
        return ResolvedPaint.None
    }
    val refW = viewport?.width ?: 0f
    val refH = viewport?.height ?: 0f
    val ctx =
        GradientResolveContext(
            resolvedStops = resolvedStops,
            units = units,
            transform = transform,
            spread = template.spread ?: SpreadMethod.PAD,
            alpha = alpha,
            refW = refW,
            refH = refH,
            refDiag = sqrt((refW * refW + refH * refH) / 2f),
            refId = refId,
            onIssue = onIssue,
        )

    return when (template) {
        is GradientTemplate.Linear -> template.resolveLinear(ctx)
        is GradientTemplate.Radial -> template.resolveRadial(ctx)
    }
}

/**
 * Resolve a `<pattern>` paint reference into a renderer-ready
 * [ResolvedPaint.Pattern] (or [ResolvedPaint.None] for a degenerate
 * pattern). [visited] already contains the resolving pattern's own id, so
 * a tile child that re-references it terminates at the cycle guard.
 *
 * Steps: href-chain merge (first-set-wins); empty/zero size guard;
 * tileRect from effective patternUnits; transform = OBB-bbox-map(bounds) ∘
 * patternTransform with singular guard; tile projected via [projectTileChildren]
 * with [visited] forwarded for nested-pattern cycle detection;
 * alpha folded into [ResolvedPaint.Pattern.alpha].
 */
private fun resolvePattern(
    doc: SvgDocument,
    target: SvgPattern,
    bounds: Rect,
    alpha: Float,
    onIssue: IssueSink,
    visited: Set<String>,
): ResolvedPaint {
    // -- 1. href-chain merge (first-set-wins) --
    val merged = mergePatternChain(doc, target)

    // -- 2. Size guard: null or zero width/height → empty pattern --
    val rawWidth = merged.width
    val rawHeight = merged.height
    if (rawWidth == null || rawHeight == null) {
        onIssue.report(
            SvgIssue(Severity.Warning, "pattern has unresolved width or height; painting nothing", null),
        )
        return ResolvedPaint.None
    }
    val resolvedWidth =
        rawWidth.resolve(LengthContext(viewportRefLength = 1f, fontSize = DEFAULT_FONT_SIZE))
    val resolvedHeight =
        rawHeight.resolve(LengthContext(viewportRefLength = 1f, fontSize = DEFAULT_FONT_SIZE))
    if (resolvedWidth <= 0f || resolvedHeight <= 0f) {
        onIssue.report(
            SvgIssue(Severity.Warning, "pattern has zero or negative tile size; painting nothing", null),
        )
        return ResolvedPaint.None
    }

    // -- 3. tileRect from patternUnits --
    val units = merged.patternUnits ?: PatternUnits.OBJECT_BOUNDING_BOX
    val resolvedX =
        merged.x?.resolve(LengthContext(viewportRefLength = 1f, fontSize = DEFAULT_FONT_SIZE)) ?: 0f
    val resolvedY =
        merged.y?.resolve(LengthContext(viewportRefLength = 1f, fontSize = DEFAULT_FONT_SIZE)) ?: 0f
    // tileRect is always in the units' own coordinate frame; the OBB mapping
    // is folded into [transform] below, not into the rect itself.
    val tileRect = Rect(resolvedX, resolvedY, resolvedWidth, resolvedHeight)

    // -- 4. transform = OBB-bbox-map(bounds) ∘ patternTransform --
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
    val transform = obbCtm * patTransform

    // Singular guard: if the 2×2 part has zero determinant, the pattern transform is non-invertible.
    if (transform.a * transform.d - transform.c * transform.b == 0f) {
        onIssue.report(
            SvgIssue(Severity.Warning, "pattern has a non-invertible transform; painting nothing", null),
        )
        return ResolvedPaint.None
    }

    // -- 5. Project tile children --
    val contentUnits = merged.patternContentUnits ?: PatternContentUnits.USER_SPACE_ON_USE
    val tile =
        projectTileChildren(
            tile = merged.tile,
            contentUnits = contentUnits,
            hostBounds = bounds,
            doc = doc,
            onIssue = onIssue,
            visited = visited,
        )

    // -- 6. Build Pattern --
    return ResolvedPaint.Pattern(
        tile = tile.toPersistentList(),
        tileRect = tileRect,
        transform = transform,
        alpha = alpha,
    )
}

/**
 * First-set-wins merge of [start]'s attribute chain down its [SvgPattern.href]
 * links. Mirrors the gradient [mergeChain] idiom.
 */
private fun mergePatternChain(
    doc: SvgDocument,
    start: SvgPattern,
): SvgPattern {
    val acc = PatternChainAccumulator()
    val seen = mutableSetOf<String>()
    var node: SvgPattern? = start
    while (node != null) {
        acc.merge(node)
        val nextHref = node.href?.takeIf { seen.add(it) } ?: break
        node = doc.patternById(nextHref)
    }
    return acc.toMerged()
}

/** First-set-wins accumulator for the [SvgPattern] href chain. */
private class PatternChainAccumulator {
    private var tile: ImmutableList<SvgNode>? = null
    private var x: Length? = null
    private var y: Length? = null
    private var width: Length? = null
    private var height: Length? = null
    private var patternUnits: PatternUnits? = null
    private var patternContentUnits: PatternContentUnits? = null
    private var patternTransform: Affine? = null

    fun merge(node: SvgPattern) {
        if (tile == null && node.tile.isNotEmpty()) tile = node.tile
        x = x ?: node.x
        y = y ?: node.y
        width = width ?: node.width
        height = height ?: node.height
        patternUnits = patternUnits ?: node.patternUnits
        patternContentUnits = patternContentUnits ?: node.patternContentUnits
        patternTransform = patternTransform ?: node.patternTransform
    }

    fun toMerged(): SvgPattern =
        SvgPattern(
            nodeId = NodeId.mint(),
            id = null,
            tile = tile ?: persistentListOf(),
            x = x,
            y = y,
            width = width,
            height = height,
            patternUnits = patternUnits,
            patternContentUnits = patternContentUnits,
            patternTransform = patternTransform,
        )
}

/**
 * Report the "url(#[refId]) is not a supported paint server" Warning and
 * return the transparent fallback ([ResolvedPaint.None]) — the lenient
 * outcome for a paint reference that resolves to a non-gradient element.
 */
private fun unsupportedPaintTarget(
    refId: String,
    onIssue: IssueSink,
): ResolvedPaint {
    onIssue.report(
        SvgIssue(
            Severity.Warning,
            "url(#$refId) does not reference a supported paint server; painting nothing",
            null,
        ),
    )
    return ResolvedPaint.None
}

/**
 * The shared resolution facts the outer [resolvePaintServer] pass computes
 * once, before the linear/radial split, and hands to the geometry-owning
 * [GradientTemplate] members. A plain value holder: every field is an
 * already-derived fact, not a raw template attribute.
 *
 * - [resolvedStops]: at least two stops by construction (empty → None and
 *   single-stop → Solid are decided before this is built).
 * - [units]: already defaulted (no `null` here).
 * - [transform]: the units mapping composed with the gradientTransform,
 *   already checked invertible.
 * - [spread]: already defaulted to [SpreadMethod.PAD].
 * - [alpha]: the composed fill/stroke opacity to ride on the gradient.
 * - [refW] / [refH] / [refDiag]: viewport width, height, and the normalized
 *   diagonal `√((w²+h²)/2)` percentages resolve against in user space (0 if
 *   no viewBox).
 * - [refId] / [onIssue]: for emitting the per-type degeneracy warnings.
 */
private class GradientResolveContext(
    val resolvedStops: List<ResolvedStop>,
    val units: GradientUnits,
    val transform: Affine,
    val spread: SpreadMethod,
    val alpha: Float,
    val refW: Float,
    val refH: Float,
    val refDiag: Float,
    val refId: String,
    val onIssue: IssueSink,
)

/** Default `font-size` for em/ex lengths in gradient and pattern coordinates. */
private const val DEFAULT_FONT_SIZE = 16f

/**
 * A single-stop or degenerate gradient collapses to a flat fill of
 * [stop], with the composed [alpha] folded into its alpha channel.
 */
private fun gradientSolid(
    stop: ResolvedStop,
    alpha: Float,
): ResolvedPaint.Solid = ResolvedPaint.Solid(stop.color.copy(a = stop.color.a * alpha))

/**
 * Resolve a gradient coordinate [l] against [viewportRef] under
 * [units]: in objectBoundingBox a percentage and its fraction coincide
 * (the reference length is 1), in userSpaceOnUse percentages span the
 * viewport axis.
 */
private fun resolveGradientLength(
    l: Length,
    viewportRef: Float,
    units: GradientUnits,
): Float {
    val ref =
        when (units) {
            GradientUnits.OBJECT_BOUNDING_BOX -> 1f
            GradientUnits.USER_SPACE_ON_USE -> viewportRef
        }
    return l.resolve(LengthContext(viewportRefLength = ref, fontSize = DEFAULT_FONT_SIZE))
}

/**
 * Like [resolveGradientLength], but supplies the spec default as a
 * PERCENTAGE when [length] is unset — gradient coordinate defaults span
 * the viewport, not single user units.
 */
private fun gradientCoord(
    length: Length?,
    defaultPercent: Float,
    viewportRef: Float,
    units: GradientUnits,
): Float = resolveGradientLength(length ?: Length(defaultPercent, LengthUnit.PERCENT), viewportRef, units)

/**
 * The effective attribute set of a gradient after walking its `href`
 * template chain: per-attribute first-set-wins, stops from the
 * nearest stop-carrying gradient.
 */
private sealed interface GradientTemplate {
    val units: GradientUnits?
    val gradientTransform: Affine?
    val spread: SpreadMethod?
    val stops: ImmutableList<SvgStop>

    data class Linear(
        val x1: Length?,
        val y1: Length?,
        val x2: Length?,
        val y2: Length?,
        override val units: GradientUnits?,
        override val gradientTransform: Affine?,
        override val spread: SpreadMethod?,
        override val stops: ImmutableList<SvgStop>,
    ) : GradientTemplate {
        /**
         * Resolve this linear template against the already-computed shared
         * [ctx] into a renderer-ready [ResolvedPaint]. Owns the linear
         * degeneracy rule: a zero-length local vector (`from == to`,
         * evaluated on the resolved LOCAL endpoints, independent of
         * [GradientResolveContext.transform]) collapses to a Solid of the
         * last stop.
         */
        fun resolveLinear(ctx: GradientResolveContext): ResolvedPaint {
            val from =
                Point(
                    gradientCoord(x1, 0f, ctx.refW, ctx.units),
                    gradientCoord(y1, 0f, ctx.refH, ctx.units),
                )
            val to =
                Point(
                    gradientCoord(x2, 100f, ctx.refW, ctx.units),
                    gradientCoord(y2, 0f, ctx.refH, ctx.units),
                )
            if (from == to) return gradientSolid(ctx.resolvedStops.last(), ctx.alpha)
            return ResolvedPaint.Linear(
                from = from,
                to = to,
                stops = ctx.resolvedStops.toPersistentList(),
                transform = ctx.transform,
                spread = ctx.spread,
                alpha = ctx.alpha,
            )
        }
    }

    data class Radial(
        val cx: Length?,
        val cy: Length?,
        val r: Length?,
        val fx: Length?,
        val fy: Length?,
        val fr: Length?,
        override val units: GradientUnits?,
        override val gradientTransform: Affine?,
        override val spread: SpreadMethod?,
        override val stops: ImmutableList<SvgStop>,
    ) : GradientTemplate {
        /**
         * Resolve this radial template against the already-computed shared
         * [ctx] into a renderer-ready [ResolvedPaint]. Owns the radial
         * degeneracy rules, each guarding the geometry it sits beside:
         * negative radius → None + Warning (author error); zero radius →
         * Solid of the last stop; a focal circle equal to the end circle
         * with no distinct focal point (`focal == null && focalRadius ==
         * radius`) → Solid of the last stop.
         */
        fun resolveRadial(ctx: GradientResolveContext): ResolvedPaint {
            val radius = gradientCoord(r, 50f, ctx.refDiag, ctx.units)
            if (radius < 0f) {
                ctx.onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "radialGradient url(#${ctx.refId}) has a negative radius; painting nothing",
                        null,
                    ),
                )
                return ResolvedPaint.None
            }
            if (radius == 0f) return gradientSolid(ctx.resolvedStops.last(), ctx.alpha)
            val center =
                Point(
                    gradientCoord(cx, 50f, ctx.refW, ctx.units),
                    gradientCoord(cy, 50f, ctx.refH, ctx.units),
                )
            // fx/fy default to the CENTER (not a fixed percentage).
            val focal =
                when {
                    fx == null && fy == null -> {
                        null
                    }

                    else -> {
                        Point(
                            fx?.let { resolveGradientLength(it, ctx.refW, ctx.units) } ?: center.x,
                            fy?.let { resolveGradientLength(it, ctx.refH, ctx.units) } ?: center.y,
                        ).takeIf { it != center }
                    }
                }
            // SVG2 focal radius; negative is invalid and means unset.
            // Concentric equal circles cannot shade — degenerate like
            // r == 0, so the last stop pads everything.
            val focalRadius = (fr?.let { resolveGradientLength(it, ctx.refDiag, ctx.units) } ?: 0f).coerceAtLeast(0f)
            if (focal == null && focalRadius == radius) return gradientSolid(ctx.resolvedStops.last(), ctx.alpha)
            return ResolvedPaint.Radial(
                center = center,
                radius = radius,
                focal = focal,
                focalRadius = focalRadius,
                stops = ctx.resolvedStops.toPersistentList(),
                transform = ctx.transform,
                spread = ctx.spread,
                alpha = ctx.alpha,
            )
        }
    }
}

/**
 * First-set-wins accumulator for the inheritance-bearing fields shared
 * across gradient TYPES ([SvgGradient]). [mergeChain] threads one of
 * these down the `href` chain so the shared reads happen on a single
 * [SvgGradient] path rather than being copy-pasted per concrete leaf;
 * geometry stays in the per-type arms.
 */
private class SharedFields {
    var units: GradientUnits? = null
    var gradientTransform: Affine? = null
    var spread: SpreadMethod? = null
    var stops: ImmutableList<SvgStop>? = null
}

/**
 * Fold [node]'s shared attributes (units, transform, spread, stops)
 * into [acc] under first-set-wins, and return the `href` to continue
 * the chain walk. Read polymorphically through [SvgGradient] so the two
 * gradient leaves share one code path.
 */
private fun mergeSharedInto(
    acc: SharedFields,
    node: SvgGradient,
): String? {
    acc.units = acc.units ?: node.gradientUnits
    acc.gradientTransform = acc.gradientTransform ?: node.gradientTransform
    acc.spread = acc.spread ?: node.spreadMethod
    if (acc.stops == null && node.stops.isNotEmpty()) acc.stops = node.stops
    return node.href
}

/**
 * First-set-wins accumulator threaded down a gradient's `href` chain by
 * [mergeChain]. Holds the per-type geometry slots, wraps the shared
 * inheritance fields ([SharedFields]), and records the "was the chain head
 * a linear?" decision that selects which [GradientTemplate] leaf
 * [toTemplate] builds. Replaces the loose `var`s the walk used; mirrors the
 * established accumulator pattern (BoundsAccumulator in `PathBounds.kt`,
 * PenCarry in `ProjectGeometry.kt`).
 */
private class GradientChainAccumulator {
    // linear geometry
    private var x1: Length? = null
    private var y1: Length? = null
    private var x2: Length? = null
    private var y2: Length? = null

    // radial geometry
    private var cx: Length? = null
    private var cy: Length? = null
    private var r: Length? = null
    private var fx: Length? = null
    private var fy: Length? = null
    private var fr: Length? = null

    // shared inheritance fields (units, transform, spread, stops)
    private val shared = SharedFields()
    private var startIsLinear = false
    private var first = true

    /**
     * Fold [node] in under first-set-wins — geometry from the matching
     * concrete leaf, shared attributes through [mergeSharedInto] — and
     * return the next `href` to walk. The first folded node decides the
     * built leaf type ([startIsLinear]).
     */
    fun merge(node: SvgGradient): String? {
        val nextHref =
            when (node) {
                is SvgLinearGradient -> {
                    if (first) startIsLinear = true
                    x1 = x1 ?: node.x1
                    y1 = y1 ?: node.y1
                    x2 = x2 ?: node.x2
                    y2 = y2 ?: node.y2
                    mergeSharedInto(shared, node)
                }

                is SvgRadialGradient -> {
                    cx = cx ?: node.cx
                    cy = cy ?: node.cy
                    r = r ?: node.r
                    fx = fx ?: node.fx
                    fy = fy ?: node.fy
                    fr = fr ?: node.fr
                    mergeSharedInto(shared, node)
                }
            }
        first = false
        return nextHref
    }

    /**
     * Build the final template from the gathered slots: the head's type
     * selects the leaf, unset geometry carries `null` (defaulted later),
     * and stops default to empty when no ancestor carried any.
     */
    fun toTemplate(): GradientTemplate {
        val mergedStops = shared.stops ?: persistentListOf()
        return if (startIsLinear) {
            GradientTemplate.Linear(x1, y1, x2, y2, shared.units, shared.gradientTransform, shared.spread, mergedStops)
        } else {
            GradientTemplate.Radial(cx, cy, r, fx, fy, fr, shared.units, shared.gradientTransform, shared.spread, mergedStops)
        }
    }
}

/**
 * Walk [start]'s `href` chain accumulating unset attributes. Common
 * attributes (units, transform, spread, stops) inherit across gradient
 * TYPES — read through [SvgGradient] via [mergeSharedInto] regardless of
 * the visited node's concrete type; geometry attributes inherit only
 * from same-type ancestors and are set in the per-type arms. The walk
 * threads a single [GradientChainAccumulator]: each visited gradient leaf
 * folds in (and yields the next href). Because [start] is typed
 * [SvgGradient] and every hop resolves through [SvgDocument.gradientById],
 * the walk is an exhaustive `when` over the two gradient leaves alone — an
 * `href` to a missing or non-gradient id resolves to `null` and ends the
 * walk (a dead end) with whatever was gathered. A repeated id likewise
 * terminates the walk with whatever was gathered (lenient — the cycle is
 * the author's error, the gathered prefix still paints).
 */
private fun mergeChain(
    doc: SvgDocument,
    start: SvgGradient,
): GradientTemplate {
    val acc = GradientChainAccumulator()
    val seen = mutableSetOf<String>()

    var node: SvgGradient? = start
    while (node != null) {
        val nextHref: String? =
            when (node) {
                is SvgLinearGradient -> acc.merge(node)
                is SvgRadialGradient -> acc.merge(node)
            }
        node =
            nextHref
                ?.takeIf { seen.add(it) }
                ?.let { doc.gradientById(it) }
    }

    return acc.toTemplate()
}
