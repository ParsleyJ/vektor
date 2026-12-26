package com.parsleyj.vektor.parser.internal.inbound.svg.handlers

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.Severity
import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.Style
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.FRAGMENT_PREFIX
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgFloat
import com.parsleyj.vektor.parser.internal.inbound.svg.coercion.parseSvgLength
import com.parsleyj.vektor.parser.internal.inbound.svg.xml.XmlEvent
import kotlinx.collections.immutable.toPersistentList

private const val TSPAN_ELEMENT = "tspan"
private const val TREF_ELEMENT = "tref"
private const val TEXT_PATH_ELEMENT = "textPath"
internal const val ANCHOR_ELEMENT: String = "a"
private const val XML_WHITESPACE = " \t\n\r"
private const val COLLAPSED_SPACE = " "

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
    val xs = ctx.readCoordListAttr("x", ViewportAxis.HORIZONTAL)
    val ys = ctx.readCoordListAttr("y", ViewportAxis.VERTICAL)
    val dxs = ctx.readCoordListAttr("dx", ViewportAxis.HORIZONTAL)
    val dys = ctx.readCoordListAttr("dy", ViewportAxis.VERTICAL)
    val rotate = ctx.readListAttr("rotate", ::parseSvgFloat)
    val textLength = ctx.readAttr("textLength", ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute("lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val common = ctx.readCommonStylable()
    val runs =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseTextRuns(ctx, name, WhitespaceCollapser())
        }
    val node =
        Build.text(
            x = xs.firstOrNull() ?: 0f,
            y = ys.firstOrNull() ?: 0f,
            runs = (withoutLastSpace(runs) ?: runs).toPersistentList(),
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
    ctx.record(node.nodeId, name, common)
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
                runs.addText(spaces.collapse(ctx.pull.text))
            }

            XmlEvent.START -> {
                when (ctx.pull.name) {
                    TSPAN_ELEMENT -> {
                        runs += parseTspan(ctx, spaces)
                    }

                    ANCHOR_ELEMENT -> {
                        runs += parseInlineAnchor(ctx, spaces)
                    }

                    TREF_ELEMENT -> {
                        runs += parseTref(ctx)
                        spaces.addReferencedText()
                    }

                    TEXT_PATH_ELEMENT -> {
                        runs += parseTextPath(ctx, spaces)
                    }

                    else -> {
                        ctx.recordIssue(
                            Severity.Info,
                            "skipping <${ctx.pull.name}> inside <$parentName>",
                            source = ctx.currentLoc(),
                        )
                        if (!ctx.pull.selfClose) {
                            ctx.skipToMatchingEnd(ctx.pull.name)
                        }
                    }
                }
            }

            XmlEvent.END -> {
                return runs
            }

            XmlEvent.EOF -> {
                break
            }
        }
    }
    ctx.recordIssue(
        Severity.Warning,
        "reached end of input without closing <$parentName>",
        source = ctx.currentLoc(),
    )
    return runs
}

