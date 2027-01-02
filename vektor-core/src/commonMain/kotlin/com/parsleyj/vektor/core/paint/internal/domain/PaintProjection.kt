package com.parsleyj.vektor.core.paint.internal.domain

import com.parsleyj.vektor.document.InternalVektorApi
import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Affine
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.Size
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.GradientUnits
import com.parsleyj.vektor.document.model.SpreadMethod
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
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.document.paint.ColorInterpolation
import com.parsleyj.vektor.document.paint.Paint
import com.parsleyj.vektor.scene.paint.ResolvedPaint
import com.parsleyj.vektor.scene.paint.ResolvedStop
import com.parsleyj.vektor.scene.paint.ResolvedStroke
import com.parsleyj.vektor.core.projection.internal.domain.ReferenceResolution
import com.parsleyj.vektor.core.projection.internal.domain.ViewportLookup
import com.parsleyj.vektor.core.projection.internal.domain.ViewportMemo
import com.parsleyj.vektor.core.projection.internal.domain.viewportAround
import com.parsleyj.vektor.document.style.ResolvedStyle
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.document.style.VectorEffect
import com.parsleyj.vektor.document.style.internal.domain.SvgInitialValues
import com.parsleyj.vektor.document.style.internal.domain.resolved
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.math.abs
import kotlin.math.sqrt

/** (1/4096)³: up to this determinant Skia finds no inverse for a map that rotates or skews. */
private const val MIN_ROTATED_DETERMINANT: Double = 1.0 / (1L shl 36)

/**
 * **The one owner of paint resolution**: everything that turns an
 * authored [Paint] into a renderer-ready [ResolvedPaint] lives here or under
 * this file's file-private helpers.
 *
 * The seam projection code uses is this object, and its single paint-resolution
 * primitive is [projectPaint] — [projectFill] and [projectStroke] are the
 * style-driven façades over it (they only pick which [Paint] and which composed
 * alpha to feed in). Paint-server lookup (`url(#id)` → gradient / pattern /
 * `<solidColor>`) and the `<paint>` fallback grammar are file-private below;
 * they are unreachable except through [projectPaint], so there is exactly one
 * documented way in.
 *
 * Beneath the owner sit the per-server-type lowerings it calls — the gradient
 * `href` chain merge plus linear/radial geometry (`GradientResolution.kt`)
 * and the pattern tile pipeline (`PatternResolution.kt` →
 * `BasicShapesProjectGeometry.projectTile`). Those are steps of this pipeline, not entry points:
 * reach them through [projectPaint].
 *
 * A stateless collaborator of `BasicShapesProjectGeometry` (the projection-stage
 * contract owner) that depends only on the [SvgDocument] (for paint-server id
 * lookups) and the [IssueSink] — never on the slot gate.
 */
@InternalVektorApi
public object PaintProjection {
    /**
     * Returns the [ResolvedPaint] for this element's fill.
     *
     * Falls back to [Style.INITIAL] when `style.fill` is null (cascade
     * not yet applied). [Paint.None] maps to [ResolvedPaint.None].
     * [Paint.Solid] and [Paint.Ref] carry the composed fill alpha
     * ([resolvedFillAlpha]) premultiplied into [Color.Resolved.a] or
     * [ResolvedPaint.Ref.alpha] respectively. [Paint.CurrentColor] — and a
     * [Color.CurrentColor] inside a [Paint.Solid] — resolve HERE, against
     * the element's own cascaded `color` ([projectColorForCurrentColor],
     * INITIAL black when unset): the cascade keeps the keyword so that an
     * inherited `currentColor` takes the color of the element that paints.
     */
    internal fun projectFill(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
        viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
    ): ResolvedPaint {
        val resolved = style.resolved()
        return projectPaint(
            paint = resolved.fill,
            currentColor = projectColorForCurrentColor(resolved = resolved),
            alpha = resolvedFillAlpha(resolved = resolved),
            bounds = bounds,
            references =
                ReferenceResolution(
                    doc = doc,
                    visited = visited,
                    onIssue = onIssue,
                    viewportMemo = viewportMemo,
                ),
        )
    }

