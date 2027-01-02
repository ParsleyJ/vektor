package com.parsleyj.vektor.parse

import com.parsleyj.vektor.document.CssPolicy
import com.parsleyj.vektor.document.UnknownPolicy
import com.parsleyj.vektor.shared.parse.assembly.SvgParseAssembly
import com.parsleyj.vektor.shared.parse.inbound.facade.SvgParserFactory
import dev.mokkery.answering.calls
import dev.mokkery.every
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The DI seam of `:feature-parse` (ADR-0030): [VektorParser] builds its
 * parser through the constructor-injected [SvgParserFactory], passing
 * the call's arguments, so tests substitute the parser with a mock.
 */
class ParserBindingTest {
    @Test
    fun `parse builds SvgParser through the injected factory`() =
        runTest {
            val factory = mock<SvgParserFactory>()
            every {
                factory.create(
                    xml = any(),
                    strict = any(),
                    unknown = any(),
                    css = any(),
                    systemLanguages = any(),
                )
            } calls
                { arguments ->
                    SvgParseAssembly.parserFactory().create(
                        xml = arguments.arg<String>(index = 0),
                        strict = false,
                        unknown = UnknownPolicy.Drop,
                        css = CssPolicy.None,
                        systemLanguages = listOf(element = "en"),
                    )
                }
            val src = """<svg viewBox="0 0 10 10"></svg>"""
            VektorParser(parsers = factory).parse(xml = src)
            verify {
                factory.create(
                    xml = src,
                    strict = false,
                    unknown = UnknownPolicy.Drop,
                    css = CssPolicy.Inline,
                    systemLanguages = listOf(element = "en"),
                )
            }
        }

    @Test
    fun `default instance still parses a circle document`() =
        runTest {
            val result =
                VektorParser.parse(
                    xml = """<svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="10"/></svg>""",
                )
            assertTrue(
                actual =
                    result.doc.root.children
                        .isNotEmpty(),
            )
        }
}
