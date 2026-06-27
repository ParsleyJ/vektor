package com.parsleyj.vektor.parser

import com.parsleyj.vektor.parser.internal.SvgParser
import org.koin.core.Koin
import org.koin.core.module.Module
import org.koin.dsl.koinApplication
import org.koin.dsl.module

/**
 * Default bindings for `:vektor-parser`: [SvgParser] as a factory —
 * one instance per `parse()` call, the call's arguments flowing in
 * as Koin parameters (`xml`, `strict`, `unknown`, `css`, resolved by type).
 * Tests substitute the parser by loading an override module into
 * [ParserKoin.koin] and restoring this module afterwards.
 */
internal val parserModule: Module =
    module {
        factory { params ->
            SvgParser(
                xml = params.get(),
                strict = params.get(),
                unknown = params.get(),
                css = params.get(),
                systemLanguages = params.get(),
            )
        }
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
    val koin: Koin = koinApplication { modules(parserModule) }.koin
}
