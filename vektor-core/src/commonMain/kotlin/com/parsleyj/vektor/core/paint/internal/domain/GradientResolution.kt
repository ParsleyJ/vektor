package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Point
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.drawableCoordinate
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgLinearGradient
import com.parsleyj.vektor.document.model.SvgRadialGradient
import com.parsleyj.vektor.document.model.SvgStop
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStop
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList

/** Default `font-size` (the CSS initial value) for em/ex lengths in gradient, pattern and filter coordinates. */
internal const val DEFAULT_FONT_SIZE: Float = 16f

/** SVG default end point of a linear gradient (`x2`), as a percentage of the reference length. */
private const val DEFAULT_GRADIENT_END_PERCENT: Float = 100f

/** SVG default radial centre coordinates, as a percentage of the reference lengths. */
private const val DEFAULT_GRADIENT_CENTER_PERCENT: Float = 50f

/** SVG default radial radius, as a percentage of the normalized viewport diagonal. */
private const val DEFAULT_GRADIENT_RADIUS_PERCENT: Float = 50f

/**
 * The shared resolution facts the paint owner's server pass
 * ([com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint])
 * computes once, before the linear/radial split, and hands to the
 * geometry-owning [GradientTemplate] members. A plain value holder: every
 * field is an already-derived fact, not a raw template attribute.
 *
 * - [resolvedStops]: at least two stops by construction (empty → None and
 *   single-stop → Solid are decided before this is built).
 * - [units]: already defaulted (no `null` here).
 * - [transform]: the units mapping composed with the gradientTransform,
 *   already checked invertible.
 * - [spread]: already defaulted to [SpreadMethod.PAD].
 * - [alpha]: the composed fill/stroke opacity to ride on the gradient.
 * - [boundingBox]: what bounding-box units measure, `null` in user space.
 * - [refW] / [refH] / [refDiag]: viewport width, height, and the normalized
 *   diagonal `√((w²+h²)/2)` percentages resolve against in user space (0 if
 *   no viewBox).
 * - [refId] / [onIssue]: for emitting the per-type degeneracy warnings.
 */
internal class GradientResolveContext(
    internal val resolvedStops: List<ResolvedStop>,
    internal val units: GradientUnits,
    internal val transform: Affine,
    internal val spread: SpreadMethod,
    internal val alpha: Float,
    internal val boundingBox: Rect?,
    internal val refW: Float,
    internal val refH: Float,
    internal val refDiag: Float,
    internal val refId: String,
    internal val onIssue: IssueSink,
)

/**
 * A single-stop or degenerate gradient collapses to a flat fill of
 * [stop], with the composed [alpha] folded into its alpha channel.
 */
internal fun gradientSolid(
    stop: ResolvedStop,
    alpha: Float,
): ResolvedPaint.Solid = ResolvedPaint.Solid(color = stop.color.copy(a = stop.color.a * alpha))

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
    return l.resolve(ctx = LengthContext(viewportRefLength = ref, fontSize = DEFAULT_FONT_SIZE)).drawableCoordinate()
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
): Float =
    resolveGradientLength(
        l = length ?: Length(value = defaultPercent, unit = LengthUnit.PERCENT),
        viewportRef = viewportRef,
        units = units,
    )

/** The focal point, or `null` when it coincides with [center] (no focal offset). */
private fun offCenterFocal(
    focal: Point,
    center: Point,
): Point? =
    if (focal != center) {
        focal
    } else {
        null
    }

/**
 * The effective attribute set of a gradient after walking its `href`
 * template chain: per-attribute first-set-wins, stops from the
 * nearest stop-carrying gradient.
 */
internal sealed interface GradientTemplate {
    public val units: GradientUnits?
    public val gradientTransform: Affine?
    public val spread: SpreadMethod?
    public val stops: ImmutableList<SvgStop>

    public data class Linear(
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
        internal fun resolveLinear(ctx: GradientResolveContext): ResolvedPaint {
            val from =
                Point(
                    x = gradientCoord(length = x1, defaultPercent = 0f, viewportRef = ctx.refW, units = ctx.units),
                    y = gradientCoord(length = y1, defaultPercent = 0f, viewportRef = ctx.refH, units = ctx.units),
                )
            val to =
                Point(
                    x =
                        gradientCoord(
                            length = x2,
                            defaultPercent = DEFAULT_GRADIENT_END_PERCENT,
                            viewportRef = ctx.refW,
                            units = ctx.units,
                        ),
                    y = gradientCoord(length = y2, defaultPercent = 0f, viewportRef = ctx.refH, units = ctx.units),
                )
            if (from == to) {
                return gradientSolid(stop = ctx.resolvedStops.last(), alpha = ctx.alpha)
            }
            return ResolvedPaint.Linear(
                from = from,
                to = to,
                stops = ctx.resolvedStops.toPersistentList(),
                transform = ctx.transform,
                spread = ctx.spread,
                alpha = ctx.alpha,
                boundingBox = ctx.boundingBox,
            )
        }
    }

