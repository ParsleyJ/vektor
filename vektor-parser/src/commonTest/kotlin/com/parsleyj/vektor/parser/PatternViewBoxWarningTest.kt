package com.parsleyj.vektor.parser

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.core.Severity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatternViewBoxWarningTest {
    @Test
    fun `a pattern with a viewBox gives a warning`() =
        runTest {
            val issue = VektorParser.parse("""<svg><pattern id="p" width="9" height="9" viewBox="0 0 1 1"/></svg>""").issues.single()
            assertEquals(Severity.Warning, issue.severity)
            assertTrue("viewBox" in issue.message, issue.message)
            assertEquals(emptyList(), VektorParser.parse("""<svg><pattern id="p" width="9" height="9"/></svg>""").issues)
        }
}
