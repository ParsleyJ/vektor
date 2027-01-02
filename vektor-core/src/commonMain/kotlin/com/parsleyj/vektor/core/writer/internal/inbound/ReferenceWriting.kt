package com.parsleyj.vektor.core.writer.internal.inbound

import com.parsleyj.vektor.document.internal.domain.FRAGMENT_PREFIX
import com.parsleyj.vektor.document.internal.domain.issueValue
import com.parsleyj.vektor.document.style.ClipPathValue
import com.parsleyj.vektor.document.style.FilterValue
import com.parsleyj.vektor.document.style.MaskValue
import com.parsleyj.vektor.document.style.internal.domain.clipPathProp
import com.parsleyj.vektor.document.style.internal.domain.filterProp
import com.parsleyj.vektor.document.style.internal.domain.maskProp

private const val CSS_URL_FUNCTION: String = "url"

/**
 * `url(#id)`, or null (reported) when [id] holds `)` or whitespace, which the
 * unquoted form cannot carry (ADR-0027 §2).
 */
internal fun url(
    id: String,
    property: String,
    report: (String) -> Unit,
): String? {
    if (id.none { it == ')' || it.isWhitespace() }) {
        return "$CSS_URL_FUNCTION($FRAGMENT_PREFIX$id)"
    }
    report("drops '$property': its url() target id '${id.issueValue()}' holds ')' or whitespace")
    return null
}

internal fun clipPath(
    c: ClipPathValue,
    report: (String) -> Unit,
): String? =
    when (c) {
        is ClipPathValue.Ref -> url(id = c.id, property = clipPathProp.cssName, report = report)
        is ClipPathValue.Shape -> shapeClip(clip = c)
    }

internal fun filter(
    f: FilterValue,
    report: (String) -> Unit,
): String? =
    when (f) {
        is FilterValue.Ref -> {
            url(id = f.id, property = filterProp.cssName, report = report)
        }

        is FilterValue.Inline -> {
            val functions = filterFunctions(primitives = f.primitives)
            if (functions == null) {
                report("drops unsupported property 'filter' (a primitive that is not a filter function)")
            }
            functions
        }
    }

internal fun mask(
    m: MaskValue,
    report: (String) -> Unit,
): String? =
    when (m) {
        is MaskValue.Ref -> url(id = m.id, property = maskProp.cssName, report = report)
        is MaskValue.None -> NONE_KEYWORD
    }
