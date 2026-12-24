package com.parsleyj.vektor.core.projection.internal.domain

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.internal.domain.PERCENT_SCALE
import com.parsleyj.vektor.core.geometry.internal.domain.drawableCoordinate
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.paint.internal.domain.DEFAULT_FONT_SIZE

/** How far the default filter and mask regions extend past each side of the bounding box. */
internal const val DEFAULT_REGION_OUTSET: Float = 0.1f

/** Default filter and mask region width and height relative to the bounding box. */
internal const val DEFAULT_REGION_SIZE: Float = 1.2f

// Filter region and units (split from FilterProjection.kt): the
// per-filter length-resolution context plus the SVG 15.7.2 filter-region
// and 15.7.5 primitive-subregion resolution it feeds.

/**
 * Everything length resolution inside one filter needs: the subject bbox, the
 * viewport for `%` in user space, the `primitiveUnits` mode, and the
 * resolved explicit filter region (or `null` when the filter authored
 * none — the heuristic outset then
 * approximates the default region).
 */
internal class UnitsContext(
    internal val bbox: Rect,
    internal val viewport: Rect?,
    internal val primitiveUnits: FilterUnits,
    internal val region: Rect?,
)

/**
 * Resolve the explicit filter region of [filter] against [bbox] /
 * [viewport], or `null` when none of `x`/`y`/`width`/`height` are
 * authored. Unset components resolve to the −10%/120% spec defaults in
 * the declared `filterUnits` space (SVG §15.7.2).
 */
internal fun resolveFilterRegion(
    filter: SvgFilter,
    bbox: Rect,
    viewport: Rect?,
): Rect? {
    if (filter.x == null && filter.y == null && filter.width == null && filter.height == null) {
        return null
    }
    return when (filter.filterUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            drawableRegion(
                x = bbox.x + obbFraction(filter.x, -DEFAULT_REGION_OUTSET) * bbox.width,
                y = bbox.y + obbFraction(filter.y, -DEFAULT_REGION_OUTSET) * bbox.height,
                width = obbFraction(filter.width, DEFAULT_REGION_SIZE) * bbox.width,
                height = obbFraction(filter.height, DEFAULT_REGION_SIZE) * bbox.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vpW = viewport?.width ?: bbox.width
            val vpH = viewport?.height ?: bbox.height
            drawableRegion(
                x =
                    filter.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE))
                        ?: (bbox.x - DEFAULT_REGION_OUTSET * bbox.width),
                y =
                    filter.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE))
                        ?: (bbox.y - DEFAULT_REGION_OUTSET * bbox.height),
                width =
                    filter.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE))
                        ?: (DEFAULT_REGION_SIZE * bbox.width),
                height =
                    filter.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE))
                        ?: (DEFAULT_REGION_SIZE * bbox.height),
            )
        }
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
        width = width.drawableCoordinate().coerceAtLeast(0f),
        height = height.drawableCoordinate().coerceAtLeast(0f),
    )

/**
 * An objectBoundingBox length as a bbox fraction: a `%` divides by 100,
 * any other value IS the fraction (SVG §15.7.2); `null` takes [default].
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
 * (SVG §15.7.5): components resolve in `primitiveUnits` space; unset
 * components fall back to the filter region (or the default-region
 * approximation of [UnitsContext.bbox] when no explicit region exists).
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
                ctx.bbox.x - DEFAULT_REGION_OUTSET * ctx.bbox.width,
                ctx.bbox.y - DEFAULT_REGION_OUTSET * ctx.bbox.height,
                DEFAULT_REGION_SIZE * ctx.bbox.width,
                DEFAULT_REGION_SIZE * ctx.bbox.height,
            )
    return when (ctx.primitiveUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            drawableRegion(
                x = sub.x?.let { ctx.bbox.x + obbFraction(it, 0f) * ctx.bbox.width } ?: fallback.x,
                y = sub.y?.let { ctx.bbox.y + obbFraction(it, 0f) * ctx.bbox.height } ?: fallback.y,
                width = sub.width?.let { obbFraction(it, 1f) * ctx.bbox.width } ?: fallback.width,
                height = sub.height?.let { obbFraction(it, 1f) * ctx.bbox.height } ?: fallback.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vpW = ctx.viewport?.width ?: ctx.bbox.width
            val vpH = ctx.viewport?.height ?: ctx.bbox.height
            drawableRegion(
                x = sub.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE)) ?: fallback.x,
                y = sub.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE)) ?: fallback.y,
                width = sub.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = DEFAULT_FONT_SIZE)) ?: fallback.width,
                height = sub.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = DEFAULT_FONT_SIZE)) ?: fallback.height,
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
            origin + obbFraction(length, 0f) * extent
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vp =
                if (horizontal) {
                    ctx.viewport?.width
                } else {
                    ctx.viewport?.height
                }
            length.resolve(LengthContext(viewportRefLength = vp ?: 0f, fontSize = DEFAULT_FONT_SIZE))
        }
    }
}
