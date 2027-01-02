package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.parser.internal.di.parserFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The parser factory builds a working parser.
 */
class ParserModuleGraphTest {
    @Test
    fun `parser module provides everything VektorParser needs`() =
        runTest {
            val parser = VektorParser(parsers = parserFactory())
            val result = parser.parse(xml = """<svg viewBox="0 0 10 10"><rect width="1" height="1"/></svg>""")
            assertTrue(
                actual =
                    result.doc.root.children
                        .isNotEmpty(),
            )
        }
}
