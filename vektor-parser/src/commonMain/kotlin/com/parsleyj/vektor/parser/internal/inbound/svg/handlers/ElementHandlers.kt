package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.model.SvgNode

// Element dispatch: the handler type and the single name→handler index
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
 * [handle] receives [name] as its second argument: the table key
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
        // nested <svg>: a viewport-establishing group.
        ElementHandler(name = "svg") { ctx, _ -> parseNestedSvg(ctx = ctx) },
        ElementHandler(name = "g") { ctx, _ -> listOf(element = parseG(ctx = ctx)) },
        ElementHandler(name = "a") { ctx, _ -> listOf(element = parseAnchor(ctx = ctx)) },
        ElementHandler(name = "switch") { ctx, _ -> listOf(element = parseSwitch(ctx = ctx)) },
        ElementHandler(name = "defs") { ctx, _ -> listOf(element = parseDefs(ctx = ctx)) },
        ElementHandler(name = "use") { ctx, name ->
            parseUse(ctx = ctx, name = name)?.let(block = ::listOf)
                ?: emptyList()
        },
        ElementHandler(name = "image") { ctx, name ->
            parseImage(ctx = ctx, name = name)?.let(block = ::listOf)
                ?: emptyList()
        },
        ElementHandler(name = "text") { ctx, name -> listOf(element = parseText(ctx = ctx, name = name)) },
        ElementHandler(name = "symbol") { ctx, _ -> listOf(element = parseSymbol(ctx = ctx)) },
        ElementHandler(name = "linearGradient") { ctx, _ -> listOf(element = parseLinearGradient(ctx = ctx)) },
        ElementHandler(name = "radialGradient") { ctx, _ -> listOf(element = parseRadialGradient(ctx = ctx)) },
        ElementHandler(name = "pattern") { ctx, _ -> listOf(element = parsePattern(ctx = ctx)) },
        ElementHandler(name = "clipPath") { ctx, _ -> listOf(element = parseClipPath(ctx = ctx)) },
        ElementHandler(name = "mask") { ctx, _ -> listOf(element = parseMask(ctx = ctx)) },
        ElementHandler(name = "marker") { ctx, _ -> listOf(element = parseMarker(ctx = ctx)) },
        ElementHandler(name = "filter") { ctx, _ -> listOf(element = parseFilter(ctx = ctx)) },
        ElementHandler(name = "solidColor") { ctx, name -> listOf(element = parseSolidColor(ctx = ctx, name = name)) },
        ElementHandler(name = "view") { ctx, name -> listOf(element = parseView(ctx = ctx, name = name)) },
        ElementHandler(name = "path") { ctx, name -> listOf(element = parsePath(ctx = ctx, name = name)) },
        ElementHandler(name = "circle") { ctx, name -> listOf(element = parseCircle(ctx = ctx, name = name)) },
        ElementHandler(name = "rect") { ctx, name -> listOf(element = parseRect(ctx = ctx, name = name)) },
        ElementHandler(name = "ellipse") { ctx, name -> listOf(element = parseEllipse(ctx = ctx, name = name)) },
        ElementHandler(name = "line") { ctx, name -> listOf(element = parseLine(ctx = ctx, name = name)) },
        ElementHandler(name = "polygon") { ctx, name -> listOf(element = parsePolygon(ctx = ctx, name = name)) },
        ElementHandler(name = "polyline") { ctx, name -> listOf(element = parsePolyline(ctx = ctx, name = name)) },
        ElementHandler(name = "title") { ctx, _ -> listOf(element = parseTitle(ctx = ctx)) },
        ElementHandler(name = "desc") { ctx, _ -> listOf(element = parseDesc(ctx = ctx)) },
        ElementHandler(name = "metadata") { ctx, name -> listOf(element = parseMetadata(ctx = ctx, name = name)) },
    )

/** Element-name index over [elementHandlersList], for `parseStartTag` lookup. */
internal val elementHandlers: Map<String, ElementHandler> =
    elementHandlersList.associateBy { it.name }
