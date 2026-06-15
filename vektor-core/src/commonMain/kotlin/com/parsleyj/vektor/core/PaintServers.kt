package com.parsleyj.vektor.core

import kotlinx.collections.immutable.ImmutableList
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
 */
internal fun resolvePaintServer(
    doc: SvgDocument,
    refId: String,
    bounds: Rect,
    alpha: Float,
    currentColor: Color.Resolved,
    onIssue: IssueSink,
): ResolvedPaint {
    val template =
        when (val target = doc.elementsById[refId]) {
            is SvgLinearGradient -> {
                mergeChain(doc, target)
            }

            is SvgRadialGradient -> {
                mergeChain(doc, target)
            }

            null -> {
                onIssue.report(
                    SvgIssue(Severity.Warning, "unresolved paint reference url(#$refId); painting nothing", null),
                )
                return ResolvedPaint.None
            }

            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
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
                onIssue.report(
                    SvgIssue(
                        Severity.Warning,
                        "url(#$refId) does not reference a supported paint server; painting nothing",
                        null,
                    ),
                )
                return ResolvedPaint.None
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
    val spread = template.spread ?: SpreadMethod.PAD

    val refW = viewport?.width ?: 0f
    val refH = viewport?.height ?: 0f
    val refDiag = sqrt((refW * refW + refH * refH) / 2f)

    return when (template) {
        is GradientTemplate.Linear -> {
            val from = Point(gradientCoord(template.x1, 0f, refW, units), gradientCoord(template.y1, 0f, refH, units))
            val to = Point(gradientCoord(template.x2, 100f, refW, units), gradientCoord(template.y2, 0f, refH, units))
            if (from == to) return gradientSolid(resolvedStops.last(), alpha)
            ResolvedPaint.Linear(
                from = from,
                to = to,
                stops = resolvedStops.toPersistentList(),
                transform = transform,
                spread = spread,
                alpha = alpha,
            )
        }

        is GradientTemplate.Radial -> {
            val radius = gradientCoord(template.r, 50f, refDiag, units)
            if (radius < 0f) {
                onIssue.report(
                    SvgIssue(Severity.Warning, "radialGradient url(#$refId) has a negative radius; painting nothing", null),
                )
                return ResolvedPaint.None
            }
            if (radius == 0f) return gradientSolid(resolvedStops.last(), alpha)
            val center = Point(gradientCoord(template.cx, 50f, refW, units), gradientCoord(template.cy, 50f, refH, units))
            // fx/fy default to the CENTER (not a fixed percentage).
            val focal =
                when {
                    template.fx == null && template.fy == null -> {
                        null
                    }

                    else -> {
                        Point(
                            template.fx?.let { resolveGradientLength(it, refW, units) } ?: center.x,
                            template.fy?.let { resolveGradientLength(it, refH, units) } ?: center.y,
                        ).takeIf { it != center }
                    }
                }
            // SVG2 focal radius; negative is invalid and means unset.
            // Concentric equal circles cannot shade — degenerate like
            // r == 0, so the last stop pads everything.
            val focalRadius = (template.fr?.let { resolveGradientLength(it, refDiag, units) } ?: 0f).coerceAtLeast(0f)
            if (focal == null && focalRadius == radius) return gradientSolid(resolvedStops.last(), alpha)
            ResolvedPaint.Radial(
                center = center,
                radius = radius,
                focal = focal,
                focalRadius = focalRadius,
                stops = resolvedStops.toPersistentList(),
                transform = transform,
                spread = spread,
                alpha = alpha,
            )
        }
    }
}

/** Default `font-size` for em/ex lengths in gradient coordinates. */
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
    ) : GradientTemplate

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
    ) : GradientTemplate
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
 * Walk [start]'s `href` chain accumulating unset attributes. Common
 * attributes (units, transform, spread, stops) inherit across gradient
 * TYPES — read through [SvgGradient] via [mergeSharedInto] regardless of
 * the visited node's concrete type; geometry attributes inherit only
 * from same-type ancestors and are set in the per-type arms. A repeated
 * id terminates the walk with whatever was gathered (lenient — the cycle
 * is the author's error, the gathered prefix still paints).
 */
private fun mergeChain(
    doc: SvgDocument,
    start: SvgNode,
): GradientTemplate {
    var x1: Length? = null
    var y1: Length? = null
    var x2: Length? = null
    var y2: Length? = null
    var cx: Length? = null
    var cy: Length? = null
    var r: Length? = null
    var fx: Length? = null
    var fy: Length? = null
    var fr: Length? = null
    val shared = SharedFields()
    val seen = mutableSetOf<String>()

    var startIsLinear = false
    var node: SvgNode? = start
    var first = true
    while (node != null) {
        val nextHref: String?
        when (node) {
            is SvgLinearGradient -> {
                if (first) startIsLinear = true
                x1 = x1 ?: node.x1
                y1 = y1 ?: node.y1
                x2 = x2 ?: node.x2
                y2 = y2 ?: node.y2
                nextHref = mergeSharedInto(shared, node)
            }

            is SvgRadialGradient -> {
                cx = cx ?: node.cx
                cy = cy ?: node.cy
                r = r ?: node.r
                fx = fx ?: node.fx
                fy = fy ?: node.fy
                fr = fr ?: node.fr
                nextHref = mergeSharedInto(shared, node)
            }

            is SvgSvg,
            is SvgG,
            is SvgDefs,
            is SvgSymbol,
            is SvgClipPath,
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
                nextHref = null
            }
        }
        first = false
        node =
            nextHref
                ?.takeIf { seen.add(it) }
                ?.let { doc.elementsById[it] }
    }

    val mergedStops = shared.stops ?: kotlinx.collections.immutable.persistentListOf()
    return if (startIsLinear) {
        GradientTemplate.Linear(x1, y1, x2, y2, shared.units, shared.gradientTransform, shared.spread, mergedStops)
    } else {
        GradientTemplate.Radial(cx, cy, r, fx, fy, fr, shared.units, shared.gradientTransform, shared.spread, mergedStops)
    }
}
