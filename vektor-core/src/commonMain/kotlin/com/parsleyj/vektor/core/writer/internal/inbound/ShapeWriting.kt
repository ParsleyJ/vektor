package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.ImageRef
import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgRect

internal fun circleElement(
    c: SvgCircle,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "circle",
        node = c,
        scope = scope,
        attributes =
            listOf(
                XmlAttribute(name = "cx", value = num(v = c.cx)),
                XmlAttribute(name = "cy", value = num(v = c.cy)),
                XmlAttribute(name = "r", value = num(v = c.r)),
            ),
        style = c.style,
    )

internal fun rectElement(
    r: SvgRect,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "rect",
        node = r,
        scope = scope,
        attributes =
            buildList {
                attr(name = "x", value = num(v = r.x))
                attr(name = "y", value = num(v = r.y))
                attr(name = "width", value = num(v = r.width))
                attr(name = "height", value = num(v = r.height))
                attr(name = "rx", value = r.rx?.let(block = ::num))
                attr(name = "ry", value = r.ry?.let(block = ::num))
            },
        style = r.style,
    )

/** A null radius is `auto` and stays absent, which reads back as null. */
internal fun ellipseElement(
    e: SvgEllipse,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "ellipse",
        node = e,
        scope = scope,
        attributes =
            buildList {
                attr(name = "cx", value = num(v = e.cx))
                attr(name = "cy", value = num(v = e.cy))
                attr(name = "rx", value = e.rx?.let(block = ::num))
                attr(name = "ry", value = e.ry?.let(block = ::num))
            },
        style = e.style,
    )

internal fun lineElement(
    l: SvgLine,
    scope: WriteScope,
): XmlNode.Element =
    element(
        name = "line",
        node = l,
        scope = scope,
        attributes =
            listOf(
                XmlAttribute(name = "x1", value = num(v = l.x1)),
                XmlAttribute(name = "y1", value = num(v = l.y1)),
                XmlAttribute(name = "x2", value = num(v = l.x2)),
                XmlAttribute(name = "y2", value = num(v = l.y2)),
            ),
        style = l.style,
    )

/** An already-decoded image ([ImageRef.Resolved]) has no markup form: reported and dropped. */
internal fun imageElement(
    img: SvgImage,
    scope: WriteScope,
): XmlNode.Element? =
    when (val href = img.href) {
        is ImageRef.Unresolved -> {
            element(
                name = IMAGE_ELEMENT,
                node = img,
                scope = scope,
                attributes =
                    buildList {
                        attr(name = XLINK_HREF_ATTRIBUTE, value = href.href)
                        attr(name = "x", value = num(v = img.x))
                        attr(name = "y", value = num(v = img.y))
                        attr(name = "width", value = img.width?.let(block = ::num))
                        attr(name = "height", value = img.height?.let(block = ::num))
                        attr(name = "preserveAspectRatio", value = preserveAspectRatio(par = img.preserveAspectRatio))
                    },
                style = img.style,
            )
        }

        is ImageRef.Resolved -> {
            scope.unsupported(
                element = IMAGE_ELEMENT,
                id = img.id,
                what = "has a resolved asset with no markup form; element dropped",
            )
            null
        }
    }

private const val IMAGE_ELEMENT: String = "image"