private fun parseTspan(
    ctx: ParseContext,
    spaces: WhitespaceCollapser,
): SvgTextRun.Tspan {
    val xs = ctx.readCoordListAttr("x", ViewportAxis.HORIZONTAL)
    val ys = ctx.readCoordListAttr("y", ViewportAxis.VERTICAL)
    val dxs = ctx.readCoordListAttr("dx", ViewportAxis.HORIZONTAL)
    val dys = ctx.readCoordListAttr("dy", ViewportAxis.VERTICAL)
    val rotate = ctx.readListAttr("rotate", ::parseSvgFloat)
    val textLength = ctx.readAttr("textLength", ::parseSvgLength)
    val lengthAdjust =
        when (ctx.pull.attribute("lengthAdjust")?.trim()) {
            "spacingAndGlyphs" -> LengthAdjust.SPACING_AND_GLYPHS
            else -> LengthAdjust.SPACING
        }
    val style = ctx.readStyleAttrs()
    val runs = parsePieces(ctx, TSPAN_ELEMENT, style, spaces)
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
    val x = ctx.readCoordListAttr("x", ViewportAxis.HORIZONTAL).firstOrNull()
    val y = ctx.readCoordListAttr("y", ViewportAxis.VERTICAL).firstOrNull()
    val dx = ctx.readCoordListAttr("dx", ViewportAxis.HORIZONTAL).firstOrNull() ?: 0f
    val dy = ctx.readCoordListAttr("dy", ViewportAxis.VERTICAL).firstOrNull() ?: 0f
    val style = ctx.readStyleAttrs()
    val href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX) ?: ""
    if (!ctx.pull.selfClose) {
        ctx.skipToMatchingEnd(TREF_ELEMENT)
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
    val href = ctx.readHrefAttr()?.removePrefix(FRAGMENT_PREFIX) ?: ""
    val startOffset =
        ctx.readAttr("startOffset", ::parseSvgLength) ?: Length(0f, LengthUnit.USER)
    // Consume and ignore: side/method/spacing are not currently supported.
    ctx.pull.attribute("side")
    ctx.pull.attribute("method")
    ctx.pull.attribute("spacing")
    val style = ctx.readStyleAttrs()
    val runs =
        if (ctx.pull.selfClose) {
            emptyList()
        } else {
            parseTextRuns(ctx, TEXT_PATH_ELEMENT, spaces)
        }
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
    val runs = parsePieces(ctx, ANCHOR_ELEMENT, style, spaces)
    return SvgTextRun.Tspan(
        x = null,
        y = null,
        dx = 0f,
        dy = 0f,
        runs = runs.toPersistentList(),
        style = style,
        href = href,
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
        style.display == Display.None -> parseTextRuns(ctx, name, WhitespaceCollapser())
        else -> parseTextRuns(ctx, name, spaces)
    }

/** Text beside text is one run: a comment or a skipped element between them draws nothing. */
private fun MutableList<SvgTextRun>.addText(text: String) {
    if (text.isEmpty()) {
        return
    }
    when (val last = lastOrNull()) {
        is SvgTextRun.Text -> {
            this[lastIndex] = SvgTextRun.Text(last.content + text)
        }

        is SvgTextRun.Tspan,
        is SvgTextRun.Tref,
        is SvgTextRun.TextPath,
        null,
        -> {
            add(SvgTextRun.Text(text))
        }
    }
}

/**
 * The default white space of SVG for one `<text>`: the character data of all
 * its runs collapses as if it were one string, so a space belongs to the run
 * where it comes first and none stands at the start ([withoutLastSpace] takes
 * the one at the end). A line break is a space too, as in browsers, where
 * SVG 1.1 §10.15 removes it and would join the words of two lines.
 * `xml:space="preserve"` is not modeled (documented best-effort).
 */
private class WhitespaceCollapser {
    /** A space here would be the first of the text or follow another one. */
    private var isAfterSpace = true

    fun collapse(raw: String): String =
        buildString {
            for (char in raw) {
                val isSpace = char in XML_WHITESPACE
                if (!isSpace) {
                    append(char)
                } else if (!isAfterSpace) {
                    append(COLLAPSED_SPACE)
                }
                isAfterSpace = isSpace
            }
        }

    /** A `<tref>` stands here; its characters are known only when the text is drawn. */
    fun addReferencedText() {
        isAfterSpace = false
    }
}

/** The collapsed [runs] of a text without a space at the end, or `null` when they draw no character. */
private fun withoutLastSpace(runs: List<SvgTextRun>): List<SvgTextRun>? {
    for (i in runs.indices.reversed()) {
        val ending = endingWithoutSpace(runs[i])
        if (ending != null) {
            return runs.subList(0, i) + ending + runs.subList(i + 1, runs.size)
        }
    }
    return null
}

private fun endingWithoutSpace(run: SvgTextRun): List<SvgTextRun>? =
    when (run) {
        is SvgTextRun.Text -> {
            val content = run.content.removeSuffix(COLLAPSED_SPACE)
            if (content.isEmpty()) {
                emptyList()
            } else {
                listOf(SvgTextRun.Text(content))
            }
        }

        is SvgTextRun.Tspan -> {
            if (run.style.display == Display.None) {
                null
            } else {
                withoutLastSpace(run.runs)?.let { listOf(run.copy(runs = it.toPersistentList())) }
            }
        }

        is SvgTextRun.TextPath -> {
            withoutLastSpace(run.runs)?.let { listOf(run.copy(runs = it.toPersistentList())) }
        }

        is SvgTextRun.Tref -> {
            listOf(run)
        }
    }
