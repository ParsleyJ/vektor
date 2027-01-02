package com.parsleyj.vektor.parse

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** Writer round trip for `enable-background`: the attribute survives writing and reparsing. */
class EnableBackgroundWriterTest {
    @Test
    fun `new and new with a region round-trip through the writer`() =
        runTest {
            val bare = roundTrip(xml = """<svg><g enable-background="new"><rect width="1" height="1"/></g></svg>""")
            assertTrue(actual = """enable-background="new"""" in bare.written, message = bare.written)
            val region =
                roundTrip(xml = """<svg><g enable-background="new 1 2 30 40"><rect width="1" height="1"/></g></svg>""")
            assertTrue(actual = """enable-background="new 1 2 30 40"""" in region.written, message = region.written)
        }
}
