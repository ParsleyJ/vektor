package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.document.Severity
import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FRAGMENT_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.ViewportAxis
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.issueName
import com.parsleyj.vektor.parser.internal.inbound.svg.readDataAttributes
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

private const val TSPAN_ELEMENT = "tspan"
private const val TREF_ELEMENT = "tref"
private const val TEXT_PATH_ELEMENT = "textPath"
internal const val ANCHOR_ELEMENT: String = "a"

// Text handlers (split from ElementHandlers.kt): `<text>` and the
// text-run cluster it recurses through — `<tspan>`, `<tref>`, `<textPath>`,
// the inline `<a>` — plus the collapse of white space over all of them.

/**
 * Parse `<text>`: character data and `<tspan>` children collect
 * into [SvgTextRun]s. `x`/`y`/`dx`/`dy`/`rotate` accept per-character
 * coordinate LISTS per spec: the scalar `x`/`y` fields carry
 * the first value (the pen origin), the full lists ride alongside for the
 * flattener's per-character mode. White space collapses over the whole
 * element, see [WhitespaceCollapser].
 *
 * [name] is the element name the dispatch table matched on, used for the
 * child-run scan and the match key without re-spelling the literal here.
 */
internal fun parseText(
    ctx: ParseContext,
    name: String,
): SvgText {
    val xs = ctx.readCoordListAttr(name = "x", axis = ViewportAxis.HORIZONTAL)
    val ys = ctx.readCoordListAttr(name = "y", axis = ViewportAxis.VERTICAL)
    val dxs = ctx.readCoordListAttr(name = "dx", axis = ViewportAxis.HORIZONTAL)
    val dys = ctx.readCoordListAttr(name = "dy", axis = ViewportAxis.VERTICAL)
    val rotate = ctx.readListAttr(name = "rotate", parse = ::parseSvgFloat)
    val textLength = ctx.readAttr(name = "textLength", parse = ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute(name = "lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val common = ctx.readCommonStylable()
    val spaces = WhitespaceCollapser()
    val runs =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseTextRuns(ctx = ctx, parentName = name, spaces = spaces)
        }
    val node =
        Build.text(
            x = xs.firstOrNull() ?: 0f,
            y = ys.firstOrNull() ?: 0f,
            runs = spaces.withoutLastSpace(runs = runs).toPersistentList(),
            style = common.style,
            transform = common.transform,
            id = common.id,
            xList = xs.toPersistentList(),
            yList = ys.toPersistentList(),
            dxList = dxs.toPersistentList(),
            dyList = dys.toPersistentList(),
            rotate = rotate.toPersistentList(),
            textLength = textLength,
            lengthAdjust = lengthAdjust,
        )
    ctx.record(nodeId = node.nodeId, tag = name, common = common)
    return node
}

/**
 * Collect [SvgTextRun]s until the matching end tag. Character
 * data goes through [spaces], one for the whole `<text>`; a run that
 * keeps no character is left out.
 * Non-tspan child elements are skipped with an Info issue.
 */
private fun parseTextRuns(
    ctx: ParseContext,
    parentName: String,
    spaces: WhitespaceCollapser,
): List<SvgTextRun> {
    val runs = mutableListOf<SvgTextRun>()
    while (ctx.pull.next() != XmlEvent.EOF) {
        when (ctx.pull.event) {
            XmlEvent.TEXT -> {
                runs.addText(text = spaces.collapse(raw = ctx.pull.text, keepsSpaces = ctx.openElements.keepsSpaces))
            }

            XmlEvent.START -> {
                runs += ctx.readChildElement { parseChildRun(ctx = ctx, spaces = spaces, parentName = parentName) }
            }

            XmlEvent.END -> {
                return runs
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    return runs
}

/** The run of the child element whose START is current; empty for one that is no text run. */
private fun parseChildRun(
    ctx: ParseContext,
    spaces: WhitespaceCollapser,
    parentName: String,
): List<SvgTextRun> =
    when (ctx.pull.name) {
        TSPAN_ELEMENT -> {
            listOf(element = parseTspan(ctx = ctx, spaces = spaces))
        }

        ANCHOR_ELEMENT -> {
            listOf(element = parseInlineAnchor(ctx = ctx, spaces = spaces))
        }

        TREF_ELEMENT -> {
            listOf(element = parseTref(ctx = ctx).also(block = spaces::add))
        }

        TEXT_PATH_ELEMENT -> {
            listOf(element = parseTextPath(ctx = ctx, spaces = spaces))
        }

        else -> {
            ctx.recordIssue(
                severity = Severity.Info,
                message = "skipping <${ctx.pull.name.issueName()}> inside <$parentName>",
                source = ctx.currentLoc(),
            )
            if (!ctx.pull.selfClose) {
                ctx.skipToMatchingEnd(startName = ctx.pull.name)
            }
            emptyList()
        }
    }

private fun parseTspan(
    ctx: ParseContext,
    spaces: WhitespaceCollapser,
): SvgTextRun.Tspan {
    val xs = ctx.readCoordListAttr(name = "x", axis = ViewportAxis.HORIZONTAL)
    val ys = ctx.readCoordListAttr(name = "y", axis = ViewportAxis.VERTICAL)
    val dxs = ctx.readCoordListAttr(name = "dx", axis = ViewportAxis.HORIZONTAL)
    val dys = ctx.readCoordListAttr(name = "dy", axis = ViewportAxis.VERTICAL)
    val rotate = ctx.readListAttr(name = "rotate", parse = ::parseSvgFloat)
    val textLength = ctx.readAttr(name = "textLength", parse = ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute(name = "lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val style = ctx.readStyleAttrs()
    val id = ctx.readIdAttr()
    val data = ctx.readDataAttributes()
    val runs = parsePieces(ctx = ctx, name = TSPAN_ELEMENT, style = style, spaces = spaces)
    return SvgTextRun.Tspan(
        x = xs.firstOrNull(),
        y = ys.firstOrNull(),
        dx = dxs.firstOrNull() ?: 0f,
        dy = dys.firstOrNull() ?: 0f,
        runs = runs.toPersistentList(),
        style = style,
        xList = xs.toPersistentList(),
        yList = ys.toPersistentList(),
        dxList = dxs.toPersistentList(),
        dyList = dys.toPersistentList(),
        rotate = rotate.toPersistentList(),
        textLength = textLength,
        lengthAdjust = lengthAdjust,
        id = id,
        data = data,
    )
}

/**
 * Parse a `<tref xlink:href="#id">` element inside `<text>` or `<tspan>`.
 *
 * Reads the pen controls (`x`, `y`, `dx`, `dy`) and style attributes exactly
 * like [parseTspan] does, then reads the `href`/`xlink:href` attribute
 * (stripping the leading `#`). Any children of the `<tref>` are discarded
 * via [ParseContext.skipToMatchingEnd] — `<tref>` has no recognized children
 * in SVG 1.1 and they must NOT leak into the run list.
 */
private fun parseTref(ctx: ParseContext): SvgTextRun.Tref {
    val x = ctx.readCoordListAttr(name = "x", axis = ViewportAxis.HORIZONTAL).firstOrNull()
    val y = ctx.readCoordListAttr(name = "y", axis = ViewportAxis.VERTICAL).firstOrNull()
    val dx = ctx.readCoordListAttr(name = "dx", axis = ViewportAxis.HORIZONTAL).firstOrNull() ?: 0f
    val dy = ctx.readCoordListAttr(name = "dy", axis = ViewportAxis.VERTICAL).firstOrNull() ?: 0f
    val style = ctx.readStyleAttrs()
    val href = ctx.readHrefAttr()?.removePrefix(prefix = FRAGMENT_PREFIX) ?: ""
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(startName = TREF_ELEMENT)
    }
    return SvgTextRun.Tref(
        href = href,
        x = x,
        y = y,
        dx = dx,
        dy = dy,
        style = style,
    )
}

/**
 * Parse a `<textPath xlink:href="#id" startOffset="...">` element inside
 * `<text>` or `<tspan>`.
 *
 * Reads the `href`/`xlink:href` attribute (stripping the leading `#`),
 * the `startOffset` length (defaulting to `0` when absent; a `%` value
 * resolves against the referenced path's total length at projection time),
 * and the run's style attributes, then recurses into the child content runs.
 * The referenced `<path>` is NOT resolved here — resolution happens during
 * projection, where the document id-map is available; a missing or non-path
 * href causes those child runs to fall back to the straight baseline.
 *
 * `side`, `method`, and `spacing` attributes are read and silently discarded
 * — they have no corresponding model field and their SVG behaviour is not
 * currently supported (the conformance fixtures still graduate; resvg largely
 * ignores them too).
 */
private fun parseTextPath(
    ctx: ParseContext,
    spaces: WhitespaceCollapser,
): SvgTextRun.TextPath {
    val href = ctx.readHrefAttr()?.removePrefix(prefix = FRAGMENT_PREFIX) ?: ""
    val startOffset =
        ctx.readAttr(name = "startOffset", parse = ::parseSvgLength) ?: Length(value = 0f, unit = LengthUnit.USER)
    // Consume and ignore: side/method/spacing are not currently supported.
    ctx.pull.attribute(name = "side")
    ctx.pull.attribute(name = "method")
    ctx.pull.attribute(name = "spacing")
    val style = ctx.readStyleAttrs()
    val runs = parsePieces(ctx = ctx, name = TEXT_PATH_ELEMENT, style = style, spaces = spaces)
    return SvgTextRun.TextPath(
        href = href,
        startOffset = startOffset,
        runs = runs.toPersistentList(),
        style = style,
    )
}

/**
 * Handles `<a>` appearing inside `<text>` or `<tspan>` — the inline-anchor
 * context defined by SVG. Produces a [SvgTextRun.Tspan] with no pen controls
 * (`x`/`y` null, `dx`/`dy` zero) so it behaves exactly like a styling-only
 * `<tspan>`: presentation attributes fold onto the Tspan's style and children
 * recurse normally via [parseTextRuns].
 *
 * Gotcha: without this arm, [parseTextRuns]'s unknown-element skip would
 * silently drop all text content nested inside an inline `<a>`.
 *
 * `href`/`xlink:href` is read and retained on the produced
 * [SvgTextRun.Tspan.href]; fully supported, no issue recorded
 * for a present or absent href.
 */
private fun parseInlineAnchor(
    ctx: ParseContext,
    spaces: WhitespaceCollapser,
): SvgTextRun.Tspan {
    val href = ctx.readHrefAttr()
    val style = ctx.readStyleAttrs()
    val id = ctx.readIdAttr()
    val data = ctx.readDataAttributes()
    val runs = parsePieces(ctx = ctx, name = ANCHOR_ELEMENT, style = style, spaces = spaces)
    return SvgTextRun.Tspan(
        x = null,
        y = null,
        dx = 0f,
        dy = 0f,
        runs = runs.toPersistentList(),
        style = style,
        href = href,
        id = id,
        data = data,
    )
}

/**
 * The runs in the `<[name]>` whose START is current. When its [style] hides them, their white
 * space collapses for itself: nothing is drawn between the pieces before and after it.
 * A `display` that a style sheet sets is not known yet, so there a second space can stay.
 */
private fun parsePieces(
    ctx: ParseContext,
    name: String,
    style: Style,
    spaces: WhitespaceCollapser,
): List<SvgTextRun> =
    when {
        ctx.pull.selfClose -> emptyList()
        style.display == Display.None -> parseTextRuns(ctx = ctx, parentName = name, spaces = WhitespaceCollapser())
        else -> parseTextRuns(ctx = ctx, parentName = name, spaces = spaces)
    }

/** Text beside text is one run: a comment or a skipped element between them draws nothing. */
private fun MutableList<SvgTextRun>.addText(text: String) {
    if (text.isEmpty()) {
        return
    }
    when (val last = lastOrNull()) {
        is SvgTextRun.Text -> {
            this[lastIndex] = SvgTextRun.Text(content = last.content + text)
        }

        is SvgTextRun.Tspan,
        is SvgTextRun.Tref,
        is SvgTextRun.TextPath,
        null,
        -> {
            add(element = SvgTextRun.Text(content = text))
        }
    }
}