    /**
     * Returns the [ResolvedStroke] for this element, or `null` when the
     * element is not stroked.
     *
     * Returns `null` when stroke width is `<= 0` or the stroke paint
     * resolves to [Paint.None]. Otherwise returns a [ResolvedStroke]
     * whose paint carries the composed stroke alpha ([resolvedStrokeAlpha])
     * premultiplied in, and whose [ResolvedStroke.dashArray] is normalized
     * per the [ResolvedStroke] contract (odd list doubled; any negative
     * element, all-zero list or a list too long to add up → empty, meaning
     * solid stroke).
     *
     * When [VectorEffect.NonScalingStroke] is active, the resolved
     * [ResolvedStroke.width] is divided by the accumulated CTM uniform
     * scale factor (`√|det(parentCtm)|`) so that the renderer's CTM
     * re-scales it back to the authored device-pixel width. This is a
     * UNIFORM-SCALE approximation: non-uniform scale (scaleX ≠ scaleY)
     * uses `√(|det|)` as the single representative scale factor, which
     * is exact for the common `scale(k)` case and a geometric mean for
     * non-uniform scales.
     *
     * @param parentCtm accumulated CTM at this node's parent (the product
     *   of all ancestor transforms). Used only for
     *   [VectorEffect.NonScalingStroke] width adjustment; identity leaves
     *   width unchanged.
     */
    internal fun projectStroke(
        style: Style,
        doc: SvgDocument,
        bounds: Rect,
        onIssue: IssueSink,
        visited: Set<String>,
        parentCtm: Affine = Affine.identity(),
        viewportMemo: ViewportLookup = ViewportMemo(doc = doc),
    ): ResolvedStroke? {
        val resolved = style.resolved()
        val strokePaint = resolved.stroke
        when (strokePaint) {
            // Un-substituted context paints have no referencing context here —
            // the SVG 2 fallback is no paint, same as `none`.
            Paint.None,
            Paint.ContextFill,
            Paint.ContextStroke,
            -> return null

            is Paint.Solid,
            is Paint.Ref,
            Paint.CurrentColor,
            -> Unit
        }
        val width = resolved.strokeWidth
        if (width <= 0f) {
            return null
        }
        val alpha = resolvedStrokeAlpha(resolved = resolved)
        val resolvedPaint =
            projectPaint(
                paint = strokePaint,
                currentColor = projectColorForCurrentColor(resolved = resolved),
                alpha = alpha,
                bounds = bounds,
                references =
                    ReferenceResolution(
                        doc = doc,
                        visited = visited,
                        onIssue = onIssue,
                        viewportMemo = viewportMemo,
                    ),
            )
        // A stroke whose paint reference resolves to nothing paints
        // nothing — same as Paint.None.
        if (resolvedPaint == ResolvedPaint.None) {
            return null
        }
        val rawDash = resolved.strokeDashArray
        // Odd-length → doubled (SVG spec); then any negative → empty; all-zero → empty.
        val evenDash =
            if (rawDash.size % 2 == 1) {
                (rawDash + rawDash).toPersistentList()
            } else {
                rawDash
            }
        val normalizedDash =
            when {
                evenDash.any { it < 0f } -> persistentListOf()

                evenDash.isNotEmpty() && evenDash.all { it == 0f } -> persistentListOf()

                // Not isFinite(): a Float is a double in JavaScript, where this sum does not overflow.
                evenDash.sum() > Float.MAX_VALUE -> persistentListOf()

                else -> evenDash
            }
        val effectiveWidth =
            nonScalingStrokeWidth(vectorEffect = resolved.vectorEffect, width = width, parentCtm = parentCtm)
        return ResolvedStroke(
            paint = resolvedPaint,
            width = effectiveWidth,
            lineCap = resolved.strokeLineCap,
            lineJoin = resolved.strokeLineJoin,
            miterLimit = resolved.strokeMiterLimit,
            dashArray = normalizedDash,
            dashOffset = resolved.strokeDashOffset,
        )
    }

