package com.parsleyj.vektor.core.projection

import com.parsleyj.vektor.document.Build
import com.parsleyj.vektor.core.VektorPipeline
import com.parsleyj.vektor.document.model.SvgText
import com.parsleyj.vektor.document.model.SvgTextRun
import com.parsleyj.vektor.scene.projection.Container
import com.parsleyj.vektor.scene.projection.TextLike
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
            val offsets = List(size = count) { 1f }.toPersistentList()
            val text =
                Build.text(
                    x = positions.first(),
                    xList = positions,
                    dyList = offsets,
                    rotate = positions.take(n = count).toPersistentList(),
                    runs =
                        persistentListOf(
                            SvgTextRun.Tspan(runs = persistentListOf(SvgTextRun.Text(content = cluster))),
                            SvgTextRun.Text(content = "B"),
                        ),
                )
            val runs = project(text = text).runs
            assertEquals(expected = listOf(cluster, "B"), actual = runs.map { it.content })
            assertEquals(expected = listOf(10f, positions[count]), actual = runs.map { it.x })
            assertEquals(expected = listOf(1f, (count - 1).toFloat()), actual = runs.map { it.dy })
            assertEquals(expected = listOf(10f, positions[count - 1]), actual = runs.map { it.rotate })
        }
    }

    private fun project(text: SvgText): TextLike {
        val document = Build.document(root = Build.svg(viewBox = null, children = persistentListOf(text)))
        val root = assertIs<Container>(value = VektorPipeline.renderTree(document = document).single())
        return assertIs<TextLike>(value = root.children.single())
    }
}
