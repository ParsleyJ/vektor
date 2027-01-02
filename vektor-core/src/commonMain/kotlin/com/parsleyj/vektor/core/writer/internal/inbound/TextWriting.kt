package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.geometry.Length
import com.parsleyj.vektor.document.geometry.LengthUnit
import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.style.Display
import com.parsleyj.vektor.document.style.LengthAdjust
import com.parsleyj.vektor.document.style.Style

private val ZERO_OFFSET = Length(value = 0f, unit = LengthUnit.USER)

/** The first space of a text, the last one, a second one, and a line break or tab. */
private const val DROPPED_SPACE = "^ | $|  |[\\t\\n\\r]"
private const val PRESERVE = "preserve"
private const val ANY_LETTER = "x"

internal fun textElement(
    t: SvgText,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "text",
        node = t,
        scope = scope,
        attributes =
            buildList {
                attr(
                    name = "x",
                    value =
                        listOrScalar(
                            list = t.xList,
                            scalar =
                                t.x.let {
                                    if (it != 0f) {
                                        it
                                    } else {
                                        null
                                    }
                                },
                        ),
                )
                attr(
                    name = "y",
                    value =
                        listOrScalar(
                            list = t.yList,
                            scalar =
                                t.y.let {
                                    if (it != 0f) {
                                        it
                                    } else {
                                        null
                                    }
                                },
                        ),
                )
                attr(name = "dx", value = listOrScalar(list = t.dxList, scalar = null))
                attr(name = "dy", value = listOrScalar(list = t.dyList, scalar = null))
                attr(name = "rotate", value = listOrScalar(list = t.rotate, scalar = null))
                attr(name = "textLength", value = t.textLength?.let(block = ::length))
                attr(name = "lengthAdjust", value = lengthAdjust(a = t.lengthAdjust))
                attr(name = "xml:space", value = spaces(runs = t.runs))
            },
        style = t.style,
        children = runs(runs = t.runs, scope = scope),
    )

/** What keeps the spaces of a text with these [runs] that a reader drops otherwise; `null` when there are none. */
private fun spaces(runs: List<SvgTextRun>): String? =
    if (Regex(pattern = DROPPED_SPACE).containsMatchIn(input = drawnText(runs = runs))) {
        PRESERVE
    } else {
        null
    }

/** The characters of [runs] in one string, in which a reader looks for spaces to drop. A `<tref>` counts as a letter. */
private fun drawnText(runs: List<SvgTextRun>): String =
    runs.joinToString(separator = "") { run ->
        when (run) {
            is SvgTextRun.Text -> run.content
            is SvgTextRun.Tspan -> ifDrawn(style = run.style, characters = drawnText(runs = run.runs))
            is SvgTextRun.TextPath -> ifDrawn(style = run.style, characters = drawnText(runs = run.runs))
            is SvgTextRun.Tref -> ifDrawn(style = run.style, characters = ANY_LETTER)
        }
    }

private fun ifDrawn(
    style: Style,
    characters: String,
): String =
    if (style.display == Display.None) {
        ""
    } else {
        characters
    }

/** The full authored list when there is one, else the scalar (null = omit). */
private fun listOrScalar(
    list: List<Float>,
    scalar: Float?,
): String? =
    if (list.isNotEmpty()) {
        numList(values = list)
    } else {
        scalar?.let(block = ::num)
    }

private fun lengthAdjust(a: LengthAdjust): String? =
    when (a) {
        LengthAdjust.SPACING -> null
        LengthAdjust.SPACING_AND_GLYPHS -> SPACING_AND_GLYPHS_KEYWORD
    }

private fun runs(
    runs: List<SvgTextRun>,
    scope: WriteScope,
): List<XmlNode> = runs.map { run(r = it, scope = scope) }

