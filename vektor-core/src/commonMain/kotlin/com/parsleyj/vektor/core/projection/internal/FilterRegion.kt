package com.parsleyj.vektor.core.projection.internal

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthContext
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.core.geometry.resolve
import com.parsleyj.vektor.core.model.FilterSubregion
import com.parsleyj.vektor.core.model.FilterUnits
import com.parsleyj.vektor.core.model.SvgFilter

// Filter region and units (#293, split from FilterProjection.kt): the
// per-filter length-resolution context plus the SVG 15.7.2 filter-region
// and 15.7.5 primitive-subregion resolution it feeds.

/**
 * Everything length resolution inside one filter needs (the F3 region
 * wave): the subject bbox, the viewport for `%` in user space, the
 * `primitiveUnits` mode, and the resolved explicit filter region (or
 * `null` when the filter authored none — the pre-F3 heuristic outset then
 * approximates the default region, keeping all pre-F3 floors intact).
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
            Rect(
                x = bbox.x + obbFraction(filter.x, -0.1f) * bbox.width,
                y = bbox.y + obbFraction(filter.y, -0.1f) * bbox.height,
                width = obbFraction(filter.width, 1.2f) * bbox.width,
                height = obbFraction(filter.height, 1.2f) * bbox.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vpW = viewport?.width ?: bbox.width
            val vpH = viewport?.height ?: bbox.height
            Rect(
                x = filter.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: (bbox.x - 0.1f * bbox.width),
                y = filter.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: (bbox.y - 0.1f * bbox.height),
                width = filter.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: (1.2f * bbox.width),
                height = filter.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: (1.2f * bbox.height),
            )
        }
    }
}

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
        length.unit == LengthUnit.PERCENT -> length.value / 100f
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
                ctx.bbox.x - 0.1f * ctx.bbox.width,
                ctx.bbox.y - 0.1f * ctx.bbox.height,
                1.2f * ctx.bbox.width,
                1.2f * ctx.bbox.height,
            )
    return when (ctx.primitiveUnits) {
        FilterUnits.OBJECT_BOUNDING_BOX -> {
            Rect(
                x = sub.x?.let { ctx.bbox.x + obbFraction(it, 0f) * ctx.bbox.width } ?: fallback.x,
                y = sub.y?.let { ctx.bbox.y + obbFraction(it, 0f) * ctx.bbox.height } ?: fallback.y,
                width = sub.width?.let { obbFraction(it, 1f) * ctx.bbox.width } ?: fallback.width,
                height = sub.height?.let { obbFraction(it, 1f) * ctx.bbox.height } ?: fallback.height,
            )
        }

        FilterUnits.USER_SPACE_ON_USE -> {
            val vpW = ctx.viewport?.width ?: ctx.bbox.width
            val vpH = ctx.viewport?.height ?: ctx.bbox.height
            Rect(
                x = sub.x?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: fallback.x,
                y = sub.y?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: fallback.y,
                width = sub.width?.resolve(LengthContext(viewportRefLength = vpW, fontSize = 16f)) ?: fallback.width,
                height = sub.height?.resolve(LengthContext(viewportRefLength = vpH, fontSize = 16f)) ?: fallback.height,
            )
        }
    }
}

/**
 * Resolve ONE authored subregion component in `primitiveUnits` space
 * (feImage placement, issue #214), or `null` when unauthored — the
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
            length.resolve(LengthContext(viewportRefLength = vp ?: 0f, fontSize = 16f))
        }
    }
}
