package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.parser.internal.di.parserModule
import com.parsleyj.vektor.parser.internal.inbound.svg.SvgParserFactory
import kotlinx.coroutines.test.runTest
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Graph check for [parserModule] (ADR-0030): resolves every dependency of
 * [VektorParser] from a fresh container holding only [parserModule] and
 * builds a working parser from it. Fails if the binding is removed.
 *
 * Koin's reflective `verify()` cannot do this: it only inspects public
 * constructors, and [VektorParser]'s is internal while [SvgParserFactory]
 * is an interface.
 */
class ParserModuleGraphTest {
    @Test
    fun `parser module provides everything VektorParser needs`() =
        runTest {
            val koin = koinApplication { modules(parserModule) }.koin
            val parser = VektorParser(koin.get<SvgParserFactory>())
            val result = parser.parse("""<svg viewBox="0 0 10 10"><rect width="1" height="1"/></svg>""")
            assertTrue(
                result.doc.root.children
                    .isNotEmpty(),
            )
        }
}
