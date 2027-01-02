package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.document.IssueSink
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthContext
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.geometry.Rect
import com.parsleyj.vektor.document.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.document.geometry.internal.domain.drawableCoordinate
import com.parsleyj.vektor.document.geometry.internal.domain.drawableSize
import com.parsleyj.vektor.document.geometry.resolve
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.model.FilterSubregion
import com.parsleyj.vektor.document.model.FilterUnits
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.paint.Color
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE

/** How far the default filter and mask regions extend past each side of the bounding box. */
internal const val DEFAULT_REGION_OUTSET: Float = 0.1f

/** Default filter and mask region width and height relative to the bounding box. */
internal const val DEFAULT_REGION_SIZE: Float = 1.2f

// Filter region and units (split from FilterProjection.kt): the
// per-filter length-resolution context plus the SVG 15.5 filter-region
// and 15.7.3 primitive-subregion resolution it feeds.

/**
 * Everything length and colour resolution inside one filter needs: the object bounding
 * box of the filtered element, the viewport that a `%` in user space measures,
 * the `primitiveUnits` mode, the filter region: `null` for the CSS filter
 * functions, which have none, and the element's `color`, for a `currentColor`
 * that no cascade settled.
 */
internal class UnitsContext(
    internal val bbox: Rect,
    internal val viewport: Rect,
    internal val primitiveUnits: FilterUnits,
    internal val region: Rect?,
    internal val currentColor: Color.Resolved,
)

/**
 * The region of [filter]: nothing it makes is drawn outside. An absent `x` or
 * `y` is −10% and an absent `width` or `height` is 120%, of [bbox] or of
 * [viewport] depending on `filterUnits` (SVG §15.5).
 */
internal fun resolveFilterRegion(
    filter: SvgFilter,
    bbox: Rect,
    viewport: Rect,
): Rect =
    when (filter.filterUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            drawableRegion(
                x = bbox.x + obbFraction(length = filter.x, default = -DEFAULT_REGION_OUTSET) * bbox.width,
                y = bbox.y + obbFraction(length = filter.y, default = -DEFAULT_REGION_OUTSET) * bbox.height,
                width = obbFraction(length = filter.width, default = DEFAULT_REGION_SIZE) * bbox.width,
                height = obbFraction(length = filter.height, default = DEFAULT_REGION_SIZE) * bbox.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            drawableRegion(
                x =
                    filter.x?.resolve(
                        ctx = LengthContext(viewportRefLength = viewport.width, fontSize = DEFAULT_FONT_SIZE),
                    )
                        ?: (viewport.x - DEFAULT_REGION_OUTSET * viewport.width),
                y =
                    filter.y?.resolve(
                        ctx = LengthContext(viewportRefLength = viewport.height, fontSize = DEFAULT_FONT_SIZE),
                    )
                        ?: (viewport.y - DEFAULT_REGION_OUTSET * viewport.height),
                width =
                    filter.width?.resolve(
                        ctx = LengthContext(viewportRefLength = viewport.width, fontSize = DEFAULT_FONT_SIZE),
                    )
                        ?: (DEFAULT_REGION_SIZE * viewport.width),
                height =
                    filter.height?.resolve(
                        ctx = LengthContext(viewportRefLength = viewport.height, fontSize = DEFAULT_FONT_SIZE),
                    )
                        ?: (DEFAULT_REGION_SIZE * viewport.height),
            )
        }
    }

/**
 * Warn when [region], of the filter or mask with the id [id], has no area although the element it is for has a
 * size: the element disappears. That is what a region in bounding box units does to a straight line.
 */
internal fun reportEmptyRegion(
    id: String,
    region: Rect,
    bbox: Rect,
    onIssue: IssueSink,
) {
    if (region.isEmpty && (bbox.width > 0f || bbox.height > 0f)) {
        onIssue.report(
            issue =
                SvgIssue(
                    severity = Severity.Warning,
                    message =
                        "the region of url(#${id.issueValue()}) has no area, so the element is not drawn; " +
                            "the element's bounding box is ${bbox.width} by ${bbox.height}",
                    source = null,
                ),
        )
    }
}

