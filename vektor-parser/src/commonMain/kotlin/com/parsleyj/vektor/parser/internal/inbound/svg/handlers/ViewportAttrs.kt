package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.geometry.PreserveAspectRatio
import com.parsleyj.vektor.document.geometry.Rect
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
internal fun readViewBoxAttr(ctx: ParseContext): Rect? = ctx.readAttr(name = "viewBox", parse = ::parseSvgViewBox)

/**
 * Read the optional `viewBox` of a `<pattern>`: [readViewBoxAttr], except that a
 * negative width or height invalidates the attribute (SVG 1.1 §7.7: it is an
 * error), so it warns and stays unset, allowing `href` inheritance and
 * `patternContentUnits` to apply.
 */
internal fun readPatternViewBox(ctx: ParseContext): Rect? =
    ctx.readAttr(name = "viewBox") { raw ->
        val box = parseSvgViewBox(raw = raw)
        if (box == null || box.width < 0f || box.height < 0f) {
            null
        } else {
            box
        }
    }

/**
 * Read the `preserveAspectRatio` of the current viewport element
 * (`<svg>`/`<symbol>`/`<image>`). Routes through [ParseContext.readAttr]:
 * a malformed value warns (canonical "treating as unset" phrasing) and
 * `inherit` unsets without warning. Absent or unset values fall back to
 * [PreserveAspectRatio.DEFAULT].
 */
internal fun readPreserveAspectRatioAttr(ctx: ParseContext): PreserveAspectRatio =
    ctx.readAttr(name = "preserveAspectRatio", parse = ::parseSvgPreserveAspectRatio) ?: PreserveAspectRatio.DEFAULT
