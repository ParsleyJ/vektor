package com.parsleyj.vektor.document.path

import com.parsleyj.vektor.document.path.PathCommand
import com.parsleyj.vektor.document.path.PathData
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PathDataTest {
    @Test
    fun `PathData equality is structural over commands`() {
        val a = PathData(commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.Close))
        val b = PathData(commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.Close))
        assertEquals(expected = a, actual = b)
        assertEquals(expected = a.hashCode(), actual = b.hashCode())
    }

    @Test
    fun `PathData distinguishes different command lists`() {
        val a = PathData(commands = persistentListOf(PathCommand.MoveTo(x = 0f, y = 0f), PathCommand.Close))
        val b = PathData(commands = persistentListOf(PathCommand.MoveTo(x = 1f, y = 0f), PathCommand.Close))
        assertNotEquals(illegal = a, actual = b)
    }

    @Test
    fun `PathCommand subtypes are all distinct values`() {
        val commands: List<PathCommand> =
            listOf(
                PathCommand.MoveTo(x = 1f, y = 2f),
                PathCommand.LineTo(x = 3f, y = 4f),
                PathCommand.CubicTo(x1 = 1f, y1 = 2f, x2 = 3f, y2 = 4f, x = 5f, y = 6f),
                PathCommand.QuadTo(x1 = 1f, y1 = 2f, x = 3f, y = 4f),
                PathCommand.ArcTo(rx = 1f, ry = 2f, xAxisRotation = 0f, largeArc = false, sweep = true, x = 5f, y = 6f),
                PathCommand.Close,
            )
        // No two distinct types share equality.
        for (i in commands.indices) {
            for (j in commands.indices) {
                if (i == j) {
                    assertEquals(expected = commands[i], actual = commands[j])
                } else {
                    assertNotEquals(
                        illegal = commands[i],
                        actual = commands[j],
                        message = "${commands[i]} vs ${commands[j]}",
                    )
                }
            }
        }
    }

    @Test
    fun `PathCommand Close is a singleton object`() {
        // data object — every reference is the same instance.
        assertSame(expected = PathCommand.Close, actual = PathCommand.Close)
    }

    @Test
    fun `PathCommand sealed when is exhaustive`() {
        val sample: PathCommand = PathCommand.Close
        // Compilation of an exhaustive when proves the sealed surface
        // is complete — no `else` arm needed.
        val label: String =
            when (sample) {
                is PathCommand.MoveTo -> "M"
                is PathCommand.LineTo -> "L"
                is PathCommand.CubicTo -> "C"
                is PathCommand.QuadTo -> "Q"
                is PathCommand.ArcTo -> "A"
                PathCommand.Close -> "Z"
            }
        assertTrue(actual = label == "Z")
    }
}
