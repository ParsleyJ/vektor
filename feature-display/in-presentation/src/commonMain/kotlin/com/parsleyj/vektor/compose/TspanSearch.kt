package com.parsleyj.vektor.compose

import com.parsleyj.vektor.document.InternalVektorApi

import com.parsleyj.vektor.document.model.SvgCircle
import com.parsleyj.vektor.document.model.SvgContainer
import com.parsleyj.vektor.document.model.SvgDesc
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.document.model.SvgEllipse
import com.parsleyj.vektor.document.model.SvgFilter
import com.parsleyj.vektor.document.model.SvgGradient
import com.parsleyj.vektor.document.model.SvgImage
import com.parsleyj.vektor.document.model.SvgLine
import com.parsleyj.vektor.document.model.SvgMetadata
import com.parsleyj.vektor.document.model.SvgNode
import com.parsleyj.vektor.document.model.SvgPath
import com.parsleyj.vektor.document.model.SvgPattern
import com.parsleyj.vektor.document.model.SvgPolygon
import com.parsleyj.vektor.document.model.SvgPolyline
import com.parsleyj.vektor.document.model.SvgRect
import com.parsleyj.vektor.document.model.SvgSolidColor
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.document.model.SvgTitle
import com.parsleyj.vektor.document.model.SvgUse
import com.parsleyj.vektor.document.model.SvgView

/**
 * The first `<tspan>`, or `<a>` in a text, with [id], which `getElementById` does not find because
 * it is no node. Visits the whole document.
 */
@InternalVektorApi
public fun SvgDocument.findTspan(id: String): SvgTextRun.Tspan? {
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
