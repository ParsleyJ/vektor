package com.parsleyj.vektor.compose.internal.inbound

import com.parsleyj.vektor.core.model.SvgCircle
import com.parsleyj.vektor.core.model.SvgContainer
import com.parsleyj.vektor.core.model.SvgDesc
import com.parsleyj.vektor.core.model.SvgDocument
import com.parsleyj.vektor.core.model.SvgEllipse
import com.parsleyj.vektor.core.model.SvgFilter
import com.parsleyj.vektor.core.model.SvgGradient
import com.parsleyj.vektor.core.model.SvgImage
import com.parsleyj.vektor.core.model.SvgLine
import com.parsleyj.vektor.core.model.SvgMetadata
import com.parsleyj.vektor.core.model.SvgNode
import com.parsleyj.vektor.core.model.SvgPath
import com.parsleyj.vektor.core.model.SvgPattern
import com.parsleyj.vektor.core.model.SvgPolygon
import com.parsleyj.vektor.core.model.SvgPolyline
import com.parsleyj.vektor.core.model.SvgRect
import com.parsleyj.vektor.core.model.SvgSolidColor
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import com.parsleyj.vektor.core.model.SvgTitle
import com.parsleyj.vektor.core.model.SvgUse
import com.parsleyj.vektor.core.model.SvgView

/**
 * The first `<tspan>`, or `<a>` in a text, with [id], which `getElementById` does not find because
 * it is no node. Visits the whole document.
 */
internal fun SvgDocument.findTspan(id: String): SvgTextRun.Tspan? {
    var found: SvgTextRun.Tspan? = null
    walk { node -> found = found ?: textRuns(node = node).findTspan(id = id) }
    return found
}

private fun List<SvgTextRun>.findTspan(id: String): SvgTextRun.Tspan? =
    firstNotNullOfOrNull { run ->
        when (run) {
            is SvgTextRun.Tspan -> {
                if (run.id == id) {
                    run
                } else {
                    run.runs.findTspan(id = id)
                }
            }

            is SvgTextRun.TextPath -> {
                run.runs.findTspan(id = id)
            }

            is SvgTextRun.Text,
            is SvgTextRun.Tref,
            -> {
                null
            }
        }
    }

private fun textRuns(node: SvgNode): List<SvgTextRun> =
    when (node) {
        is SvgText -> node.runs

        is SvgContainer,
        is SvgUse,
        is SvgCircle,
        is SvgRect,
        is SvgEllipse,
        is SvgLine,
        is SvgPolygon,
        is SvgPolyline,
        is SvgPath,
        is SvgImage,
        is SvgFilter,
        is SvgGradient,
        is SvgPattern,
        is SvgSolidColor,
        is SvgView,
        is SvgTitle,
        is SvgDesc,
        is SvgMetadata,
        -> emptyList()
    }
