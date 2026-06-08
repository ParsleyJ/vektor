package com.parsleyj.vektor.poc.parse

import com.parsleyj.vektor.poc.dom.SvgDocument

enum class Severity { Warning, Error }

data class SourceLoc(val line: Int, val column: Int)

data class SvgIssue(
    val severity: Severity,
    val message: String,
    val location: SourceLoc? = null,
)

data class ParseResult(
    val document: SvgDocument?,
    val issues: List<SvgIssue>,
)
