package com.parsleyj.vektor.render.headless

import com.parsleyj.vektor.PixelSize
import androidx.compose.ui.unit.IntSize
import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.VektorRasterizer
import com.parsleyj.vektor.core.SvgIssue
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A cancelled call ends before the next stage starts. */
class RasterizeCancellationTest {
    @Test
    fun `a call cancelled while it parses does not project`() = assertStopsAfterFirstIssue("<unknown/>")

    @Test
    fun `a call cancelled while it projects does not draw`() = assertStopsAfterFirstIssue("")

    /** Cancel at the first issue of a drawing with [start] and a missing paint server; nothing more may be reported or returned. */
    private fun assertStopsAfterFirstIssue(start: String) =
        runTest {
            val heard = mutableListOf<SvgIssue>()
            var isDrawn = false
            launch {
                val job = currentCoroutineContext().job
                VektorRasterizer.rasterizeSvg(
                    """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 9 9">$start<rect width="9" height="9" fill="url(#nothing)"/></svg>""",
                    PixelSize(9, 9),
                    onIssue = { issue ->
                        heard += issue
                        job.cancel()
                    },
                )
                isDrawn = true
            }.join()

            assertEquals(1, heard.size, heard.joinToString { it.message })
            assertFalse(isDrawn)
        }
}
