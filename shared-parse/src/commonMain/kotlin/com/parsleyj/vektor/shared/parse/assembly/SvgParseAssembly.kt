package com.parsleyj.vektor.shared.parse.assembly

import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory

/** The wiring of the shared SVG parser: builds the parser factory over the domain parser. */
public object SvgParseAssembly {
    /** Builds a parser factory over the domain parser. */
    public fun parserFactory(): SvgParserFactory = ParserFactory.create()
}
