package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.core.ImageRef
import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgRect

internal fun circleElement(
    c: SvgCircle,
    scope: WriteScope,
): XmlNode.Element =
    element("circle", c, scope, listOf(XmlAttribute("cx", num(c.cx)), XmlAttribute("cy", num(c.cy)), XmlAttribute("r", num(c.r))), c.style)

internal fun rectElement(
    r: SvgRect,
    scope: WriteScope,
): XmlNode.Element =
    element(
        "rect",
        r,
        scope,
        buildList {
            attr("x", num(r.x))
            attr("y", num(r.y))
            attr("width", num(r.width))
            attr("height", num(r.height))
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
            attr("cx", num(e.cx))
            attr("cy", num(e.cy))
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
        listOf(XmlAttribute("x1", num(l.x1)), XmlAttribute("y1", num(l.y1)), XmlAttribute("x2", num(l.x2)), XmlAttribute("y2", num(l.y2))),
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
                IMAGE_ELEMENT,
                img,
                scope,
                buildList {
                    attr(XLINK_HREF_ATTRIBUTE, href.href)
                    attr("x", num(img.x))
                    attr("y", num(img.y))
                    attr("width", img.width?.let(::num))
                    attr("height", img.height?.let(::num))
                    attr("preserveAspectRatio", preserveAspectRatio(img.preserveAspectRatio))
                },
                img.style,
            )
        }

        is ImageRef.Resolved -> {
            scope.unsupported(IMAGE_ELEMENT, img.id, "has a resolved asset with no markup form; element dropped")
            null
        }
    }

private const val IMAGE_ELEMENT: String = "image"