/**
 * The rect of a filter region or subregion with coordinates that can be drawn. A negative
 * size is 0: both leave nothing of the filter's output (Filter Effects 1).
 */
private fun drawableRegion(
    x: Float,
    y: Float,
    width: Float,
    height: Float,
): Rect =
    Rect(
        x = x.drawableCoordinate(),
        y = y.drawableCoordinate(),
        width = width.drawableSize(),
        height = height.drawableSize(),
    )

/**
 * An objectBoundingBox length as a bbox fraction: a `%` divides by 100,
 * any other value IS the fraction (SVG §15.5); `null` takes [default].
 */
private fun obbFraction(
    length: Length?,
    default: Float,
): Float =
    when {
        length == null -> default
        length.unit == LengthUnit.PERCENT -> length.value / PERCENT_SCALE
        else -> length.value
    }

/**
 * Resolve a primitive's authored [FilterSubregion] to a user-space rect
 * (SVG §15.7.3): components resolve in `primitiveUnits` space; unset
 * components fall back to the filter region (or to the default region around
 * [UnitsContext.bbox] when the filter has none).
 */
internal fun resolveSubregion(
    sub: FilterSubregion?,
    ctx: UnitsContext,
    inheritedDefault: Rect? = null,
): Rect? {
    sub ?: return null
    val fallback =
        inheritedDefault
            ?: ctx.region
            ?: Rect(
                x = ctx.bbox.x - DEFAULT_REGION_OUTSET * ctx.bbox.width,
                y = ctx.bbox.y - DEFAULT_REGION_OUTSET * ctx.bbox.height,
                width = DEFAULT_REGION_SIZE * ctx.bbox.width,
                height = DEFAULT_REGION_SIZE * ctx.bbox.height,
            )
    return when (ctx.primitiveUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            drawableRegion(
                x = sub.x?.let { ctx.bbox.x + obbFraction(length = it, default = 0f) * ctx.bbox.width } ?: fallback.x,
                y = sub.y?.let { ctx.bbox.y + obbFraction(length = it, default = 0f) * ctx.bbox.height } ?: fallback.y,
                width = sub.width?.let { obbFraction(length = it, default = 1f) * ctx.bbox.width } ?: fallback.width,
                height =
                    sub.height?.let {
                        obbFraction(
                            length = it,
                            default = 1f,
                        ) * ctx.bbox.height
                    } ?: fallback.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vpW = ctx.viewport.width
            val vpH = ctx.viewport.height
            drawableRegion(
                x =
                    sub.x?.resolve(ctx = LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE))
                        ?: fallback.x,
                y =
                    sub.y?.resolve(ctx = LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE))
                        ?: fallback.y,
                width =
                    sub.width?.resolve(ctx = LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE))
                        ?: fallback.width,
                height =
                    sub.height?.resolve(ctx = LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE))
                        ?: fallback.height,
            )
        }
    }
}

/**
 * Resolve ONE authored subregion component in `primitiveUnits` space
 * (feImage placement), or `null` when unauthored — the
 * caller supplies the feImage-specific default.
 */
internal fun subComponent(
    length: Length?,
    ctx: UnitsContext,
    horizontal: Boolean,
): Float? {
    length ?: return null
    return when (ctx.primitiveUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            val extent =
                if (horizontal) {
                    ctx.bbox.width
                } else {
                    ctx.bbox.height
                }
            val origin =
                if (horizontal) {
                    ctx.bbox.x
                } else {
                    ctx.bbox.y
                }
            origin + obbFraction(length = length, default = 0f) * extent
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vp =
                if (horizontal) {
                    ctx.viewport.width
                } else {
                    ctx.viewport.height
                }
            length.resolve(ctx = LengthContext(viewportRefLength = vp, fontSize = DEFAULT_FONT_SIZE))
        }
    }
}