    /**
     * **The single paint-resolution entry point.** Resolves a [Paint] to a
     * [ResolvedPaint], folding [alpha] into the color channel or onto the
     * gradient/pattern alpha.
     *
     * - [Paint.None] and the un-substituted context paints ([Paint.ContextFill],
     *   [Paint.ContextStroke] — no referencing shadow tree reached this element)
     *   paint nothing. Marker and `<use>` expansion substitute the
     *   context paints BEFORE paint resolution in the supported cases.
     * - [Paint.Solid] / [Paint.CurrentColor] fold [alpha] into the color.
     * - [Paint.Ref] goes through the file-private paint-server lookup below
     *   (gradient / pattern / `<solidColor>`), and when that paints nothing
     *   falls back to the `<color>`/`none` after `url(...)`.
     *
     * [currentColor] resolves the [Color.CurrentColor] sentinel at the reference
     * site; style-driven callers derive it via [projectColorForCurrentColor],
     * while document-level paints with no element style (root `viewport-fill`)
     * pass [SvgInitialValues.COLOR]. [bounds] is the reference bbox for
     * objectBoundingBox units (the viewport rectangle for `viewport-fill`),
     * and [ReferenceResolution.visited] is the paint-reference cycle guard threaded through nested
     * pattern tiles.
     */
    @InternalVektorApi
    public fun projectPaint(
        paint: Paint,
        currentColor: Color.Resolved,
        alpha: Float,
        bounds: Rect,
        references: ReferenceResolution,
    ): ResolvedPaint =
        when (paint) {
            Paint.None -> {
                ResolvedPaint.None
            }

            is Paint.Solid -> {
                val base: Color.Resolved =
                    when (val c = paint.color) {
                        is Color.Resolved -> c
                        Color.CurrentColor -> currentColor
                    }
                ResolvedPaint.Solid(color = base.copy(a = base.a * alpha))
            }

            is Paint.Ref -> {
                val server =
                    resolvePaintServer(
                        doc = references.doc,
                        refId = paint.id,
                        bounds = bounds,
                        alpha = alpha,
                        currentColor = currentColor,
                        onIssue = references.onIssue,
                        visited = references.visited,
                        viewportMemo = references.viewportMemo,
                    )
                // SVG <paint> fallback: when the referenced server paints nothing
                // (missing id, non-invertible transform, no stops, …), fall back to
                // the `<color>`/`none` after `url(...)`.
                val fallback = paint.fallback
                if (server == ResolvedPaint.None && fallback != null) {
                    resolvePaintFallback(fallback = fallback, alpha = alpha, currentColor = currentColor)
                } else {
                    server
                }
            }

            Paint.CurrentColor -> {
                ResolvedPaint.Solid(color = currentColor.copy(a = currentColor.a * alpha))
            }

            Paint.ContextFill,
            Paint.ContextStroke,
            -> {
                ResolvedPaint.None
            }
        }

    /** Multiply [factor] into [paint]'s alpha channel; no-op for `>= 1`. */
    internal fun scaleAlpha(
        paint: ResolvedPaint,
        factor: Float,
    ): ResolvedPaint =
        when {
            factor >= 1f -> {
                paint
            }

            else -> {
                when (paint) {
                    ResolvedPaint.None -> paint
                    is ResolvedPaint.Solid -> ResolvedPaint.Solid(color = paint.color.copy(a = paint.color.a * factor))
                    is ResolvedPaint.Linear -> paint.copy(alpha = paint.alpha * factor)
                    is ResolvedPaint.Radial -> paint.copy(alpha = paint.alpha * factor)
                    is ResolvedPaint.Pattern -> paint.copy(alpha = paint.alpha * factor)
                }
            }
        }

