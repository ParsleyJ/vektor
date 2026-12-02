package com.parsleyj.vektor.core.writer.internal

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgRect

internal fun circleElement(
    c: SvgCircle,
    scope: WriteScope,
): XmlNode.Element = element("circle", c, scope, listOf("cx" to num(c.cx), "cy" to num(c.cy), "r" to num(c.r)), c.style)

internal fun rectElement(
    r: SvgRect,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "rect",
        r,
        scope,
        buildList {
            add("x" to num(r.x))
            add("y" to num(r.y))
            add("width" to num(r.width))
            add("height" to num(r.height))
            attr("rx", r.rx?.let(::num))
            attr("ry", r.ry?.let(::num))
        },
        r.style,
    )

/** A null radius is `auto` and stays absent, which reads back as null. */
internal fun ellipseElement(
    e: SvgEllipse,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "ellipse",
        e,
        scope,
        buildList {
            add("cx" to num(e.cx))
            add("cy" to num(e.cy))
            attr("rx", e.rx?.let(::num))
            attr("ry", e.ry?.let(::num))
        },
        e.style,
    )

internal fun lineElement(
    l: SvgLine,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "line",
        l,
        scope,
        listOf("x1" to num(l.x1), "y1" to num(l.y1), "x2" to num(l.x2), "y2" to num(l.y2)),
        l.style,
    )

/** An already-decoded image ([ImageRef.Resolved]) has no markup form: reported and dropped. */
internal fun imageElement(
    img: SvgImage,
    scope: WriteScope,
): XmlNode.Element? =
    when (val href = img.href) {
        is ImageRef.Unresolved -> {
            element(
                "image",
                img,
                scope,
                buildList {
                    add("xlink:href" to href.href)
                    add("x" to num(img.x))
                    add("y" to num(img.y))
                    attr("width", img.width?.let(::num))
                    attr("height", img.height?.let(::num))
                    attr("preserveAspectRatio", preserveAspectRatio(img.preserveAspectRatio))
                },
                img.style,
            )
        }

        is ImageRef.Resolved -> {
            scope.unsupported("image", img.id, "has a resolved asset with no markup form; element dropped")
            null
        }
    }
