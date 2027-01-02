package com.parsleyj.vektor.shared.parse.assembly

import com.parsleyj.vektor.shared.parse.inbound.facade.ParseOutcome
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParser
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory
import com.parsleyj.vektor.shared.parse.domain.SvgParser as DomainSvgParser

/** Builds the parser facade over the domain parser, converting the domain result in the assembly. */
internal object ParserFactory {
    public fun create(): SvgParserFactory =
        SvgParserFactory { xml, strict, unknown, css, systemLanguages ->
            val parser =
                DomainSvgParser(
                    xml = xml,
                    strict = strict,
                    unknown = unknown,
                    css = css,
                    systemLanguages = systemLanguages,
                )
            SvgParser {
                val outcome = parser.parse()
                ParseOutcome(doc = outcome.doc, issues = outcome.issues)
            }
        }
}