    /** Multiply [factor] into [stroke]'s paint alpha; no-op for `>= 1`. */
    internal fun scaleAlpha(
        stroke: ResolvedStroke,
        factor: Float,
    ): ResolvedStroke =
        if (factor >= 1f) {
            stroke
        } else {
            stroke.copy(paint = scaleAlpha(paint = stroke.paint, factor = factor))
        }

    /**
     * Resolve [Paint.CurrentColor] / [Color.CurrentColor] sentinels encountered
     * during projection. For `fill`/`stroke` this is the NORMAL path — the
     * cascade keeps the keyword so it resolves on the element that paints;
     * for definition-site content (gradient stops, filter primitives) the
     * cascade has already settled it. Reads the [ResolvedStyle.color] view,
     * which is already defaulted to INITIAL black when unset; a still-`CurrentColor`
     * sentinel collapses to the same black.
     *
     * The single owner of this sentinel-resolution rule; [TextFlattening] reuses
     * it for text-fill resolution rather than duplicating the logic.
     */
    internal fun projectColorForCurrentColor(resolved: ResolvedStyle): Color.Resolved =
        when (val c = resolved.color) {
            is Color.Resolved -> c
            Color.CurrentColor -> SvgInitialValues.COLOR
        }

    /**
     * Fill paint alpha: `fill-opacity` only (defaults to 1 when unset).
     * Element `opacity` is deliberately excluded — the caller folds it
     * in afterwards, or routes it to [com.parsleyj.vektor.scene.projection.PathLike.opacity]
     * per the hybrid rule.
     */
    private fun resolvedFillAlpha(resolved: ResolvedStyle): Float = resolved.fillOpacity

    /**
     * Stroke paint alpha: `stroke-opacity` only (defaults to 1 when
     * unset). Element `opacity` is handled by the caller, same as for fill.
     */
    private fun resolvedStrokeAlpha(resolved: ResolvedStyle): Float = resolved.strokeOpacity
}

/**
 * Adjust the authored [width] for `non-scaling-stroke`.
 *
 * When [vectorEffect] is [VectorEffect.NonScalingStroke], divides [width] by the
 * uniform scale factor of [parentCtm] (`√|det|`). The renderer re-scales the width
 * by the same CTM so the stroke appears at the authored device-pixel width.
 *
 * **Uniform-scale approximation:** `√(|a·d − b·c|)` is exact for uniform
 * `scale(k)` transforms (the SVG `non-scaling-stroke` common case) and gives
 * the geometric mean for non-uniform scales (`scaleX ≠ scaleY`). This is the
 * documented approximation; anisotropic scale may produce a slight inaccuracy.
 *
 * A zero or near-zero scale (degenerate CTM) keeps [width] unchanged to avoid
 * division by zero.
 *
 * [VectorEffect.None] → [width] unchanged.
 *
 * A file-level `private fun` per house rules; no mutable closed-over state.
 */
private fun nonScalingStrokeWidth(
    vectorEffect: VectorEffect,
    width: Float,
    parentCtm: Affine,
): Float =
    when (vectorEffect) {
        VectorEffect.None -> {
            width
        }

        VectorEffect.NonScalingStroke -> {
            val det = parentCtm.a * parentCtm.d - parentCtm.b * parentCtm.c
            val scale = sqrt(x = abs(x = det))
            if (scale <= 0f) {
                width
            } else {
                width / scale
            }
        }
    }

