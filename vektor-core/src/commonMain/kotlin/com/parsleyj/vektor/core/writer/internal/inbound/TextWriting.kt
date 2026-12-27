package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.geometry.Length
import com.parsleyj.vektor.core.geometry.LengthUnit
import com.parsleyj.vektor.core.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.style.Display
import com.parsleyj.vektor.core.style.LengthAdjust
import com.parsleyj.vektor.core.style.Style

private val ZERO_OFFSET = Length(0f, LengthUnit.USER)

/** The first space of a text, the last one, a second one, and a line break or tab. */
private const val DROPPED_SPACE = "^ | $|  |[\\t\\n\\r]"
private const val PRESERVE = "preserve"
private const val ANY_LETTER = "x"

internal fun textElement(
    t: SvgText,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "text",
        t,
        scope,
        buildList {
            attr(
                "x",
                listOrScalar(
                    t.xList,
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
                "y",
                listOrScalar(
                    t.yList,
                    t.y.let {
                        if (it != 0f) {
                            it
                        } else {
                            null
                        }
                    },
                ),
            )
            attr("dx", listOrScalar(t.dxList, null))
            attr("dy", listOrScalar(t.dyList, null))
            attr("rotate", listOrScalar(t.rotate, null))
            attr("textLength", t.textLength?.let(::length))
            attr("lengthAdjust", lengthAdjust(t.lengthAdjust))
            attr("xml:space", spaces(t.runs))
        },
        t.style,
        runs(t.runs, scope),
    )

/** What keeps the spaces of a text with these [runs] that a reader drops otherwise; `null` when there are none. */
private fun spaces(runs: List<SvgTextRun>): String? =
    if (Regex(DROPPED_SPACE).containsMatchIn(drawnText(runs))) {
        PRESERVE
    } else {
        null
    }

/** The characters of [runs] in one string, in which a reader looks for spaces to drop. A `<tref>` counts as a letter. */
private fun drawnText(runs: List<SvgTextRun>): String =
    runs.joinToString("") { run ->
        when (run) {
            is SvgTextRun.Text -> run.content
            is SvgTextRun.Tspan -> ifDrawn(run.style, drawnText(run.runs))
            is SvgTextRun.TextPath -> ifDrawn(run.style, drawnText(run.runs))
            is SvgTextRun.Tref -> ifDrawn(run.style, ANY_LETTER)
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
        numList(list)
    } else {
        scalar?.let(::num)
    }

private fun lengthAdjust(a: LengthAdjust): String? =
    when (a) {
        LengthAdjust.SPACING -> null
        LengthAdjust.SPACING_AND_GLYPHS -> SPACING_AND_GLYPHS_KEYWORD
    }

private fun runs(
    runs: List<SvgTextRun>,
    scope: WriteScope,
): List<XmlNode> = runs.map { run(it, scope) }

private fun run(
    r: SvgTextRun,
    scope: WriteScope,
): XmlNode =
    when (r) {
        is SvgTextRun.Text -> {
            XmlNode.Text(r.content)
        }

        is SvgTextRun.Tspan -> {
            tspan(r, scope)
        }

        is SvgTextRun.Tref -> {
            val attrs =
                buildList {
                    attr(XLINK_HREF_ATTRIBUTE, "$FRAGMENT_PREFIX${r.href}")
                    attr("x", r.x?.let(::num))
                    attr("y", r.y?.let(::num))
                    attr(
                        "dx",
                        r.dx
                            .let {
                                if (it != 0f) {
                                    it
                                } else {
                                    null
                                }
                            }?.let(::num),
                    )
                    attr(
                        "dy",
                        r.dy
                            .let {
                                if (it != 0f) {
                                    it
                                } else {
                                    null
                                }
                            }?.let(::num),
                    )
                }
            runElement("tref", attrs, r.style, emptyList(), scope)
        }

        is SvgTextRun.TextPath -> {
            val attrs =
                buildList {
                    attr(XLINK_HREF_ATTRIBUTE, "$FRAGMENT_PREFIX${r.href}")
                    attr(
                        "startOffset",
                        r.startOffset
                            .let {
                                if (it != ZERO_OFFSET) {
                                    it
                                } else {
                                    null
                                }
                            }?.let(::length),
                    )
                }
            runElement("textPath", attrs, r.style, runs(r.runs, scope), scope)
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
            attr(ID_ATTRIBUTE, t.id)
            attr(XLINK_HREF_ATTRIBUTE, t.href)
            attr("x", listOrScalar(t.xList, t.x))
            attr("y", listOrScalar(t.yList, t.y))
            attr(
                "dx",
                listOrScalar(
                    t.dxList,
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
                "dy",
                listOrScalar(
                    t.dyList,
                    t.dy.let {
                        if (it != 0f) {
                            it
                        } else {
                            null
                        }
                    },
                ),
            )
            attr("rotate", listOrScalar(t.rotate, null))
            attr("textLength", t.textLength?.let(::length))
            attr("lengthAdjust", lengthAdjust(t.lengthAdjust))
            addAll(styleAttributes(t.style) { what -> scope.unsupported(name, t.id, what) })
            t.data.forEach { attr("$DATA_ATTRIBUTE_PREFIX${it.key}", it.value) }
        }
    return XmlNode.Element(name, attrs, runs(t.runs, scope))
}

private fun runElement(
    name: String,
    attributes: List<XmlAttribute>,
    style: Style,
    children: List<XmlNode>,
    scope: WriteScope,
): XmlNode.Element {
    val styleAttrs = styleAttributes(style) { what -> scope.unsupported(name, null, what) }
    return XmlNode.Element(name, attributes + styleAttrs, children)
}

private const val TSPAN_ELEMENT: String = "tspan"
private const val SPACING_AND_GLYPHS_KEYWORD: String = "spacingAndGlyphs"
