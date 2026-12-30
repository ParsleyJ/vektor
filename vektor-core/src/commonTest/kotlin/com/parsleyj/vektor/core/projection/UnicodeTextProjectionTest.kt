package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.core.model.SvgText
import com.parsleyj.vektor.core.model.SvgTextRun
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class UnicodeTextProjectionTest {
    /** @covers SVG11.10.5.02, SVG11.10.5.03 */
    @Test
    fun characterListsCountCodePointsAndKeepTheClusterAndItsOffsetsTogether() {
        val fixtures = listOf("😀", "❤️", "👍🏽", "👨‍👩‍👧", "🏳️‍🌈", "🇮🇹", "1️⃣", "e\u0301", "a\u0301\u0327", "𐐀")
        val codePoints = listOf(1, 2, 2, 5, 4, 2, 3, 2, 3, 1)
        val positions = (1..9).map { it * 10f }.toPersistentList()
        for (index in fixtures.indices) {
            val cluster = fixtures[index]
            val count = codePoints[index]
            val offsets = List(count) { 1f }.toPersistentList()
            val text =
                Build.text(
                    x = positions.first(),
                    xList = positions,
                    dyList = offsets,
                    rotate = positions.take(count).toPersistentList(),
                    runs =
                        persistentListOf(
                            SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(cluster))),
                            SvgTextRun.Text("B"),
                        ),
                )
            val runs = project(text).runs
            assertEquals(listOf(cluster, "B"), runs.map { it.content })
            assertEquals(listOf(10f, positions[count]), runs.map { it.x })
            assertEquals(listOf(1f, (count - 1).toFloat()), runs.map { it.dy })
            assertEquals(listOf(10f, positions[count - 1]), runs.map { it.rotate })
        }
    }

    private fun project(text: SvgText): TextLike {
        val document = Build.document(Build.svg(viewBox = null, children = persistentListOf(text)))
        val root = assertIs<Container>(VektorPipeline.renderTree(document).single())
        return assertIs<TextLike>(root.children.single())
    }
}