private fun run(
    r: SvgTextRun,
    scope: WriteScope,
): XmlNode =
    when (r) {
        is SvgTextRun.Text -> {
            XmlNode.Text(content = r.content)
        }

        is SvgTextRun.Tspan -> {
            tspan(t = r, scope = scope)
        }

        is SvgTextRun.Tref -> {
            val attrs =
                buildList {
                    attr(name = XLINK_HREF_ATTRIBUTE, value = "$FRAGMENT_PREFIX${r.href}")
                    attr(name = "x", value = r.x?.let(block = ::num))
                    attr(name = "y", value = r.y?.let(block = ::num))
                    attr(
                        name = "dx",
                        value =
                            r.dx
                                .let {
                                    if (it != 0f) {
                                        it
                                    } else {
                                        null
                                    }
                                }?.let(block = ::num),
                    )
                    attr(
                        name = "dy",
                        value =
                            r.dy
                                .let {
                                    if (it != 0f) {
                                        it
                                    } else {
                                        null
                                    }
                                }?.let(block = ::num),
                    )
                }
            runElement(name = "tref", attributes = attrs, style = r.style, children = emptyList(), scope = scope)
        }

        is SvgTextRun.TextPath -> {
            val attrs =
                buildList {
                    attr(name = XLINK_HREF_ATTRIBUTE, value = "$FRAGMENT_PREFIX${r.href}")
                    attr(
                        name = "startOffset",
                        value =
                            r.startOffset
                                .let {
                                    if (it != ZERO_OFFSET) {
                                        it
                                    } else {
                                        null
                                    }
                                }?.let(block = ::length),
                    )
                }
            runElement(
                name = "textPath",
                attributes = attrs,
                style = r.style,
                children = runs(runs = r.runs, scope = scope),
                scope = scope,
            )
        }
    }

/** A `<tspan>`, or the inline `<a>` it models when [SvgTextRun.Tspan.href] is set. */
private fun tspan(
    t: SvgTextRun.Tspan,
    scope: WriteScope,
): XmlNode.Element {
    val name =
        if (t.href == null) {
            TSPAN_ELEMENT
        } else {
            ANCHOR_ELEMENT
        }
    val attrs =
        buildList {
            attr(name = ID_ATTRIBUTE, value = t.id)
            attr(name = XLINK_HREF_ATTRIBUTE, value = t.href)
            attr(name = "x", value = listOrScalar(list = t.xList, scalar = t.x))
            attr(name = "y", value = listOrScalar(list = t.yList, scalar = t.y))
            attr(
                name = "dx",
                value =
                    listOrScalar(
                        list = t.dxList,
                        scalar =
                            t.dx.let {
                                if (it != 0f) {
                                    it
                                } else {
                                    null
                                }
                            },
                    ),
            )
            attr(
                name = "dy",
                value =
                    listOrScalar(
                        list = t.dyList,
                        scalar =
                            t.dy.let {
                                if (it != 0f) {
                                    it
                                } else {
                                    null
                                }
                            },
                    ),
            )
            attr(name = "rotate", value = listOrScalar(list = t.rotate, scalar = null))
            attr(name = "textLength", value = t.textLength?.let(block = ::length))
            attr(name = "lengthAdjust", value = lengthAdjust(a = t.lengthAdjust))
            addAll(
                elements =
                    styleAttributes(
                        style = t.style,
                    ) { what -> scope.unsupported(element = name, id = t.id, what = what) },
            )
            t.data.forEach { attr(name = "$DATA_ATTRIBUTE_PREFIX${it.key}", value = it.value) }
        }
    return XmlNode.Element(name = name, attributes = attrs, children = runs(runs = t.runs, scope = scope))
}

private fun runElement(
    name: String,
    attributes: List<XmlAttribute>,
    style: Style,
    children: List<XmlNode>,
    scope: WriteScope,
): XmlNode.Element {
    val styleAttrs =
        styleAttributes(style = style) { what -> scope.unsupported(element = name, id = null, what = what) }
    return XmlNode.Element(name = name, attributes = attributes + styleAttrs, children = children)
}

private const val TSPAN_ELEMENT: String = "tspan"
private const val SPACING_AND_GLYPHS_KEYWORD: String = "spacingAndGlyphs"
