package com.parsleyj.vektor.raster

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.SvgIssue
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.document.model.SvgDocument
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly

internal data class ParseResult(
    val doc: SvgDocument,
    val issues: List<SvgIssue>,
)

internal object VektorParser {
    private val factory = SvgParseAssembly.parserFactory()

    val Default: VektorParser
        get() = this

    suspend fun parse(
        xml: String,
        strict: Boolean = false,
        unknown: UnknownPolicy = UnknownPolicy.Drop,
        css: CssPolicy = CssPolicy.Inline,
        systemLanguages: List<String> = listOf(element = "en"),
    ): ParseResult {
        val outcome =
            factory
                .create(
                    xml = xml,
                    strict = strict,
                    unknown = unknown,
                    css = css,
                    systemLanguages = systemLanguages,
                ).parse()
        return ParseResult(doc = outcome.doc, issues = outcome.issues)
    }
}
