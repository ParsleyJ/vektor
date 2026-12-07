package com.parsleyj.vektor.parser.internal

import com.parsleyj.vektor.core.model.SvgNode

// Element dispatch (#266): the handler type and the single name→handler index
// `ParseContext.parseStartTag` looks up. The handler BODIES live in the
// per-family siblings — ContainerHandlers, DefinitionalHandlers,
// ReferenceHandlers, ShapeHandlers, TextHandlers, GradientPatternHandlers,
// MetadataHandlers, and the Filter*Handlers set — each taking its
// [ParseContext] explicitly and reading the current START's attributes
// through it.

/**
 * One entry in the element-dispatch table: the element [name] and the
 * [handle] that consumes the current START event from a [ParseContext]
 * and returns the produced node(s).
 *
 * Most elements yield exactly one node; `<use>`/`<image>` yield 0..1;
 * unknown/nested-`<svg>` under `RecurseChildren` may yield many.
 *
 * [handle] receives [name] as its second argument (#275): the table key
 * is the single spelling of the element name, and bodies that need it
 * (for `skipToMatchingEnd` / `record`) take it as a parameter
 * instead of re-spelling a literal that could silently drift.
 */
internal class ElementHandler(
    internal val name: String,
    internal val handle: (ctx: ParseContext, name: String) -> List<SvgNode>,
)

/**
 * Single source of truth for element dispatch — replaces the giant
 * `when (pull.name)` in the old parser.
 *
 * Gotcha: the `"svg"` key is the *nested*-`<svg>` handler (warn + fall
 * through to the unknown policy), NOT the real `parseSvg`. The document
 * root is dispatched directly from `SvgParser.parse()` via `parseSvg(ctx)`,
 * never through this table, so any in-tree `<svg>` hits the nested path —
 * exactly reproducing the old `"svg" -> { recordIssue(…); handleUnknownStart() }`
 * arm.
 *
 * Adding an element is one entry here plus one `parseX(ctx)` body.
 */
internal val elementHandlersList: List<ElementHandler> =
    listOf(
        // nested <svg>: a viewport-establishing group (issue #179).
        ElementHandler("svg") { ctx, _ -> parseNestedSvg(ctx) },
        ElementHandler("g") { ctx, _ -> listOf(parseG(ctx)) },
        ElementHandler("a") { ctx, _ -> listOf(parseAnchor(ctx)) },
        ElementHandler("switch") { ctx, _ -> listOf(parseSwitch(ctx)) },
        ElementHandler("defs") { ctx, _ -> listOf(parseDefs(ctx)) },
        ElementHandler("use") { ctx, name -> parseUse(ctx, name)?.let(::listOf) ?: emptyList() },
        ElementHandler("image") { ctx, name -> parseImage(ctx, name)?.let(::listOf) ?: emptyList() },
        ElementHandler("text") { ctx, name -> listOf(parseText(ctx, name)) },
        ElementHandler("symbol") { ctx, _ -> listOf(parseSymbol(ctx)) },
        ElementHandler("linearGradient") { ctx, _ -> listOf(parseLinearGradient(ctx)) },
        ElementHandler("radialGradient") { ctx, _ -> listOf(parseRadialGradient(ctx)) },
        ElementHandler("pattern") { ctx, _ -> listOf(parsePattern(ctx)) },
        ElementHandler("clipPath") { ctx, _ -> listOf(parseClipPath(ctx)) },
        ElementHandler("mask") { ctx, _ -> listOf(parseMask(ctx)) },
        ElementHandler("marker") { ctx, _ -> listOf(parseMarker(ctx)) },
        ElementHandler("filter") { ctx, _ -> listOf(parseFilter(ctx)) },
        ElementHandler("solidColor") { ctx, name -> listOf(parseSolidColor(ctx, name)) },
        ElementHandler("view") { ctx, name -> listOf(parseView(ctx, name)) },
        ElementHandler("path") { ctx, name -> listOf(parsePath(ctx, name)) },
        ElementHandler("circle") { ctx, name -> listOf(parseCircle(ctx, name)) },
        ElementHandler("rect") { ctx, name -> listOf(parseRect(ctx, name)) },
        ElementHandler("ellipse") { ctx, name -> listOf(parseEllipse(ctx, name)) },
        ElementHandler("line") { ctx, name -> listOf(parseLine(ctx, name)) },
        ElementHandler("polygon") { ctx, name -> listOf(parsePolygon(ctx, name)) },
        ElementHandler("polyline") { ctx, name -> listOf(parsePolyline(ctx, name)) },
        ElementHandler("title") { ctx, _ -> listOf(parseTitle(ctx)) },
        ElementHandler("desc") { ctx, _ -> listOf(parseDesc(ctx)) },
        ElementHandler("metadata") { ctx, name -> listOf(parseMetadata(ctx, name)) },
    )

/** Element-name index over [elementHandlersList], for `parseStartTag` lookup. */
internal val elementHandlers: Map<String, ElementHandler> =
    elementHandlersList.associateBy { it.name }
