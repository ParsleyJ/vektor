package com.parsleyj.vektor.parser.internal.di

import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParser
import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParserFactory

internal fun parserFactory(): SvgParserFactory = SvgParserFactory(function = ::SvgParser)
