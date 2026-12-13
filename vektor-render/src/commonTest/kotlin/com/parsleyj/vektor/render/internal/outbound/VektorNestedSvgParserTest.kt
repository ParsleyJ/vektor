package com.parsleyj.vektor.render.internal.outbound

import com.parsleyj.vektor.VektorParser
import com.parsleyj.vektor.render.internal.domain.NestedParse
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** [VektorNestedSvgParser]: the one place a nested parse failure becomes an unresolved image. */
class VektorNestedSvgParserTest {
    @Test
    fun `markup the parser accepts comes back parsed`() =
        runTest {
            val adapter = VektorNestedSvgParser { text -> VektorParser.parse(text).doc }

            val parse = adapter.parse("""<svg xmlns="http://www.w3.org/2000/svg" width="3" height="4"/>""")

            val doc = assertIs<NestedParse.Parsed>(parse).doc
            assertEquals(3f, doc.root.width?.value)
        }

    @Test
    fun `garbage the parser throws on is unparseable`() =
        runTest {
            val adapter = VektorNestedSvgParser { text -> throw IllegalArgumentException("cannot parse $text") }

            assertSame(NestedParse.Unparseable, adapter.parse("<svg garbage"))
        }

    @Test
    fun `a cancelled caller stays cancelled while its parse is reported unparseable`() =
        runTest {
            val adapter = VektorNestedSvgParser { _ -> awaitCancellation() }
            val parses = mutableListOf<NestedParse>()
            val caller =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    parses += adapter.parse("<svg/>")
                    yield()
                    parses += adapter.parse("<svg/>")
                }

            caller.cancel()
            caller.join()

            assertTrue(caller.isCancelled)
            assertEquals(listOf<NestedParse>(NestedParse.Unparseable), parses)
        }
}
