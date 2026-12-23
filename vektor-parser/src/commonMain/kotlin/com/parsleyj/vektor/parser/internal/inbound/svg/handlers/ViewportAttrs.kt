package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.core.geometry.PreserveAspectRatio
import com.parsleyj.vektor.core.geometry.Rect
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgPreserveAspectRatio
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgViewBox

// Shared viewport attribute readers (split from ElementHandlers.kt):
// the `viewBox` / `preserveAspectRatio` pair, read identically by every
// viewport-establishing or viewport-fitted element (`<svg>`, `<symbol>`,
// `<marker>`, `<view>`, `<image>`) across the handler-family files.

/**
 * Read the optional `viewBox` of the current viewport element
 * (`<svg>`/`<symbol>`). Routes through [ParseContext.readAttr]: a
 * malformed value warns (canonical "treating as unset" phrasing) and
 * `inherit` unsets without warning, so the element falls back to no
 * explicit view box.
 */
internal fun readViewBoxAttr(ctx: ParseContext): Rect? = ctx.readAttr("viewBox", ::parseSvgViewBox)

/**
 * Read the `preserveAspectRatio` of the current viewport element
 * (`<svg>`/`<symbol>`/`<image>`). Routes through [ParseContext.readAttr]:
 * a malformed value warns (canonical "treating as unset" phrasing) and
 * `inherit` unsets without warning. Absent or unset values fall back to
 * [PreserveAspectRatio.DEFAULT].
 */
internal fun readPreserveAspectRatioAttr(ctx: ParseContext): PreserveAspectRatio =
    ctx.readAttr("preserveAspectRatio", ::parseSvgPreserveAspectRatio) ?: PreserveAspectRatio.DEFAULT
