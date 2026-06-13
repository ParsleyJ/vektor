package com.parsleyj.vektor.parser

import com.parsleyj.vektor.parse
import com.parsleyj.vektor.parser.internal.SvgParser
import kotlinx.coroutines.test.runTest
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The DI seam of `:vektor-parser`: `parse()` must resolve [SvgParser]
 * through the container's factory (with the call's arguments passed
 * as Koin parameters), so tests and future variants can substitute
 * the parser without touching the public `parse` signature.
 */
class ParserBindingTest {
    @Test
    fun `parse resolves SvgParser through the container factory`() =
        runTest {
            var seenXml: String? = null
            var seenStrict: Boolean? = null
            var seenUnknown: UnknownPolicy? = null
            val recording =
                module {
                    factory { params ->
                        val xml = params.get<String>()
                        val strict = params.get<Boolean>()
                        val unknown = params.get<UnknownPolicy>()
                        seenXml = xml
                        seenStrict = strict
                        seenUnknown = unknown
                        SvgParser(xml = xml, strict = strict, unknown = unknown)
                    }
                }
            withParserOverride(recording) {
                val src = """<svg viewBox="0 0 10 10"></svg>"""
                parse(src)
                assertEquals(src, seenXml)
                assertEquals(false, seenStrict)
                assertEquals(UnknownPolicy.Drop, seenUnknown)
            }
        }

    @Test
    fun `default factory still parses a circle document`() =
        runTest {
            val result =
                parse(
                    """<svg viewBox="0 0 100 100"><circle cx="50" cy="50" r="10"/></svg>""",
                )
            assertTrue(
                result.doc.root.children
                    .isNotEmpty(),
            )
        }

    /**
     * Load [override] into the isolated parser container for the
     * duration of [block], then restore the default bindings by
     * re-loading [parserModule] (unload drops shared definition keys
     * entirely; see ADR 0001).
     */
    private suspend fun withParserOverride(
        override: Module,
        block: suspend () -> Unit,
    ) {
        ParserKoin.koin.loadModules(listOf(override))
        try {
            block()
        } finally {
            ParserKoin.koin.unloadModules(listOf(override))
            ParserKoin.koin.loadModules(listOf(parserModule))
        }
    }
}
