package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.parser.internal.SvgParserFactory
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.dsl.module
import org.koin.test.verify.verify
import kotlin.test.Test

/**
 * Graph check for [parserModule]: `verify()` introspects every
 * definition's constructor via JVM reflection and fails the build on
 * unresolvable dependencies. The second check proves that
 * [VektorParser]'s constructor dependencies (ADR-0030) are all provided by
 * [parserModule], which is what `VektorParser.Default` resolves from.
 *
 * Stopgap until the Koin Compiler Plugin supports Kotlin 2.4 — see
 * #16 and InsertKoinIO/koin#2431.
 */
class ParserModuleVerifyTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `parser module graph is complete`() {
        parserModule.verify()
    }

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `VektorParser dependencies are provided by the parser module`() {
        module {
            includes(parserModule)
            factory { VektorParser(get<SvgParserFactory>()) }
        }.verify()
    }
}