    public data class Radial(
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
        internal fun resolveRadial(ctx: GradientResolveContext): ResolvedPaint {
            val radius =
                gradientCoord(
                    length = r,
                    defaultPercent = DEFAULT_GRADIENT_RADIUS_PERCENT,
                    viewportRef = ctx.refDiag,
                    units = ctx.units,
                )
            if (radius < 0f) {
                ctx.onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "radialGradient url(#${ctx.refId.issueValue()}) has a negative radius; painting nothing",
                            source = null,
                        ),
                )
                return ResolvedPaint.None
            }
            if (radius == 0f) {
                return gradientSolid(stop = ctx.resolvedStops.last(), alpha = ctx.alpha)
            }
            val center =
                Point(
                    x =
                        gradientCoord(
                            length = cx,
                            defaultPercent = DEFAULT_GRADIENT_CENTER_PERCENT,
                            viewportRef = ctx.refW,
                            units = ctx.units,
                        ),
                    y =
                        gradientCoord(
                            length = cy,
                            defaultPercent = DEFAULT_GRADIENT_CENTER_PERCENT,
                            viewportRef = ctx.refH,
                            units = ctx.units,
                        ),
                )
            // fx/fy default to the CENTER (not a fixed percentage).
            val focal =
                when {
                    fx == null && fy == null -> {
                        null
                    }

                    else -> {
                        offCenterFocal(
                            focal =
                                Point(
                                    x =
                                        fx?.let {
                                            resolveGradientLength(
                                                l = it,
                                                viewportRef = ctx.refW,
                                                units = ctx.units,
                                            )
                                        }
                                            ?: center.x,
                                    y =
                                        fy?.let {
                                            resolveGradientLength(
                                                l = it,
                                                viewportRef = ctx.refH,
                                                units = ctx.units,
                                            )
                                        }
                                            ?: center.y,
                                ),
                            center = center,
                        )
                    }
                }
            // SVG2 focal radius; negative is invalid and means unset.
            // Concentric equal circles cannot shade — degenerate like
            // r == 0, so the last stop pads everything.
            val focalRadius =
                (
                    fr?.let { resolveGradientLength(l = it, viewportRef = ctx.refDiag, units = ctx.units) }
                        ?: 0f
                ).coerceAtLeast(minimumValue = 0f)
            if (focal == null && focalRadius == radius) {
                return gradientSolid(stop = ctx.resolvedStops.last(), alpha = ctx.alpha)
            }
            return ResolvedPaint.Radial(
                center = center,
                radius = radius,
                focal = focal,
                focalRadius = focalRadius,
                stops = ctx.resolvedStops.toPersistentList(),
                transform = ctx.transform,
                spread = ctx.spread,
                alpha = ctx.alpha,
                boundingBox = ctx.boundingBox,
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
    if (acc.stops == null && node.stops.isNotEmpty()) {
        acc.stops = node.stops
    }
    return node.href
}

/**
 * First-set-wins accumulator threaded down a gradient's `href` chain by
 * [mergeChain]. Holds the per-type geometry slots, wraps the shared
 * inheritance fields ([SharedFields]), and records the "was the chain head
 * a linear?" decision that selects which [GradientTemplate] leaf
 * [toTemplate] builds. Replaces the loose `var`s the walk used; mirrors the
 * established accumulator pattern (BoundsAccumulator in `PathBounds.kt`,
 * PenCarry in `projection/internal/domain/TextFlattening.kt`).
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
                    if (first) {
                        startIsLinear = true
                    }
                    x1 = x1 ?: node.x1
                    y1 = y1 ?: node.y1
                    x2 = x2 ?: node.x2
                    y2 = y2 ?: node.y2
                    mergeSharedInto(acc = shared, node = node)
                }

                is SvgRadialGradient -> {
                    cx = cx ?: node.cx
                    cy = cy ?: node.cy
                    r = r ?: node.r
                    fx = fx ?: node.fx
                    fy = fy ?: node.fy
                    fr = fr ?: node.fr
                    mergeSharedInto(acc = shared, node = node)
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
            GradientTemplate.Linear(
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                units = shared.units,
                gradientTransform = shared.gradientTransform,
                spread = shared.spread,
                stops = mergedStops,
            )
        } else {
            GradientTemplate.Radial(
                cx = cx,
                cy = cy,
                r = r,
                fx = fx,
                fy = fy,
                fr = fr,
                units = shared.units,
                gradientTransform = shared.gradientTransform,
                spread = shared.spread,
                stops = mergedStops,
            )
        }
    }
}

/**
 * Walk [start]'s `href` chain accumulating unset attributes. A STEP of the
 * paint pipeline, not an entry point: the paint owner
 * ([com.parsleyj.vektor.core.paint.internal.domain.PaintProjection.projectPaint])
 * is the only caller. Common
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
internal fun mergeChain(
    doc: SvgDocument,
    start: SvgGradient,
): GradientTemplate {
    val acc = GradientChainAccumulator()
    val seen = mutableSetOf<String>()

    var node: SvgGradient? = start
    while (node != null) {
        val nextHref: String? =
            when (node) {
                is SvgLinearGradient -> acc.merge(node = node)
                is SvgRadialGradient -> acc.merge(node = node)
            }
        node =
            if (nextHref != null && seen.add(element = nextHref)) {
                doc.gradientById(svgId = nextHref)
            } else {
                null
            }
    }

    return acc.toTemplate()
}