// =============================================================================
// Paint-server lookup and the <paint> fallback grammar — file-private helpers
// of [PaintProjection] (folded in from the former
// paint/PaintResolution.kt). The only way to reach them is
// [PaintProjection.projectPaint].
// =============================================================================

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
 * - USER_SPACE_ON_USE: percentages resolve against the viewport around
 *   the gradient ([viewportAround]), else [bounds]: width for
 *   x-coordinates, height for y, and the normalized diagonal
 *   `√((w²+h²)/2)` for radii.
 *
 * The gradient named by [refId] also says in which colour space its stops
 * mix (`color-interpolation`); one it takes attributes from has no say in it.
 *
 * Spec degeneracies (all reported through [onIssue] only when they
 * are author errors):
 * - zero stops → [ResolvedPaint.None];
 * - one stop → [ResolvedPaint.Solid] of that stop;
 * - zero-length linear vector, zero radius, or a focal circle equal
 *   to the end circle → Solid of the LAST stop;
 * - negative radius → None + Warning (author error);
 * - gradient transform without a usable inverse → None + Warning (no
 *   shader backend can consume such a local matrix);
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
private fun resolvePaintServer(
    doc: SvgDocument,
    refId: String,
    bounds: Rect,
    alpha: Float,
    currentColor: Color.Resolved,
    onIssue: IssueSink,
    visited: Set<String>,
    viewportMemo: ViewportLookup,
): ResolvedPaint {
    // Cycle guard: a paint reference that re-enters an id already on the
    // current resolution chain (a self-reference, or an #a↔#b loop) paints
    // nothing. The [visited] set is the recursion bound (finite #ids).
    if (refId in visited) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "cyclic paint reference url(#${refId.issueValue()}); painting nothing",
                    source = null,
                ),
        )
        return ResolvedPaint.None
    }
    var interpolation: ColorInterpolation? = null
    var viewport: Size? = null
    val template =
        when (val target = doc.nodeById(svgId = refId)) {
            // Branch on the SvgGradient marker: both gradient leaves
            // (linear, radial) take the same merge-chain path.
            is SvgGradient -> {
                interpolation = target.colorInterpolation
                viewport = viewportMemo.around(nodeId = target.nodeId)
                mergeChain(doc = doc, start = target)
            }

            // A <pattern> resolves through the pattern path (Step 3), with [refId]
            // added to the cycle guard before the tile is projected.
            is SvgPattern -> {
                return resolvePattern(
                    doc = doc,
                    target = target,
                    bounds = bounds,
                    alpha = alpha,
                    onIssue = onIssue,
                    visited =
                        visited + refId,
                    viewportMemo = viewportMemo,
                )
            }

            null -> {
                onIssue.report(
                    issue =
                        SvgIssue(
                            severity = Severity.Warning,
                            message = "unresolved paint reference url(#${refId.issueValue()}); painting nothing",
                            source = null,
                        ),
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
                return unsupportedPaintTarget(refId = refId, onIssue = onIssue)
            }

            // <solidColor> IS a paint server: it resolves to a
            // single Solid paint (solid-color × solid-opacity), a degenerate
            // gradient. Mirror the single-stop gradient path: fold the composed
            // alpha (c.a × solidOpacity × composed-alpha) into the color channel
            // and substitute currentColor from the reference-site currentColor
            // argument. The three-way product preserves the color's own alpha
            // (e.g. from #rrggbbaa / rgba() / hsla()), consistent with the
            // gradient-stop path below which does base.a * stop.stopOpacity.
            is SvgSolidColor -> {
                val c = resolveColor(color = target.solidColor, currentColor = currentColor)
                return ResolvedPaint.Solid(color = c.copy(a = c.a * target.solidOpacity * alpha))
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
                return unsupportedPaintTarget(refId = refId, onIssue = onIssue)
            }
        }
    val stops = template.stops
    if (stops.isEmpty()) {
        return ResolvedPaint.None
    }
    val resolvedStops =
        stops.map { stop ->
            val base =
                when (val c = stop.stopColor) {
                    is Color.Resolved -> c
                    Color.CurrentColor -> currentColor
                }
            ResolvedStop(offset = stop.offset, color = base.copy(a = base.a * stop.stopOpacity))
        }
    if (resolvedStops.size == 1) {
        return gradientSolid(stop = resolvedStops.single(), alpha = alpha)
    }

    val units = template.units ?: GradientUnits.OBJECT_BOUNDING_BOX
    val boundingBox =
        when (units) {
            GradientUnits.OBJECT_BOUNDING_BOX -> bounds
            GradientUnits.USER_SPACE_ON_USE -> null
        }
    val unitsCtm =
        boundingBox?.let { Affine.translate(tx = it.x, ty = it.y) * Affine.scale(sx = it.width, sy = it.height) }
            ?: Affine.identity()
    val transform = unitsCtm * (template.gradientTransform ?: Affine.identity())
    if (!isDrawable(map = transform)) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message = "url(#${refId.issueValue()}) has a gradient transform without a usable inverse; painting nothing",
                    source = null,
                ),
        )
        return ResolvedPaint.None
    }
    val reference = viewport ?: Size(width = bounds.width, height = bounds.height)
    val ctx =
        GradientResolveContext(
            resolvedStops =
                when (interpolation ?: SvgInitialValues.COLOR_INTERPOLATION) {
                    ColorInterpolation.SRGB -> resolvedStops
                    ColorInterpolation.LINEAR_RGB -> linearLightStops(stops = resolvedStops)
                },
            units = units,
            transform = transform,
            spread = template.spread ?: SpreadMethod.PAD,
            alpha = alpha,
            boundingBox = boundingBox,
            refW = reference.width,
            refH = reference.height,
            refDiag = sqrt(x = (reference.width * reference.width + reference.height * reference.height) / 2f),
            refId = refId,
            onIssue = onIssue,
        )

    return when (template) {
        is GradientTemplate.Linear -> template.resolveLinear(ctx = ctx)
        is GradientTemplate.Radial -> template.resolveRadial(ctx = ctx)
    }
}

