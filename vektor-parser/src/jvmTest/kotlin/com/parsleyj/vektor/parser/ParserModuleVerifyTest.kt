package com.parsleyj.vektor.parser

import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test

/**
 * Graph check for [parserModule]: `verify()` introspects every
 * definition's constructor via JVM reflection and fails the build on
 * unresolvable dependencies. The factory's constructor arguments
 * arrive as dynamic Koin parameters at `parse()` call sites, so they
 * are declared via `extraTypes` rather than bound definitions.
 *
 * Stopgap until the Koin Compiler Plugin supports Kotlin 2.4 — see
 * issue 04c and InsertKoinIO/koin#2431.
 */
class ParserModuleVerifyTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `parser module graph is complete`() {
        parserModule.verify(
            extraTypes =
                listOf(
                    String::class,
                    Boolean::class,
                    UnknownPolicy::class,
                ),
        )
    }
}
