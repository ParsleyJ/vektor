package com.parsleyj.vektor.core

import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test

/**
 * Graph check for [corePipelineModule] and [coreToCanvasModule]:
 * `verify()` introspects every definition's constructor via JVM
 * reflection and fails the build on unresolvable dependencies, so a
 * binding mistake surfaces here instead of as a runtime crash inside
 * `renderTree` or `List.toCanvas`.
 *
 * Stopgap until the Koin Compiler Plugin supports Kotlin 2.4 — see
 * #16 and InsertKoinIO/koin#2431.
 */
class CoreModuleVerifyTest {
    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `core pipeline module graph is complete`() {
        corePipelineModule.verify()
    }

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `core toCanvas module graph is complete`() {
        coreToCanvasModule.verify()
    }
}