/** [entry] with the 32 bits that a graphics library gets; a Float on JS has more. */
private fun asDrawn(entry: Float): Double = Float.fromBits(bits = entry.toRawBits()).toDouble()

/**
 * Whether a gradient can be drawn through [map]: it has an inverse and both fit in Floats.
 * With a rotation or a skew the determinant must also be above [MIN_ROTATED_DETERMINANT].
 */
private fun isDrawable(map: Affine): Boolean {
    val a = asDrawn(entry = map.a)
    val b = asDrawn(entry = map.b)
    val c = asDrawn(entry = map.c)
    val d = asDrawn(entry = map.d)
    val e = asDrawn(entry = map.e)
    val f = asDrawn(entry = map.f)
    val determinant = a * d - b * c
    val minimum =
        if (b == 0.0 && c == 0.0) {
            0.0
        } else {
            MIN_ROTATED_DETERMINANT
        }
    return abs(x = determinant) > minimum &&
        fitsFloat(
            a,
            b,
            c,
            d,
            e,
            f,
            d / determinant,
            b / determinant,
            c / determinant,
            a / determinant,
            (c * f - d * e) / determinant,
            (b * e - a * f) / determinant,
        )
}

private fun fitsFloat(vararg values: Double): Boolean = values.all { abs(x = it) <= Float.MAX_VALUE }

/**
 * Resolve a [Color] to a [Color.Resolved], substituting [currentColor] for the
 * [Color.CurrentColor] sentinel. Used for `SvgSolidColor` and filter primitives,
 * mirroring the stop-color path in the gradient resolution loop, and by the cascade.
 */
internal fun resolveColor(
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
        issue =
            SvgIssue(
                severity = Severity.Warning,
                message = "url(#${refId.issueValue()}) does not reference a supported paint server; painting nothing",
                source = null,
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
private fun resolvePaintFallback(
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
            ResolvedPaint.Solid(color = base.copy(a = base.a * alpha))
        }

        Paint.CurrentColor -> {
            ResolvedPaint.Solid(color = currentColor.copy(a = currentColor.a * alpha))
        }

        Paint.None,
        is Paint.Ref,
        Paint.ContextFill,
        Paint.ContextStroke,
        -> {
            ResolvedPaint.None
        }
    }
