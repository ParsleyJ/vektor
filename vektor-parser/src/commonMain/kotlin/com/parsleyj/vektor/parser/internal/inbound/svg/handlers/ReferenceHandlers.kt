package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FRAGMENT_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis

// Reference handlers (split from ElementHandlers.kt): the leaves that
// point at something else — `<use>` (a document fragment) and `<image>` (an
// external asset). Both are dropped with a warning when the href is missing.

/**
 * Parse `<use>`. A use without any `href`/`xlink:href` cannot
 * reference anything — it is dropped with a warning. The leading
 * `#` of a local reference is stripped; a non-local href is kept
 * verbatim and will warn as unresolved at expansion time.
 *
 * [name] is the element name the dispatch table matched on, used for the
 * end-tag skip and the match key without re-spelling the literal here.
 */
internal fun parseUse(
    ctx: ParseContext,
    name: String,
): SvgUse? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readCoordAttr("x", ViewportAxis.HORIZONTAL) ?: 0f
    val y = ctx.readCoordAttr("y", ViewportAxis.VERTICAL) ?: 0f
    val width = ctx.readCoordAttr("width", ViewportAxis.HORIZONTAL)
    val height = ctx.readCoordAttr("height", ViewportAxis.VERTICAL)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    if (rawHref == null) {
        ctx.recordIssue(
            Severity.Warning,
            "<use> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    val node =
        Build.use(
            href = rawHref.removePrefix(FRAGMENT_PREFIX),
            x = x,
            y = y,
            width = width,
            height = height,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(node.nodeId, name, common)
    return node
}

/**
 * Parse `<image>`. The href stays an [ImageRef.Unresolved] —
 * resolution is the separate [loadAssets] pass. An image without
 * any `href`/`xlink:href` references nothing and is dropped with a
 * warning. Missing `width`/`height` stay null (SVG2 `auto`: the
 * intrinsic size of the resolved image).
 *
 * [name] is the element name the dispatch table matched on, used for the
 * end-tag skip and the match key without re-spelling the literal here.
 */
internal fun parseImage(
    ctx: ParseContext,
    name: String,
): SvgImage? {
    val rawHref = ctx.readHrefAttr()
    val x = ctx.readCoordAttr("x", ViewportAxis.HORIZONTAL) ?: 0f
    val y = ctx.readCoordAttr("y", ViewportAxis.VERTICAL) ?: 0f
    val width = ctx.readCoordAttr("width", ViewportAxis.HORIZONTAL)
    val height = ctx.readCoordAttr("height", ViewportAxis.VERTICAL)
    val preserveAspectRatio = readPreserveAspectRatioAttr(ctx)
    val common = ctx.readCommonStylable()
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(name)
    }
    if (rawHref == null) {
        ctx.recordIssue(
            Severity.Warning,
            "<image> without href; element dropped",
            source = ctx.currentLoc(),
        )
        return null
    }
    val node =
        Build.image(
            href = ImageRef.Unresolved(rawHref),
            x = x,
            y = y,
            width = width,
            height = height,
            preserveAspectRatio = preserveAspectRatio,
            style = common.style,
            transform = common.transform,
            id = common.id,
        )
    ctx.record(node.nodeId, name, common)
    return node
}
