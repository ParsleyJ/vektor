package com.parsleyj.vektor.parser.internal.di

import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParser
import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParserFactory
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-parser` (ADR-0030): a [SvgParserFactory]
 * that builds one [SvgParser] per document. `VektorParser.Default` takes
 * it from this container by constructor.
 */
internal val parserModule: Module =
    module {
        single { SvgParserFactory(::SvgParser) }
    }

/**
 * Isolated Koin container for `:vektor-parser`, per Koin's documented
 * SDK pattern: the library never calls `startKoin`, so a consuming
 * app's own Koin setup cannot collide with VeKTor's bindings.
 *
 * Each VeKTor module holds its own container; nothing is resolved
 * across Gradle-module boundaries.
 */
internal object ParserKoin {
    internal val koin: Koin = koinApplication { modules(parserModule) }.koin
}
