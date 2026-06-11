package com.parsleyj.vektor.render

import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.verify
import kotlin.test.Test

/**
 * Graph check for [renderModule]: `verify()` introspects every
 * definition's constructor via JVM reflection and fails the build on
 * unresolvable dependencies — e.g. [ComposeCanvasRenderer]'s
 * [PathTranslator] parameter losing its binding.
 *
 * Stopgap until the Koin Compiler Plugin supports Kotlin 2.4 — see
 * issue 04c and InsertKoinIO/koin#2431.
 */
class RenderModuleVerifyTest {

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun `render module graph is complete`() {
        renderModule.verify()
    }
}
