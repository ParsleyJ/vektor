package com.parsleyj.vektor.core.paint

import com.parsleyj.vektor.core.IssueSink
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.SvgIssue
import com.parsleyj.vektor.core.geometry.Affine
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.model.GradientUnits
import com.parsleyj.vektor.core.model.SpreadMethod
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgGraphic
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView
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

            // <solidColor> (#225, PAI-11) IS a paint server: it resolves to a
            // single Solid paint (solid-color × solid-opacity), a degenerate
            // gradient. Mirror the single-stop gradient path: fold the composed
            // alpha (c.a × solidOpacity × composed-alpha) into the color channel
            // and substitute currentColor from the reference-site currentColor
            // argument. The three-way product preserves the color's own alpha
            // (e.g. from #rrggbbaa / rgba() / hsla()), consistent with the
            // gradient-stop path at line 161 which does base.a * stop.stopOpacity.
            is SvgSolidColor -> {
                val c = resolveColor(target.solidColor, currentColor)
                return ResolvedPaint.Solid(c.copy(a = c.a * target.solidOpacity * alpha))
            }

            is SvgFilter,
            is SvgView,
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
 * Resolve a [Color] to a [Color.Resolved], substituting [currentColor] for the
 * [Color.CurrentColor] sentinel. Used by `SvgSolidColor` resolution (issue #225)
 * to fold the reference-site `color` property into the paint, mirroring the
 * stop-color path in the gradient resolution loop.
 */
private fun resolveColor(
    color: Color,
    currentColor: Color.Resolved,
): Color.Resolved =
    when (color) {
        is Color.Resolved -> color
        Color.CurrentColor -> currentColor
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
 * Resolve a `url(#id) <fallback>` paint fallback — the `<color>` or `none` after the
 * reference ([Paint.Ref.fallback]), used when the server paints nothing
 * ([ResolvedPaint.None]). The `<paint>` fallback grammar is `<color> | none`, so only
 * [Paint.Solid] / [Paint.CurrentColor] / [Paint.None] are meaningful; a defensively
 * handled [Paint.Ref] or context paint yields no paint. [alpha] folds into the color
 * channel; [currentColor] substitutes the `currentColor` keyword.
 */
internal fun resolvePaintFallback(
    fallback: Paint,
    alpha: Float,
    currentColor: Color.Resolved,
): ResolvedPaint =
    when (fallback) {
        is Paint.Solid -> {
            val base =
                when (val c = fallback.color) {
                    is Color.Resolved -> c
                    Color.CurrentColor -> currentColor
                }
            ResolvedPaint.Solid(base.copy(a = base.a * alpha))
        }

        Paint.CurrentColor -> {
            ResolvedPaint.Solid(currentColor.copy(a = currentColor.a * alpha))
        }

        Paint.None,
        is Paint.Ref,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> {
            ResolvedPaint.None
        }
    }
